package com.aichat.app.plugins.rp

import com.aichat.app.domain.model.AppSettings
import com.aichat.app.domain.model.Conversation
import com.aichat.app.domain.model.Message
import com.aichat.app.domain.model.PromptTemplate
import com.aichat.app.domain.model.Role
import com.aichat.app.plugins.js.JObj
import com.aichat.app.plugins.js.Js
import com.aichat.app.plugins.js.jobj
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `AutoCharService` = AutoChar 纯函数 + 一次真实请求 + 写回结果。
 * 这层的价值在「世界里不乱写」：绑了世界就只补角色卡，世界块必须逐字节不变。
 */
class AutoCharServiceTest {

    // 模型按旧版协议回「【标题】正文」分段，不是 JSON
    private val characterReply = "【角色卡】\n- 姓名：阿澈\n- 身份：渔村守灯人\n【示例对白】\n阿澈：今晚风向不对。"

    @Test fun batchGenerationRetainsAgencyEvenWithCustomSkills() {
        val svc = service(null)
        for (field in listOf("rules", "opening", "fewshot")) {
            val scope = if (field == "fewshot") AutoChar.Scope.CHARACTER_ONLY else AutoChar.Scope.FULL
            val prompt = svc.buildBatchPrompt(scope, "书店", "", null, "自定义文风", listOf(field), jobj())
            assertTrue("自定义文风" in prompt && "亲历或被告知" in prompt && "实际事件支撑" in prompt)
            assertTrue("玩家自行决定" in prompt)
            if (field == "opening") assertTrue("留出回应空间" in prompt)
            if (field == "fewshot") assertTrue("不替玩家说话" in prompt && "【开场白】" !in prompt)
        }
    }

    private fun service(reply: String?) = AutoCharService { _, _ -> reply }

    private fun templates(): List<PromptTemplate> = listOf(
        PromptTemplate(
            id = "t-rp-immersive", name = "沉浸式 RP（全自动）", emoji = "🎬", content = "按分层设定扮演",
            tags = listOf("角色扮演"), pinned = true, builtin = true, skill = false,
        ),
        PromptTemplate(
            id = "t-rp-cardgen", name = "角色卡生成", emoji = "🃏", content = "输出 8 段",
            tags = listOf("角色扮演"), pinned = true, builtin = true, skill = true,
        ),
    )

    private fun settings(mode: String = "auto") = AppSettings(providers = emptyList(), autoCharMode = mode)

    /** 用 RpState.setBlock 造一份真实结构的分层设定 */
    private fun state(vararg blocks: Pair<String, String>): JsonObject {
        // 必须从 RpState.newState() 起手：setBlock 按 id 在 blocks 列表里找块，空 jobj 会直接抛
        var st: JObj = RpState.newState()
        blocks.forEachIndexed { i, (id, text) ->
            @Suppress("UNCHECKED_CAST")
            st = RpState.setBlock(st, id, text, 1_700_000_000_000L + i)["state"] as JObj
        }
        return Js.toJson(st) as JsonObject
    }

    private fun conv(
        worldId: String? = null,
        rpState: JsonObject = state("world" to "海边渔村，终年雾气。"),
        templateId: String? = "t-rp-immersive",
    ): Conversation {
        val t = 1_700_000_000_000L
        return Conversation(
            id = "c1", title = "海边渔村", providerId = "p1", model = "mock-1",
            createdAt = t, updatedAt = t,
            messages = listOf(Message(id = "u1", role = Role.USER, content = "我想当个守灯人", createdAt = t)),
            systemPrompt = "按分层设定扮演",
            templateId = templateId,
            rpState = rpState,
            extras = if (worldId != null) {
                JsonObject(mapOf("worldId" to JsonPrimitive(worldId), "worldName" to JsonPrimitive("海边渔村")))
            } else {
                JsonObject(emptyMap())
            },
        )
    }

    /** 走 service 自己那条路读世界块，避免测试和实现各读一套 */
    private fun worldOf(c: Conversation): String {
        val svc = service(null)
        return AutoChar.worldOf(svc.convJs(c))?.world.orEmpty()
    }

    @Test
    fun inWorldOnlyTouchesCharacterAndKeepsWorldByteIdentical() = runBlocking {
        val before = conv()
        val worldBefore = worldOf(before)
        assertTrue(worldBefore.contains("终年雾气"))

        val out = service(characterReply).generate(before, templates(), settings())

        assertTrue(out.ok)
        assertEquals(AutoChar.Scope.CHARACTER_ONLY, out.scope)
        // applied 里是中文标题（TITLES 的值），跟设置面板显示的一致
        assertEquals(listOf("角色卡", "示例对白"), out.applied)
        val after = before.copy(rpState = Js.toJson(out.state!!) as JsonObject)
        assertEquals(worldBefore, worldOf(after))
    }

    @Test
    fun worldIdAloneNarrowsScopeEvenWhenBlocksAreEmpty() = runBlocking {
        val c = conv(worldId = "w1", rpState = JsonObject(emptyMap()))
        val out = service(characterReply).generate(c, templates(), settings())
        assertEquals(AutoChar.Scope.CHARACTER_ONLY, out.scope)
        assertTrue(out.ok)
    }

    @Test
    fun existingCharacterIsNotOverwritten() = runBlocking {
        val c = conv(rpState = state("world" to "海边渔村", "character" to "- 姓名：老周"))
        val out = service(characterReply).generate(c, templates(), settings())
        assertFalse(out.ok)
        assertEquals("already", out.status)
        assertEquals("这个世界的角色卡已经有了，没有覆盖", out.message)
    }

    @Test
    fun fullScopeStillWritesWorldWhenNotBoundToAWorld() = runBlocking {
        val c = conv(templateId = "t-rp-immersive", rpState = JsonObject(emptyMap()))
        val out = service("【世界观】\n只有一片雾\n【角色卡】\n- 姓名：阿澈").generate(c, templates(), settings())
        assertEquals(AutoChar.Scope.FULL, out.scope)
        assertTrue(out.ok)
        assertEquals("partial", out.status)
        assertTrue(out.message.contains("部分批次"))
        assertTrue(out.applied.contains("世界观"))
        assertTrue(out.applied.contains("角色卡"))
    }

    @Test
    fun modelFailureReturnsFailedInsteadOfThrowing() = runBlocking {
        val out = service(null).generate(conv(), templates(), settings())
        assertFalse(out.ok)
        assertEquals("failed", out.status)
        assertEquals("模型没有返回完整内容", out.message)
    }

    @Test
    fun offerHonoursModeAndPrerequisites() {
        val svc = service(characterReply)
        assertTrue(svc.offer(conv(), templates(), settings("auto")))
        assertTrue(svc.offer(conv(), templates(), settings("ask")))
        assertFalse(svc.offer(conv(), templates(), settings("off")))
        // 已经有角色卡 → 不再问
        assertFalse(
            svc.offer(
                conv(rpState = state("world" to "w", "character" to "- 姓名：老周")),
                templates(), settings(),
            )
        )
    }

    @Test
    fun missingCharacterDoesNotMarkBatchDoneOrWriteWorld() = runBlocking {
        val c = conv(rpState = JsonObject(emptyMap()))
        val svc = service("【世界观】\n只有一片雾")
        val out = svc.generate(c, templates(), settings())
        assertFalse(out.ok)
        assertEquals("failed", out.status)
        assertTrue("必须明确可重跑", "world_character" in out.failedBatches)
        assertTrue(out.batches.first().reason.contains("角色卡"))
        assertTrue(out.applied.isEmpty())
    }

    @Test
    fun singleBatchPromptDoesNotIncludeFullSkillContract() = runBlocking {
        val prompts = mutableListOf<String>()
        val svc = AutoCharService { _, prompt -> prompts += prompt; characterReply }
        svc.generate(conv(), templates(), settings(), skill = "必须输出完整 8 段，不要省略。")
        assertEquals(2, prompts.size)
        assertTrue(prompts.none { it.contains("必须输出完整 8 段") })
        assertTrue(prompts.first().contains("输出 1 段"))
    }

    @Test
    fun retryOfFullScopeUsesOriginalScopeEvenAfterWorldWritten() = runBlocking {
        val c = conv(rpState = state("world" to "不改动", "character" to "- 姓名：阿澈"))
        val out = service("【RP规则】\n- 不代写用户\n【输出格式】\n- 台词用引号")
            .generate(c, templates(), settings(), only = listOf("rules_format"))
        assertEquals(AutoChar.Scope.FULL, out.scope)
        assertEquals("done", out.status)
        assertTrue(out.applied.contains("RP规则"))
        assertEquals("不改动", worldOf(c.copy(rpState = Js.toJson(out.state) as JsonObject)))
    }

    @Test
    fun firstTurnPersistsCardAndMetaBeforeReturningWithoutExtraAssistant() = runBlocking {
        val writes = mutableListOf<Conversation>()
        val c = conv()
        val prepared = service(characterReply).prepareFirstTurn(c, templates(), settings(), { writes += it })
        assertEquals(c.messages, prepared.messages)
        assertTrue(writes.isNotEmpty())
        assertEquals(prepared, writes.last())
        assertTrue( (prepared.extras["autoChar"] as JsonObject)["status"] == JsonPrimitive("done"))
        assertTrue(RpCacheCore.staticText(Js.fromJson(prepared.rpState) as JObj, "").contains("阿澈"))
    }

    @Test
    fun explicitPluginOffSkipsAutomaticCostAndWrite() = runBlocking {
        var calls = 0
        val svc = AutoCharService { _, _ -> calls++; characterReply }
        val c = conv()
        val disabled = settings().copy(plugins = JsonObject(mapOf("rpcache" to JsonObject(mapOf("enabled" to JsonPrimitive(false))))))
        assertEquals(c, svc.prepareFirstTurn(c, templates(), disabled, { error("不得写盘") }))
        assertEquals(0, calls)
    }

    @Test fun emptySectionCannotStealTheNextHeader() {
        val blank = AutoChar.parseBatch("【世界观】\n\n【角色卡】\n- 姓名：阿澈", listOf("world", "character"))
        assertFalse("world" in blank)
        assertEquals("- 姓名：阿澈", blank["character"])
        assertTrue(AutoChar.parseBatch("【角色卡】\n【示例对白】\n这是另一段正文", listOf("character")).isEmpty())
        val aliases = AutoChar.parseBatch("【RP 规则】\n自定\n【回复格式】\n短句", listOf("rules", "format"))
        assertEquals("自定", aliases["rules"])
        assertEquals("短句", aliases["format"])
    }

    @Test fun overwriteSurvivesFailedGenerationAndRestartButManualEditsWin() = runBlocking {
        val c = conv(rpState = state("world" to "海边渔村", "character" to "- 姓名：老周"))
        var saved = c
        var calls = 0
        val failing = AutoCharService { _, _ -> calls++; null }
        val first = failing.generateSaved(c, templates(), settings(), overwrite = true) { update, _ -> saved = update }
        assertEquals(1, calls)
        assertEquals("failed", first.status)
        assertEquals(c.rpState, saved.rpState)
        val prompts = mutableListOf<String>()
        val restored = AutoCharService { _, prompt -> prompts += prompt; characterReply }
        val last = restored.restoreOutcome(saved)!!
        assertTrue(last.overwrite)
        assertEquals(listOf("character", "fewshot"), last.failedBatches)
        val edited = saved.copy(rpState = state("world" to "海边渔村", "character" to "- 姓名：刚改过"))
        assertEquals(null, restored.restoreOutcome(edited))
        val rejected = restored.generate(edited, templates(), settings(), only = last.failedBatches)
        assertFalse(rejected.ok)
        assertTrue(prompts.isEmpty())
        // 真实重试入口使用保存的生成意图，即使调用方没有重新传 overwrite 也不能丢失。
        val result = restored.generateSaved(saved, templates(), settings(), only = last.failedBatches) { update, _ -> saved = update }
        assertEquals("done", result.status)
        assertTrue(prompts.first().contains("老周"))
        assertTrue(prompts.none { it.contains("输出 8 段") })
        assertEquals(2, prompts.size)
        assertEquals(worldOf(c), worldOf(saved))
        assertTrue(Js.str(RpState.getBlock(result.state, "character")?.get("content")).contains("阿澈"))
        assertTrue(restored.restoreOutcome(saved)!!.failedBatches.isEmpty())
    }

    @Test fun interruptedRetryKeepsItsSubsetAndNeverRewritesWorld() = runBlocking {
        var saved = conv(rpState = JsonObject(emptyMap()))
        val replies = listOf("【世界观】\n海边\n【角色卡】\n阿澈", null,
            "【示例对白】\n阿澈：晚安\n【禁止事项】\n不说谎", "【写作风格】\n朴素\n【开场白】\n夜深了。").iterator()
        val svc = AutoCharService { _, _ -> replies.next() }
        val openings = mutableListOf<String>()
        svc.generateSaved(saved, templates(), settings()) { update, opening ->
            opening?.let { openings += it }
            saved = update
        }
        // 真实非空开场白仍然只在最终持久化时交付一次。
        assertEquals(listOf("夜深了。"), openings)
        val partial = svc.restoreOutcome(saved)!!
        assertEquals(listOf("rules_format"), partial.failedBatches)
        val interrupted = AutoCharService { _, _ -> throw kotlinx.coroutines.CancellationException("停止") }
        try {
            interrupted.generateSaved(saved, templates(), settings(), only = partial.failedBatches) { update, _ -> saved = update }
            org.junit.Assert.fail("取消必须中断请求")
        } catch (_: kotlinx.coroutines.CancellationException) { }
        val retry = svc.restoreOutcome(saved)!!
        assertEquals(AutoChar.Scope.FULL, retry.scope)
        assertEquals(listOf("rules_format"), retry.failedBatches)
        val result = service("【RP规则】\n只演自己的角色\n【输出格式】\n短句")
            .generateSaved(saved, templates(), settings(), only = retry.failedBatches) { update, opening ->
                assertEquals(null, opening)
                saved = update
            }
        assertEquals("done", result.status)
        assertEquals("海边", worldOf(saved))
        assertEquals(1, result.batches.size)
    }

    @Test fun firstTurnSkipsAskOffOrdinaryAndLocalPluginOffWithoutCharging() = runBlocking {
        var calls = 0
        val svc = AutoCharService { _, _ -> calls++; characterReply }
        val off = JsonObject(mapOf("rpcache" to JsonObject(mapOf("enabled" to JsonPrimitive(false)))))
        val disabled = conv().copy(extras = JsonObject(mapOf("plugins" to off)))
        val ordinary = conv(templateId = null, rpState = JsonObject(emptyMap()))
        val withCard = conv(rpState = state("character" to "老周"))
        for ((c, mode) in listOf(conv() to "ask", conv() to "off", disabled to "auto", ordinary to "auto", withCard to "auto")) {
            assertEquals(c, svc.prepareFirstTurn(c, templates(), settings(mode), { error("不应落盘") }))
        }
        assertEquals(0, calls)
    }

    @Test
    fun skillContentIsPickedFromCardgenTemplate() {
        val svc = service(characterReply)
        assertEquals("输出 8 段", svc.skillOf(templates()))
        assertEquals(null, svc.skillOf(emptyList()))
    }
}
