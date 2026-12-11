package com.aichat.app.plugins.rp

import com.aichat.app.domain.model.Conversation
import com.aichat.app.domain.model.Message
import com.aichat.app.domain.model.Role
import com.aichat.app.plugins.js.JObj
import com.aichat.app.plugins.js.Js
import com.aichat.app.plugins.js.jobj
import kotlinx.serialization.json.JsonPrimitive
import java.security.MessageDigest

/** Prefix proofs survive appends, but never cross a changed ancestor, variant or conversation. */
internal class RpEvidence(private val conv: Conversation) {
    private val proofs by lazy {
        val md = MessageDigest.getInstance("SHA-256")
        fun field(value: String) {
            val bytes = value.toByteArray()
            md.update(bytes.size.toString().toByteArray())
            md.update(58.toByte())
            md.update(bytes)
        }
        field(conv.id)
        val hex = "0123456789abcdef"
        fun proof(): String {
            val hash = md.digest()
            md.update(hash)
            return buildString(64) {
                for (b in hash) {
                    append(hex[(b.toInt() and 255) ushr 4])
                    append(hex[b.toInt() and 15])
                }
            }
        }
        buildList {
            add(proof())
            for (m in conv.messages) {
                field(m.id); field(variant(m)); field(m.role.wire); field(m.content)
                field(m.error.orEmpty()); field(m.truncated.toString())
                field(m.extras["stopped"].toString()); field(m.extras["pending"].toString())
                field(m.images.size.toString()); m.images.forEach(::field)
                field(m.files.size.toString()); m.files.forEach { field(it.toString()) }
                add(proof())
            }
        }
    }

    fun at(count: Int) = "v1:$count:" + proofs[count]
    fun accepts(stamp: String?): Boolean {
        if (stamp == null) return true // pre-1.9.11, or explicitly entered by the user
        val count = stamp.substringAfter(':').substringBefore(':').toIntOrNull() ?: return false
        return count in 0..conv.messages.size && stamp == at(count)
    }

    private val ids by lazy { conv.messages.map { it.id }.toHashSet() }
    private fun valid(e: JObj): Boolean {
        if ("pathProof" in e && e["pathProof"] !is String) return false
        if (!accepts(e["pathProof"] as? String)) return false
        val source = e["sourceMsgId"] as? String
        return source.isNullOrBlank() || source in ids
    }

    /** Derive supersession per path. Never disable an entry on another branch in storage. */
    fun visible(entries: List<JObj>): List<JObj> {
        val valid = entries.filter(::valid)
        val live = valid.mapTo(hashSetOf()) { it["id"] }
        val hidden = valid.filter { it["disabled"] != true }.flatMap { it["replaces"] as? List<*> ?: emptyList<Any>() }.toSet()
        return valid.mapNotNull { e ->
            when {
                e["id"] in hidden -> null
                e["supersededBy"] != null && e["supersededBy"] !in live ->
                    JObj(e).apply { remove("supersededBy"); remove("validToTurn"); remove("disabled") }
                else -> e
            }
        }
    }

    fun ledger(bucket: JObj): List<JObj> {
        val entries = visible(rows(bucket, "entries")).filter { it["disabled"] != true && it["supersededBy"] == null }
        val active = entries.mapTo(hashSetOf()) { it["id"] }
        val facts = rows(bucket, "ledger").filter { valid(it) && (it["entryId"] == null || it["entryId"] in active) }
        return RpMemoryCore.pruneBySourceIds(facts, ids)
    }

    companion object {
        fun variant(m: Message) = (m.extras["rpVariant"] as? JsonPrimitive)?.content ?: m.vi.toString()
        fun stamp(conv: Conversation) = RpEvidence(conv).at(conv.messages.size)
        fun matches(conv: Conversation, stamp: String?) = RpEvidence(conv).accepts(stamp)
        fun rows(bucket: JObj, key: String) = (bucket[key] as? List<*>)?.filterIsInstance<JObj>().orEmpty()
        fun usable(m: Message) = (m.role == Role.USER || m.role == Role.ASSISTANT) &&
            m.error == null && !m.truncated && m.content.isNotBlank() &&
            m.extras["pending"] != JsonPrimitive(true) && m.extras["stopped"] != JsonPrimitive(true) &&
            m.extras["imageGen"] == null && m.extras["safetyBlocked"] != JsonPrimitive(true) &&
            m.finishReason != "safety_blocked"
    }

    /** Only local indices may identify a source. The model cannot supply message IDs or hashes. */
    fun append(bucket: JObj, window: List<IndexedValue<Message>>, items: List<JObj>, now: Long, turn: Int, manual: Boolean): Pair<Int, Int> {
        val all = rows(bucket, "entries").toMutableList()
        val ledger = rows(bucket, "ledger").toMutableList()
        val start = all.size
        var seq = all.maxOfOrNull { (it["seq"] as? Number)?.toInt() ?: 0 } ?: 0
        var repeated = 0
        for (item in items.take(12)) {
            val refs = item["sources"] as? List<*>
            val chosen = if (refs == null) window else refs.mapNotNull { n ->
                val index = n?.toString()?.removeSuffix(".0")?.toIntOrNull()
                index?.let { window.getOrNull(it - 1) }
            }.distinctBy { it.index }.sortedBy { it.index }
            if (chosen.isEmpty() || (refs != null && refs.size != chosen.size)) continue
            val quote = (item["quote"] as? String)?.trim().orEmpty()
            val verified = refs != null && quote.length in 2..300 && chosen.any { quote in it.value.content.take(1980) }
            val kind = when {
                item["kind"] == "inference" -> "inference"
                verified && item["kind"] == "confirmed" -> "confirmed"
                else -> "claim"
            }
            val text = Js.str(item["text"])
            val current = visible(all).filter { it["supersededBy"] == null }
            if (current.any { RpMemoryCore.norm(it["text"]) == RpMemoryCore.norm(text) &&
                    (it["kind"] == kind || it["kind"] == null || it["kind"] == "confirmed" || it["disabled"] == true) }) {
                repeated++
                continue
            }
            val triple = RpMemoryCore.extractRelationTriple(text)
            val conflicts = current.filter { prior ->
                val before = if (triple?.family == "location") RpMemoryCore.extractRelationTriple(prior["text"]) else null
                prior["disabled"] != true && (RpMemoryCore.detectConflict(prior["text"], text) ||
                    (before?.family == "location" && triple != null && before.subject == triple.subject && before.obj != triple.obj))
            }
            if (conflicts.any { it["pathProof"] == null || it["pinned"] == true || it["edited"] == true }) continue
            val end = chosen.last()
            val id = "m${++seq}_$now"
            val proof = at(if (verified) end.index + 1 else conv.messages.size)
            val e = JObj(item).apply {
                remove("sources"); remove("quote")
                put("id", id); put("seq", seq); put("kind", kind); put("version", 1)
                put("createdAt", now); put("updatedAt", now); put("validFromTurn", turn)
                put("source", if (manual) "manual-extract" else "auto")
                put("sourceMsgId", end.value.id); put("sourceIds", chosen.map { it.value.id })
                put("pathProof", proof); put("confidence", if (kind == "confirmed") 0.8 else 0.35)
                if (verified) put("quote", quote.take(120))
                if (kind == "confirmed") put("replaces", conflicts.mapNotNull { it["id"] })
            }
            all += e
            if (kind == "confirmed") {
                val fact = RpMemoryCore.factFromText(text, jobj("turn" to turn, "id" to "f_$id", "sourceMsgId" to end.value.id))
                fact["entryId"] = id; fact["pathProof"] = proof; fact["sourceIds"] = e["sourceIds"]
                ledger += fact
            }
        }
        bucket["entries"] = all
        bucket["ledger"] = ledger
        return (all.size - start) to repeated
    }
}
