package com.aichat.app.plugins.rp

import com.aichat.app.data.repo.JsonDocStore
import com.aichat.app.data.store.MemFileStore
import com.aichat.app.domain.*
import com.aichat.app.domain.model.*
import com.aichat.app.plugins.PluginRegistryImpl
import com.aichat.app.plugins.js.JObj
import com.aichat.app.plugins.js.Js
import com.aichat.app.ui.chat.Versions
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class RpPathIntegrationTest {
    private val store = JsonDocStore(MemFileStore(), "rp-memory.json")
    private val settings = AppSettings(providers = emptyList())
    private val host = PluginRegistryImpl.createDefault()
    private val conv = Conversation("c", "书店", "p", "model", 1, 1,
        listOf(Message("u", Role.USER, "我想选绿色书签"), Message("a", Role.ASSISTANT, "青禾喜欢绿茶。")),
        templateId = "t-rp-immersive")
    private val raw = """[{"type":"fact","text":"青禾喜欢绿茶","kind":"confirmed","sources":[2],"quote":"喜欢绿茶"}]"""
    private val key = RpMemoryOps.bucketKey(conv.id, null)
    private fun bucket() = Js.fromJson(store.load()[key]) as JObj
    private fun ledger(c: Conversation) = RpMemoryCore.renderLedger(RpEvidence(c).ledger(bucket()))
    private fun rows(c: Conversation) = RpMemoryOps.currentEntries(store.load(), key, c)
    private fun context(c: Conversation) = RequestContext(c, ProviderConfig("p","vendor","Vendor",ProviderType.OPENAI,"", emptyList()),
        c.model, "基础", listOf(WireMessage(Role.USER, "青禾喜欢绿茶吗？", srcId = "q")), ChatOptions(), settings, "q")

    @Test fun ordinaryChatAndCardGeneratorStayUnchanged() = runTest {
        for (id in listOf(null, "t-rp-cardgen")) {
            val plain = context(conv.copy(templateId = id))
            assertEquals("基础", host.runBeforeRequest(plain) {}.systemPrompt)
        }
        val guarded = host.runBeforeRequest(context(conv)) {}
        assertTrue("尊重拒绝" in guarded.systemPrompt)
        assertEquals("基础", DeepSeekRpStylePlugin.originalSystemPrompt(guarded))
    }

    @Test fun extractsOnFreshStoreOnlyFromUsableMessages() = runTest {
        val c = conv.copy(messages = conv.messages + Message("bad", Role.ASSISTANT, "未完成", truncated = true))
        var prompt = ""
        val p = RpMemoryPlugin(host, store) { _, s, _ -> prompt = s; raw }
        assertEquals(1, p.extractNow(c, settings).getOrThrow().first)
        assertTrue("[2] 青禾喜欢绿茶" in prompt)
        assertFalse("未完成" in prompt)
        assertEquals("a", rows(c).single()["sourceMsgId"]!!.jsonPrimitive.content)
        assertTrue("喜欢绿茶" in ledger(c))
        assertEquals(0, p.extractNow(c, settings).getOrThrow().first)
        assertEquals(1, rows(c).size)
    }

    @Test fun switchBackAfterReloadRecoversOnlySupportedFacts() = runTest {
        val p = RpMemoryPlugin(host, store) { _, _, _ -> raw }
        p.extractNow(conv, settings).getOrThrow()
        val branch = conv.copy(messages = Versions.addVersion(conv.messages, 1, buildJsonObject { put("content", "青禾喝水。") }))
        assertTrue(rows(branch).isEmpty())
        assertTrue(ledger(branch).isEmpty())
        val restored = branch.copy(messages = Versions.select(branch.messages, 1, 0))
        assertEquals(1, rows(restored).size)
        val id = rows(restored).single()["id"]!!.jsonPrimitive.content
        store.update { RpMemoryOps.setPinned(it, key, id, true) }
        val fresh = RpMemoryPlugin(host, store) { _, _, _ -> null }
        assertTrue("MEMORY_RECALL" in fresh.onBeforeRequest(context(restored)) {}.messages.last().content)
        assertFalse("MEMORY_RECALL" in fresh.onBeforeRequest(context(branch)) {}.messages.last().content)
        store.update { RpMemoryOps.setDisabled(it, key, id, true) }
        assertTrue(ledger(restored).isEmpty())
        store.update { RpMemoryOps.remove(it, key, id) }
        assertTrue(RpEvidence.rows(bucket(), "ledger").isEmpty())
    }

    @Test fun editedAncestorAndDeletedSourceInvalidateBothReadPaths() = runTest {
        RpMemoryPlugin(host, store) { _, _, _ -> raw }.extractNow(conv, settings).getOrThrow()
        for (path in listOf(conv.messages.dropLast(1), listOf(conv.messages.first().copy(content = "书签换成红色"), conv.messages.last()))) {
            val edited = conv.copy(messages = path)
            assertTrue(rows(edited).isEmpty())
            assertTrue(ledger(edited).isEmpty())
        }
    }

    @Test fun staleSuccessAndFailureCannotSetWatermark() = runTest {
        for (fail in listOf(true, false)) {
            var current = conv
            val p = RpMemoryPlugin(host, store, latest = { current }) { _, _, _ ->
                current = conv.copy(messages = conv.messages.dropLast(1))
                if (fail) error("old branch")
                raw
            }
            p.extractNow(conv, settings)
            assertTrue(store.load().isEmpty())
        }
    }

    @Test fun concurrentManualUpdateWins() = runTest {
        val p = RpMemoryPlugin(host, store) { _, _, _ ->
            store.update { RpMemoryOps.add(it, key, "fact", "手动添加", emptyList(), 20L) }
            raw
        }
        p.extractNow(conv, settings).getOrThrow()
        assertEquals("手动添加", rows(conv).single()["text"]!!.jsonPrimitive.content)
    }

    @Test fun badReferencesNeverBecomeFacts() = runTest {
        val fake = raw.replace("喜欢绿茶\"", "喜欢红茶\"")
        val reply = """[${fake.drop(1).dropLast(1)},{"text":"传闻","sources":[99],"kind":"confirmed","quote":"青禾"},
            {"text":"可能是周日","kind":"inference"},{"text":"店里有猫","kind":"claim"}]"""
        RpMemoryPlugin(host, store) { _, _, _ -> reply }.extractNow(conv, settings).getOrThrow()
        assertEquals(3, rows(conv).size)
        assertTrue(ledger(conv).isBlank())
        val text = RpMemoryCore.renderInjection(RpEvidence.rows(bucket(), "entries"))
        assertTrue("推测，未经证实" in text && "说法，未经证实" in text)
        assertFalse("传闻" in text)
    }

    @Test fun conflictingFactOnlyReplacesWithinItsBranch() = runTest {
        RpMemoryPlugin(host, store) { _, _, _ -> raw }.extractNow(conv, settings).getOrThrow()
        val next = conv.copy(messages = conv.messages + Message("u2", Role.USER, "现在青禾讨厌绿茶"))
        val changed = raw.replace("喜欢", "讨厌").replace("[2]", "[3]")
        RpMemoryPlugin(host, store) { _, _, _ -> changed }.extractNow(next, settings).getOrThrow()
        assertTrue("讨厌" in ledger(next))
        assertFalse("喜欢" in ledger(next))
        assertTrue("喜欢" in ledger(conv))
        assertFalse("讨厌" in ledger(conv))
    }

    @Test fun invalidChaptersAndTriggersAreRetiredButManualBlocksSurvive() {
        val state = Json.parseToJsonElement("""{"blocks":[{"id":"memory","content":"手工"}],
            "chapters":[{"coveredIds":["u"]},{"coveredIds":["a"]}],"loreFired":[{"anchorId":"a"}],
            "window":{"startId":"a"},"ledger":[{"sourceMsgId":"a"}]}""").jsonObject
        val result = RpHistory.replace(conv.copy(rpState = state), conv.messages.dropLast(1), edited = true).rpState
        assertEquals(state["blocks"], result["blocks"])
        assertEquals(1, result["chapters"]!!.jsonArray.size)
        assertEquals(1, result["archive"]!!.jsonArray.size)
        assertTrue(result["ledger"]!!.jsonArray.isEmpty())
        assertTrue(result["loreFired"]!!.jsonArray.isEmpty())
        assertEquals(JsonNull, result["window"]!!.jsonObject["startId"])
    }

    @Test fun renumberingAndKeepingOnlyDoNotLoseTheSelectedMemory() = runTest {
        val path = Versions.addVersion(conv.messages, 1, buildJsonObject { put("content", "青禾喜欢绿茶。") })
        val new = conv.copy(messages = path)
        RpMemoryPlugin(host, store) { _, _, _ -> raw }.extractNow(new, settings).getOrThrow()
        assertTrue(rows(conv).isEmpty())
        assertEquals(1, rows(new.copy(messages = Versions.removeVersion(path, 1, 0))).size)
        assertEquals(1, rows(new.copy(messages = Versions.keepOnly(path, 1))).size)
        val legacy = new.copy(messages = listOf(path.first(), path.last().copy(extras = JsonObject(emptyMap()))))
        assertEquals(RpEvidence.stamp(legacy), RpEvidence.stamp(legacy.copy(messages = Versions.keepOnly(legacy.messages, 1))))
    }

    @Test fun sharedPersonaHasSeparateCheckpointsAndFacts() = runTest {
        val one = conv.copy(personaName = "店员")
        val two = one.copy(id = "other", messages = listOf(one.messages.first(), one.messages.last().copy(content = "青禾讨厌绿茶。")))
        val p = RpMemoryPlugin(host, store) { c, _, _ -> if (c.id == one.id) raw else raw.replace("喜欢", "讨厌") }
        p.extractNow(one, settings).getOrThrow()
        p.extractNow(two, settings).getOrThrow()
        val shared = RpMemoryOps.bucketKey(one.id, one.personaName)
        val bucket = Js.fromJson(store.load()[shared]) as JObj
        assertEquals(setOf(one.id, two.id), (bucket["cursors"] as Map<*, *>).keys)
        assertTrue("喜欢" in RpMemoryCore.renderLedger(RpEvidence(one).ledger(bucket)))
        assertTrue("讨厌" in RpMemoryCore.renderLedger(RpEvidence(two).ledger(bucket)))
        assertEquals(1, RpMemoryOps.currentEntries(store.load(), shared, one).size)
    }

    @Test fun productionAutoExtractionWaitsForDurableResponseAndStartsWithEmptyStore() {
        val full = conv.copy(messages = (1..20).flatMap { i -> conv.messages.map { it.copy(id = it.id + i) } })
        val p = RpMemoryPlugin(host, store, latest = { full }) { _, _, _ -> raw }
        val result = TurnResult(true, 200, null, full.messages.last())
        p.onAfterResponse(result, context(full))
        assertTrue(store.load().isEmpty())
        p.onTurnSaved(full, settings)
        val until = System.currentTimeMillis() + 5000
        while (store.load().isEmpty() && System.currentTimeMillis() < until) Thread.sleep(10)
        assertEquals(1, rows(full).size)
    }
}
