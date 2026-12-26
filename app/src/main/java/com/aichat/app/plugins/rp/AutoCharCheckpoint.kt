package com.aichat.app.plugins.rp

import com.aichat.app.domain.model.Conversation
import com.aichat.app.plugins.js.JObj
import com.aichat.app.plugins.js.Js
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull

private fun JsonObject.text(key: String) = (get(key) as? JsonPrimitive)?.contentOrNull.orEmpty()
private fun JsonObject.strings(key: String) =
    (get(key) as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty()

/** 只比较角色书字段。消息、摘要、用量或激活的世界书条目变化不应使重试失效。 */
private fun AutoCharService.revision(conv: Conversation): String {
    val state = Js.fromJson(conv.rpState)
    val fields = AutoChar.TITLES.keys.map { Js.strOrEmpty(RpState.getBlock(state, it)?.get("content")) }
    return Js.sha256(JsonArray((listOf(worldKey(conv)) + fields).map { JsonPrimitive(it) }).toString())
}

internal fun AutoCharService.matchesCheckpoint(conv: Conversation, meta: JsonObject): Boolean {
    val savedRevision = meta.text("revision")
    if (savedRevision.isNotEmpty()) return savedRevision == revision(conv)
    // 1.9.11 的完整生成可能从无世界变成有 world 块，仍可重试剩余的规则和文风。
    val original = meta.text("worldId")
    val current = worldKey(conv)
    return original == current || (original.isEmpty() && current == "blocks")
}

internal fun AutoCharService.checkpoint(
    conv: Conversation,
    state: JObj?,
    progress: AutoCharService.Progress? = null,
    outcome: AutoCharService.Outcome? = null,
    dismissed: Boolean = false,
): Conversation {
    val updated = conv.copy(rpState = (state?.let { Js.toJson(it) } as? JsonObject) ?: conv.rpState)
    val status = if (dismissed) "dismissed" else outcome?.status ?: "running"
    val results = outcome?.batches ?: progress?.batches.orEmpty()
    val planned = progress?.planned ?: results.map { it.key }
    val scope = outcome?.scope ?: AutoChar.Scope.entries.firstOrNull { scope ->
        batchesOf(scope).any { it.key in planned }
    } ?: AutoChar.scopeOf(convJs(conv))
    val failed = results.filter { it.status == "failed" }
    val base = conv.extras["autoChar"] as? JsonObject
    fun strings(items: List<String>) = JsonArray(items.distinct().map { JsonPrimitive(it) })
    val meta = buildJsonObject {
        base?.forEach { (key, value) -> put(key, value) }
        put("worldId", JsonPrimitive(worldKey(updated)))
        put("revision", JsonPrimitive(revision(updated)))
        put("scope", JsonPrimitive(scope.name))
        put("overwrite", JsonPrimitive(outcome?.overwrite ?: progress?.overwrite ?: false))
        put("asked", JsonPrimitive(true))
        put("dismissed", JsonPrimitive(dismissed))
        put("completed", JsonPrimitive(status == "done"))
        put("status", JsonPrimitive(status))
        put("opening", JsonPrimitive(outcome?.opening?.ifBlank { null } ?: base?.text("opening").orEmpty()))
        put("running", JsonPrimitive(progress?.running.orEmpty()))
        put("current", JsonPrimitive(results.size))
        put("total", JsonPrimitive(planned.size))
        put("plannedBatches", strings(planned))
        put("doneBatches", strings(results.filter { it.status == "done" }.map { it.key }))
        put("applied", strings(results.flatMap { it.applied }))
        put("dropped", strings(results.flatMap { it.dropped }))
        put("failedBatches", strings(failed.map { it.key }))
        put("failedTitles", strings(failed.map { it.title }))
        put("failedReasons", buildJsonObject { failed.forEach { put(it.key, JsonPrimitive(it.reason)) } })
    }
    return updated.copy(extras = JsonObject(conv.extras + ("autoChar" to meta)))
}

/** 中断时从上次实际请求的批次里扣除成功项，不扩大为整本。 */
internal fun AutoCharService.restoreOutcome(conv: Conversation): AutoCharService.Outcome? {
    val meta = conv.extras["autoChar"] as? JsonObject ?: return null
    val raw = meta.text("status")
    if (raw !in setOf("running", "done", "partial", "already", "failed") || !matchesCheckpoint(conv, meta)) return null
    val failed = meta.strings("failedBatches")
    val scope = AutoChar.Scope.entries.firstOrNull { it.name == meta.text("scope") }
        ?: AutoChar.Scope.entries.firstOrNull { scope -> batchesOf(scope).any { it.key in failed } }
        ?: AutoChar.scopeOf(convJs(conv))
    val specs = batchesOf(scope).associateBy { it.key }
    val done = meta.strings("doneBatches")
    val planned = meta.strings("plannedBatches").ifEmpty { specs.keys.toList() }
    val retry = (if (raw == "running") planned - done.toSet() else failed).filter { it in specs }.distinct()
    val reasons = meta["failedReasons"] as? JsonObject
    val batches = retry.map { key ->
        AutoCharService.BatchResult(key, specs.getValue(key).title, "failed",
            reason = reasons?.text(key).orEmpty().ifBlank { "上次生成未完成" })
    }
    val state = Js.fromJson(conv.rpState) as? JObj
    val hasCard = Js.strOrEmpty(RpState.getBlock(state, "character")?.get("content")).isNotBlank()
    val status = when {
        raw == "running" -> if (done.isEmpty()) "failed" else "partial"
        raw == "done" && !hasCard -> "failed"
        else -> raw
    }
    val message = when {
        raw == "running" -> "上次生成中断，已完成的内容已保留"
        status == "partial" -> if (hasCard) "部分批次失败，已保留成功字段" else "角色卡未生成"
        status == "already" -> "已有角色卡，未覆盖"
        status == "done" -> "已写入角色设定"
        else -> "上次生成失败"
    }
    return AutoCharService.Outcome(
        ok = hasCard && (status == "done" || status == "partial"), scope = scope, status = status,
        applied = meta.strings("applied"), dropped = meta.strings("dropped"), failedBatches = retry,
        state = state, opening = meta.text("opening"), batches = batches, message = message,
        overwrite = (meta["overwrite"] as? JsonPrimitive)?.booleanOrNull == true,
    )
}
