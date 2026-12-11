package com.aichat.app.plugins.rp

import com.aichat.app.domain.ChatPlugin
import com.aichat.app.domain.RequestContext
import com.aichat.app.domain.model.AppSettings
import com.aichat.app.domain.model.Conversation
import com.aichat.app.domain.model.PromptTemplate
import com.aichat.app.plugins.js.JObj
import com.aichat.app.plugins.js.Js
import com.aichat.app.plugins.js.jobj
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.util.Locale

class DeepSeekRpStylePlugin(
    private val templates: () -> List<PromptTemplate> = { emptyList() },
) : ChatPlugin {
    override val id = "deepseek-rp-style"
    override val name = "DeepSeek RP 风格"
    override val defaultEnabled = true
    override val perConversation = true

    override fun canActivate(conv: Conversation, settings: AppSettings): Boolean =
        inactiveReason(conv, settings).isEmpty()

    override fun autoActive(conv: Conversation, settings: AppSettings): Boolean = true

    override fun inactiveReason(conv: Conversation, settings: AppSettings): String = when {
        !isDeepSeek(conv.model) -> "当前模型不是 DeepSeek"
        !isRoleplay(conv) -> "当前对话未识别为 RP"
        else -> ""
    }

    internal fun isRoleplay(conv: Conversation): Boolean {
        if (conv.templateId == "t-rp-cardgen") return false
        val template = templates().firstOrNull { it.id == conv.templateId }
        val templateData = template?.let { listOf(jobj("id" to it.id, "tags" to it.tags, "skill" to it.skill)) }
        if (AutoChar.isRpTemplate(jobj("templateId" to conv.templateId), templateData)) return true

        val state = Js.fromJson(conv.rpState) as? JObj
        val character = RpState.getBlock(state, "character")?.get("content") as? String
        if (hasCharacterText(character)) return true
        val worldData = jobj(
            "worldId" to Js.fromJson(conv.extras["worldId"]),
            "worldRef" to Js.fromJson(conv.extras["worldRef"]),
            "plugins" to jobj("rpcache" to jobj("state" to state)),
        )
        if (WorldResolver.of(worldData) != null) return true
        if (RpLoreCore.loreOf(state).any { entry ->
                entry["enabled"] != false && (entry["content"] as? String)?.isNotBlank() == true
            }) return true
        val promptCard = AutoChar.parseBatch(conv.systemPrompt, listOf("character"))["character"] as? String
        return hasCharacterText(promptCard)
    }

    private fun hasCharacterText(text: String?): Boolean =
        text != null && placeholderLine.replace(text, "").isNotBlank()

    override suspend fun onBeforeRequest(ctx: RequestContext, status: (String?) -> Unit): RequestContext {
        if (!isDeepSeek(ctx.model) || STYLE_PROMPT in ctx.systemPrompt) return ctx
        val system = if (ctx.systemPrompt.isEmpty()) STYLE_PROMPT else ctx.systemPrompt + "\n\n" + STYLE_PROMPT
        return ctx.copy(systemPrompt = system, meta = JsonObject(ctx.meta + (APPLIED to JsonPrimitive(true))))
    }

    companion object {
        private val placeholderLine = Regex("(?m)^[ \\t]*(?:-[ \\t]*)?(?:[^{}\\r\\n：:]+[：:][ \\t]*)?\\{\\{[^{}\\r\\n]+\\}\\}[ \\t]*$")
        private val modelId = Regex("(?:deepseek-[a-z0-9][a-z0-9._-]*|deepseek(?:-ai)?/[a-z0-9][a-z0-9._-]*)")
        private const val APPLIED = "deepSeekRpStyleApplied"
        internal const val BOUNDARIES = "【RP 场景】只接续当前分支的时间、地点和在场人物。玩家自己决定台词、行动、感受与承诺。NPC 只凭亲历或明确获知的信息回应，不能读取旁白里的私密信息。传闻与推测不是事实。关系变化要有具体事件支撑，尊重拒绝。玩家明确纠正设定时采用修正，不复述规则。"
        internal const val STYLE_PROMPT = "【RP 对话风格】\n按角色卡和示例对白写角色的用词、句长和反应。先接对方最后一句话或刚做的动作。闲聊可以只回一句或做一个动作，重要场景可展开。让细节表现情绪，少总结或用问题收尾。\n" + BOUNDARIES

        internal fun isDeepSeek(model: String): Boolean =
            modelId.matches(model.trim().substringBefore(':').lowercase(Locale.ROOT))

        /** Keep the RP state's baseline tied to the user's prompt, including when the switch changes. */
        internal fun originalSystemPrompt(ctx: RequestContext): String = when {
            ctx.meta["rpGuardApplied"] == JsonPrimitive(true) ->
                if (ctx.systemPrompt == BOUNDARIES) "" else ctx.systemPrompt.removeSuffix("\n\n" + BOUNDARIES)
            ctx.meta[APPLIED] != JsonPrimitive(true) -> ctx.systemPrompt
            ctx.systemPrompt == STYLE_PROMPT -> ""
            else -> ctx.systemPrompt.removeSuffix("\n\n" + STYLE_PROMPT)
        }
    }
}
