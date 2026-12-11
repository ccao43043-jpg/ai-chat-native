package com.aichat.app.plugins.rp

import com.aichat.app.domain.model.Conversation
import com.aichat.app.domain.model.Message
import com.aichat.app.plugins.js.JObj
import com.aichat.app.plugins.js.Js
import com.aichat.app.plugins.js.jobj
import kotlinx.serialization.json.JsonObject

/** Only the unchanged prefix can support old summaries and frozen world triggers.
 * User-authored blocks (including memory and current state) are never rewritten here. */
internal object RpHistory {
    fun replace(conv: Conversation, path: List<Message>, edited: Boolean = false): Conversation {
        val old = conv.messages
        var first = 0
        while (first < minOf(old.size, path.size)) {
            val a = old[first]
            val b = path[first]
            if (a.id != b.id || RpEvidence.variant(a) != RpEvidence.variant(b) || a.content != b.content || a.role != b.role ||
                a.images != b.images || a.files != b.files) break
            first++
        }
        if (first == old.size) return conv.copy(messages = path)
        val messages = if (!edited) path else path.mapIndexed { i, m ->
            if (i < first) m else m.copy(extras = JsonObject(m.extras - setOf("affect", "affectInj", "rpCache", "rpSent")))
        }
        if (conv.rpState.isEmpty()) return conv.copy(messages = messages)
        val prefix = path.take(first).mapTo(hashSetOf()) { it.id }
        val state = Js.fromJson(conv.rpState) as JObj
        val chapters = RpCacheCore.chaptersOf(state)
        val safe = chapters.takeWhile { ch ->
            val covered = ch["coveredIds"] as? List<*>
            covered != null && covered.isNotEmpty() && covered.all { it is String && it in prefix }
        }
        if (safe.size != chapters.size || !((state["summaries"] as? List<*>).isNullOrEmpty())) {
            state["chapters"] = safe
            state.remove("summaries")
            state["lastSummaryRound"] = 0
            state["archive"] = RpChapterCore.pushArchive(state, chapters.drop(safe.size), "history", System.currentTimeMillis())
        }
        if ("ledger" in state) state["ledger"] = RpMemoryCore.pruneBySourceIds(RpEvidence.rows(state, "ledger"), prefix)
        if ("loreFired" in state) state["loreFired"] = RpEvidence.rows(state, "loreFired").filter { it["anchorId"] in prefix }
        state.remove("loreState")
        state.remove("loreTrace")
        state.remove("summaryFail")
        if ("window" in state) state["window"] = jobj("startId" to null, "startOrdinal" to 0)
        return conv.copy(messages = messages, rpState = Js.toJson(state) as JsonObject)
    }
}
