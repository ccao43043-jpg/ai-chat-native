package com.aichat.app.plugins.rp

import com.aichat.app.data.repo.JsonDocStore
import com.aichat.app.domain.ChatPlugin
import com.aichat.app.domain.RequestContext
import com.aichat.app.domain.Slot
import com.aichat.app.domain.model.AppSettings
import com.aichat.app.domain.model.Conversation
import com.aichat.app.domain.model.Role
import com.aichat.app.plugins.PluginHost
import com.aichat.app.plugins.js.JObj
import com.aichat.app.plugins.js.Js
import com.aichat.app.plugins.js.jobj
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonObject

/** 按当前采用路径筛选记忆；新提取的剧情按会话隔离，既有手工角色资料仍可共享。 */
class RpMemoryPlugin(
    private val host: PluginHost,
    private val store: JsonDocStore,
    private val latest: (suspend (String) -> Conversation?)? = null,
    /** 用「当前模型」跑一次抽取请求；返回 null 表示没有可用服务商/失败。 */
    private val ask: suspend (Conversation, String, String?) -> String?,
) : ChatPlugin {

    override val id: String = "rpmemory"
    override val name: String = "结构化记忆"
    override val defaultEnabled: Boolean = false
    override val perConversation: Boolean = false

    override fun inactiveReason(conv: Conversation, settings: com.aichat.app.domain.model.AppSettings): String =
        "本对话还没有抽取过记忆（默认每 20 轮抽一次，可在记忆面板手动提取）"
    /** 结构化记忆只往末条 user 尾部追加召回（S3） */
    override fun slots(): List<Slot> = listOf(Slot.S3_RECALL)

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val running = HashSet<String>()

    override suspend fun onBeforeRequest(ctx: RequestContext, status: (String?) -> Unit): RequestContext {
        val idx = ctx.messages.indexOfLast { it.role == Role.USER }
        if (idx < 0) return ctx
        val bucket = bucketOf(charKey(ctx.conv)) ?: return ctx
        val entries = RpEvidence(ctx.conv).visible(entriesOf(bucket))
        if (entries.isEmpty()) return ctx

        val cfg = cfgOf(ctx.settings)
        val q = ctx.messages.subList(maxOf(0, idx - 2), idx + 1)
            .joinToString("\n") { it.content }
        val lastA = ctx.messages.subList(0, idx).lastOrNull { it.role == Role.ASSISTANT }
        val mood = (ctx.conv.extras["affect"] as? JsonObject)
            ?.let { (it["mood"] ?: it["label"]) }
            ?.let { if (it is kotlinx.serialization.json.JsonPrimitive && it.isString) it.content else "" }
            ?: ""
        val pinKw = entries.filter { Js.truthy(it["pinned"]) && !Js.truthy(it["disabled"]) }
            .flatMap { (it["keywords"] as? List<*>)?.mapNotNull { k -> k?.toString() } ?: emptyList() }

        val opt = jobj(
            "maxInject" to cfg.maxInject,
            "pinBudget" to cfg.pinBudget,
            "memTokens" to cfg.memTokens,
            "retrieval" to cfg.retrieval,
            "minScore" to cfg.minScore,
            "tau" to cfg.tau,
            "mmrLambda" to cfg.mmrLambda,
            // rpcache 用真实 usage 校准出来的系数，记忆条目也按同一把尺子折：否则同一次请求里
            // 「分层预算」按校准值算、「记忆预算」按未校准值算，两条预算的判断互相矛盾。
            "calib" to calibOf(ctx.conv),
            "nowTurn" to userTurns(ctx.conv),
            "expand" to jobj(
                "context" to (mood + " " + (lastA?.content ?: "").takeLast(200)),
                "pinnedKeywords" to pinKw,
            ),
        )
        val sel = RpMemoryCore.selectRelevant(entries, q, opt)
        val inj = RpMemoryCore.renderInjection(sel)
        if (inj.isEmpty()) return ctx

        if (com.aichat.app.domain.recallUnified(ctx.settings)) {
            ctx.fragments.add(com.aichat.app.domain.Slot.S3_RECALL, "rpmemory", inj,
                com.aichat.app.plugins.TokenEstimator.text(inj), com.aichat.app.domain.RecallBus.P_MEMORY)
            val meta0 = JsonObject(ctx.meta.toMutableMap().also {
                it["rpmemory"] = Js.toJson(jobj("ids" to sel.map { e -> e["id"] }))
            })
            return ctx.copy(meta = meta0)
        }

        val msgs = ctx.messages.toMutableList()
        val m = msgs[idx]
        msgs[idx] = m.copy(content = RpMemoryCore.appendToContent(m.content, inj))
        val meta = JsonObject(ctx.meta.toMutableMap().also {
            it["rpmemory"] = Js.toJson(jobj("ids" to sel.map { e -> e["id"] }))
        })
        return ctx.copy(messages = msgs, meta = meta)
    }

    override fun onAfterResponse(result: com.aichat.app.domain.TurnResult, ctx: RequestContext): Conversation? {
        // With a repository, wait for the final (affect-stripped) response to be saved.
        if (latest == null && result.ok) schedule(ctx.conv, ctx.settings)
        return null
    }

    override fun onTurnSaved(conv: Conversation, settings: AppSettings) {
        if (latest != null) schedule(conv, settings)
    }

    private fun schedule(conv: Conversation, settings: AppSettings) {
        val cfg = cfgOf(settings)
        val bucket = bucketOf(charKey(conv)) ?: jobj()
        val cursor = (bucket["cursors"] as? Map<*, *>)?.get(conv.id) as? Map<*, *> ?: bucket
        val previous = (cursor["lastTurn"] as? Number)?.toInt() ?: 0
        val current = RpEvidence(conv)
        val lastTurn = if (current.accepts(cursor["lastProof"] as? String)) previous else 0
        if (RpMemoryCore.shouldExtract(userTurns(conv), lastTurn, cfg.interval)) {
            scope.launch { extract(conv, settings, manual = false) }
        }
    }

    /** 立即提取（面板「立即提取」用）。返回 `(added, merged)`；`skipped` 表示已有一次在跑。 */
    suspend fun extractNow(conv: Conversation, settings: AppSettings): Result<Pair<Int, Int>> =
        runCatching { extract(conv, settings, manual = true) ?: (0 to 0) }

    /** 提取一次；返回 (added, merged)。JS 的 extract() 等价物。 */
    private suspend fun extract(conv: Conversation, settings: AppSettings, manual: Boolean): Pair<Int, Int>? {
        val key = charKey(conv)
        val proof = RpEvidence.stamp(conv)
        val turns = userTurns(conv)
        val snapshot = store.load()[key]
        suspend fun current(): Boolean {
            val read = latest ?: return true
            val fresh = read(conv.id) ?: return false
            return charKey(fresh) == key && RpEvidence.matches(fresh, proof)
        }
        fun save(items: List<JObj>, error: String = ""): Pair<Int, Int> {
            var counts = 0 to 0
            val saved = store.update { doc ->
                // A manual removal, disable or pin while awaiting the model wins over extraction.
                if (doc[key] != snapshot) return@update doc
                val bucket = Js.fromJson(doc[key]) as? JObj ?: jobj()
                val now = System.currentTimeMillis()
                if (items.isNotEmpty()) {
                    counts = RpEvidence(conv).append(bucket, window(conv, settings), items, now, turns, manual)
                }
                bucket["lastTurn"] = turns
                bucket["lastProof"] = proof
                if (!conv.personaName.isNullOrEmpty()) {
                    val cursors = bucket["cursors"] as? JObj ?: jobj()
                    cursors[conv.id] = jobj("lastTurn" to turns, "lastProof" to proof)
                    bucket["cursors"] = cursors
                }
                bucket["lastAt"] = now
                bucket["lastError"] = error
                JsonObject(doc + (key to Js.toJson(bucket)))
            }
            checkNotNull(saved) { "记忆写入失败" }
            return counts
        }
        synchronized(running) { if (!running.add(key)) return null }
        try {
            val msgs = window(conv, settings)
            if (msgs.isEmpty() || !current()) return 0 to 0
            val bucket = Js.fromJson(snapshot) as? JObj ?: jobj()
            val entries = RpEvidence(conv).visible(entriesOf(bucket)).filter { it["disabled"] != true && it["supersededBy"] == null }
            val prompt = RpMemoryCore.evidencePrompt(
                msgs.map { (_, m) -> jobj("role" to m.role.wire, "content" to m.content) }, entries,
            )
            val rpSettings = Js.fromJson(conv.rpState) as? JObj
            val summaryModel = ((rpSettings?.get("settings") as? JObj)?.get("summary_model"))
                ?.let { Js.str(it) }?.ifEmpty { null }
            val raw = ask(conv, prompt, summaryModel) ?: throw IllegalStateException("没有可用的服务商或模型")
            if (!current()) return 0 to 0
            return save(RpMemoryCore.parseExtraction(raw))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Back off only on the path that actually failed.
            runCatching { if (current()) save(emptyList(), e.message ?: "提取失败") }
            if (manual) throw e
            return null
        } finally {
            synchronized(running) { running.remove(key) }
        }
    }

    private fun window(conv: Conversation, settings: AppSettings) =
        conv.messages.withIndex().filter { RpEvidence.usable(it.value) }.takeLast(cfgOf(settings).window * 2)

    private fun cfgOf(settings: AppSettings) = RpMemoryCore.settingsOf(host.config(settings, id))

    /**
     * rpcache 校准出来的 token 系数（`rpState.calib`）。拿不到就按 1.0（未校准），
     * 夹到 0.5–2.5 与 [RpCacheCore.calibrate] 一致——这是「同一个请求里两条预算用同一把尺子」的唯一保证。
     */
    private fun calibOf(conv: Conversation): Double {
        val v = (conv.rpState["calib"] as? kotlinx.serialization.json.JsonPrimitive)
            ?.takeIf { !it.isString }?.content?.toDoubleOrNull() ?: return 1.0
        return if (v.isNaN() || v <= 0.0) 1.0 else v.coerceIn(0.5, 2.5)
    }

    private fun bucketOf(key: String): JObj? {
        val all = store.load()
        val b = all[key] as? JsonObject ?: return null
        return Js.fromJson(b) as? JObj
    }

    private fun entriesOf(bucket: JObj): List<JObj> =
        (bucket["entries"] as? List<*>)?.mapNotNull { it as? JObj } ?: emptyList()

    /** 与 JS 的 `charKey` 一致：有角色卡按角色卡共享，否则按对话隔离 */
    private fun charKey(conv: Conversation): String =
        RpMemoryCore.charKey(conv.id, conv.personaName?.takeIf { it.isNotEmpty() })

    private fun userTurns(conv: Conversation): Int =
        conv.messages.count { it.role == Role.USER && it.error == null }


}
