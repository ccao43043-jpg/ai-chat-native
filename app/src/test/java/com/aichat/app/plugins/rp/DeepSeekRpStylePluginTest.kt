package com.aichat.app.plugins.rp

import com.aichat.app.domain.RequestContext
import com.aichat.app.domain.ChatOptions
import com.aichat.app.domain.WireMessage
import com.aichat.app.domain.model.AppSettings
import com.aichat.app.domain.model.Conversation
import com.aichat.app.domain.model.PromptTemplate
import com.aichat.app.domain.model.ProviderConfig
import com.aichat.app.domain.model.ProviderType
import com.aichat.app.domain.model.Role
import com.aichat.app.plugins.PluginActivation
import com.aichat.app.plugins.PluginRegistryImpl
import com.aichat.app.plugins.TokenEstimator
import com.aichat.app.ui.settings.PluginToggles
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.*
import org.junit.Test

class DeepSeekRpStylePluginTest {
    private val provider = ProviderConfig("ds", "deepseek", "DS", ProviderType.OPENAI, "https://api.deepseek.com", emptyList())
    private val settings = AppSettings(providers = listOf(provider))
    private val plugin = DeepSeekRpStylePlugin()
    private val style = DeepSeekRpStylePlugin.STYLE_PROMPT
    private val base = "角色只说短句。\n"
    private val rp = Conversation("c", "夜班", provider.id, "deepseek-chat", 1L, 1L, emptyList(),
        systemPrompt = base, templateId = "t-rp-immersive")

    private fun json(text: String) = Json.parseToJsonElement(text).jsonObject

    private fun context(conv: Conversation = rp, config: AppSettings = settings, model: String = conv.model) =
        RequestContext(conv, provider, model, conv.systemPrompt.orEmpty(),
            listOf(WireMessage(Role.USER, "有人敲门。", srcId = "u")), ChatOptions(), config, "u")

    @Test fun recognizesDirectAndNamespacedDeepSeekModelIds() {
        listOf("deepseek-chat", "deepseek-v4-flash", " DeepSeek/DeepSeek-R1:free ", "deepseek-ai/deepseek-v3")
            .forEach { assertTrue(it, DeepSeekRpStylePlugin.isDeepSeek(it)) }
        listOf("", "deepseek-", "deepseek/foo/bar", "deepseek-ai/", "google/gemini", "other/deepseek-r1", "not-deepseek-r1")
            .forEach { assertFalse(it, DeepSeekRpStylePlugin.isDeepSeek(it)) }
    }

    @Test fun recognizesExistingRoleplayEvidenceWithoutInterpretingChatText() {
        val template = PromptTemplate("custom", "RP", "", "", listOf("角色扮演"), false, false, false)
        val custom = DeepSeekRpStylePlugin { listOf(template, template.copy(id = "skill", skill = true)) }
        val plain = rp.copy(templateId = null, systemPrompt = null)
        assertTrue(custom.canActivate(rp, settings))
        assertTrue(custom.canActivate(plain.copy(templateId = "custom"), settings))
        assertFalse(custom.canActivate(plain.copy(templateId = "skill"), settings))
        assertFalse(custom.canActivate(plain.copy(title = "RP：角色卡"), settings))
        assertFalse(custom.canActivate(plain.copy(systemPrompt = "【角色卡】\n- 姓名：{{name}}"), settings))
        assertTrue(custom.canActivate(plain.copy(systemPrompt = "【角色卡】\n- 姓名：纪川"), settings))
        val card = plain.copy(rpState = json("""{"blocks":[{"id":"character","content":"茶馆老板，寡言"}]}"""))
        assertTrue(custom.canActivate(card, settings))
        assertFalse(custom.canActivate(card.copy(templateId = "t-rp-cardgen"), settings))
        assertTrue(custom.canActivate(plain.copy(extras = json("""{"worldId":"harbor"}""")), settings))
        assertTrue(custom.canActivate(plain.copy(rpState = json("""{"worldRef":{"id":"harbor"}}""")), settings))
        assertTrue(custom.canActivate(plain.copy(rpState = json("""{"lore":[{"content":"码头晚上关门"}]}""")), settings))
        assertFalse(custom.canActivate(plain.copy(rpState = json("""{"lore":[{"content":""},{"enabled":false,"content":"停用"}]}""")), settings))
    }

    @Test fun appliesOnceAndPreservesOriginalRequestData() = runBlocking {
        val ctx = context()
        val styled = plugin.onBeforeRequest(ctx) {}
        assertEquals(base + "\n\n" + style, styled.systemPrompt)
        assertEquals(base, DeepSeekRpStylePlugin.originalSystemPrompt(styled))
        assertEquals(ctx, styled.copy(systemPrompt = ctx.systemPrompt, meta = ctx.meta))
        assertSame(styled, plugin.onBeforeRequest(styled) {})
        val empty = context(rp.copy(systemPrompt = null))
        assertEquals("", DeepSeekRpStylePlugin.originalSystemPrompt(plugin.onBeforeRequest(empty) {}))
        val incompatible = context(model = "google/gemini-3-flash")
        assertSame(incompatible, plugin.onBeforeRequest(incompatible) {})
        assertTrue(TokenEstimator.text(style) <= 220)
        assertTrue(RpCacheCore.estimateTokens(style) <= 220)
    }

    @Test fun registryHonorsOverridesAndUsesStableRpBudget() = runBlocking {
        val reg = PluginRegistryImpl.createDefault()
        val character = rp.copy(rpState = json("""{"blocks":[{"id":"character","content":"码头值夜人"}]}"""))
        val off = PluginToggles.withEnabled(settings, plugin.id, false)
        val before = reg.runBeforeRequest(context(character, off)) {}
        val after = reg.runBeforeRequest(context(character)) {}
        val again = reg.runBeforeRequest(context(character)) {}
        val onlyStyle = reg.runBeforeRequest(context(character, PluginToggles.withEnabled(settings, "rpcache", false))) {}
        assertEquals(1, Regex(Regex.escape(style)).findAll(after.systemPrompt).count())
        assertTrue(style in onlyStyle.systemPrompt)
        assertEquals(after.systemPrompt, again.systemPrompt)
        assertEquals(after.trace.stableHash, again.trace.stableHash)
        assertEquals(before.messages, after.messages)
        assertEquals(before.opts, after.opts)
        assertTrue(after.trace.conflicts().none { plugin.id in it })
        fun used(ctx: RequestContext) = ctx.meta.getValue("rpBudget").jsonObject.getValue("used").jsonPrimitive.content.toInt()
        assertTrue(used(after) > used(before))
        val disabled = character.copy(extras = PluginToggles.withConvEnabled(character.extras, plugin.id, false))
        assertFalse(plugin.id in reg.runBeforeRequest(context(disabled)) {}.activePlugins)
        assertEquals("本对话已关闭", PluginActivation.rowOf(plugin.id)?.reason)
        val forced = character.copy(extras = PluginToggles.withConvEnabled(character.extras, plugin.id, true))
        val other = forced.copy(model = "google/gemini-3-flash")
        assertFalse(plugin.id in reg.runBeforeRequest(context(other)) {}.activePlugins)
        assertEquals("当前模型不是 DeepSeek", PluginActivation.rowOf(plugin.id)?.reason)
        val plain = forced.copy(templateId = null, rpState = JsonObject(emptyMap()))
        assertFalse(plugin.id in reg.runBeforeRequest(context(plain)) {}.activePlugins)
        assertEquals("当前对话未识别为 RP", PluginActivation.rowOf(plugin.id)?.reason)
        assertTrue(plugin.id in reg.runBeforeRequest(context(forced)) {}.activePlugins)
        assertEquals(true, PluginActivation.rowOf(plugin.id)?.active)
        assertEquals(JsonPrimitive(true), forced.extras.getValue("plugins").jsonObject.getValue(plugin.id).jsonObject["enabled"])
    }
}
