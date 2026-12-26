package com.aichat.app.ui.chat

import com.aichat.app.domain.StreamEvent
import com.aichat.app.domain.model.AppSettings
import com.aichat.app.domain.model.Conversation
import com.aichat.app.domain.model.Message
import com.aichat.app.domain.model.ProviderConfig
import com.aichat.app.domain.model.Role
import com.aichat.app.domain.model.Usage
import com.aichat.app.data.files.FileText
import com.aichat.app.net.ProviderRules
import com.aichat.app.plugins.js.JObj
import com.aichat.app.plugins.js.Js
import com.aichat.app.plugins.rp.RpState
import com.aichat.app.plugins.rp.RpHistory
import com.aichat.app.ui.common.UiDeps
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull


/**
 * 聊天页逻辑（与 Compose 无关，可 JVM 单测）。只依赖契约：ChatRepository / SettingsRepository / ChatEngine。
 *
 * 与引擎的分工（照 app.js：UI 的 regenerate()/editMsg() 先整理版本，再交给 runChat()）：
 *  - 重新生成：UI 先 Versions.addVersion（或失败/空回复原位清空）并保存，再调 engine.regenerate(convId, 该消息 id)，引擎原位写入；
 *  - 编辑并重发：UI 在用户消息上 addVersion，追加一条空助手消息并保存，再对它调 engine.regenerate；
 *  - 续写：直接 engine.continueGeneration，引擎在同一条消息后追加。
 */
class ChatController(
    private val deps: UiDeps,
    private val scope: CoroutineScope,
    private val now: () -> Long = System::currentTimeMillis,
    /** 进程被杀后恢复：上次打开的对话 id（SavedStateHandle）；null = 打开最近的对话 */
    restoredConvId: String? = null,
    /** 当前对话变化时回调（ViewModel 写回 SavedStateHandle） */
    private val onConvIdChange: (String?) -> Unit = {},
) {
    private val _state = MutableStateFlow(ChatUiState())
    val state: StateFlow<ChatUiState> = _state.asStateFlow()

    /**
     * 流式热数据：text / reasoning 每 [FLUSH_MS] 合并更新一次。只有 live 气泡订阅它，
     * 主 [state] 只在流开始 / Started / 结束等结构性时刻变化——增量 tick 不再触发整屏重组（评审 §5.1）。
     */
    private val _streams = MutableStateFlow<Map<String, Streaming>>(emptyMap())
    val streams: StateFlow<Map<String, Streaming>> = _streams.asStateFlow()

    /**
     * 思考等级（**按模型**：服务商 + 模型名一份，跨对话共享）的即时覆盖层。
     *
     * 真相存在 `settings.extras.thinkingLevels`（见 [ProviderRules.withLevel]），落盘由 settings 仓库负责；
     * 这里只是为了「点一下立刻变蓝」：settings 的 update 要等一次磁盘写，弹层不应当为此卡一下。
     * 键是 `providerId|model`，与存储键同一套（[ProviderRules.thinkingKey]）。
     */
    private val _thinking = MutableStateFlow<Map<String, String>>(emptyMap())
    val thinking: StateFlow<Map<String, String>> = _thinking.asStateFlow()

    /** 某个模型此刻生效的档位（先看覆盖层，再回落到 settings，最后才是 auto） */
    fun thinkingLevelOf(providerId: String?, model: String?): String =
        _thinking.value[ProviderRules.thinkingKey(providerId, model)]
            ?: ProviderRules.levelFor(settings.value.extras, providerId, model)

    /**
     * Flex 档（**按服务商**：只有 OpenRouter 有；键就是 providerId）的即时覆盖层，与 [_thinking] 同一套
     * 「先盖即时值、落盘后撤」。真相存在 `settings.extras.flexProviders`（见 [ProviderRules.withFlex]）。
     */
    private val _flex = MutableStateFlow<Map<String, Boolean>>(emptyMap())
    val flex: StateFlow<Map<String, Boolean>> = _flex.asStateFlow()

    /** 某服务商此刻生效的 Flex 档（先看覆盖层，再回落 settings；服务商从没设过时回落当前模型串） */
    fun flexOnOf(providerId: String?, currentModel: String?): Boolean =
        _flex.value[providerId ?: ""]
            ?: ProviderRules.resolveFlex(settings.value.extras, providerId, currentModel)

    /** 单个对话的流式热流；未在流式时发 null。UI 里 remember(convId) 后 collect */
    fun streamOf(convId: String?): Flow<Streaming?> = _streams.map { it[convId] }.distinctUntilChanged()

    /** 对话是否在生成（只翻转开始 / 结束两个沿）；根部收集它给输入条 / 操作行用 */
    fun busyOf(convId: String?): Flow<Boolean> = _streams.map { it.containsKey(convId) }.distinctUntilChanged()

    // 手动角色生成与普通聊天互斥，按会话隔离，切换对话不会解除旧会话的守卫。
    private val roleBusy = MutableStateFlow<Set<String>>(emptySet())
    fun roleBusyOf(id: String?): Flow<Boolean> = roleBusy.map { id != null && id in it }.distinctUntilChanged()
    @Synchronized fun beginRoleGeneration(id: String): Boolean {
        if (_streams.value.containsKey(id) || id in roleBusy.value) return false
        roleBusy.update { it + id }
        return true
    }
    fun endRoleGeneration(id: String) = roleBusy.update { it - id }

    /** 当前对话是否在生成（含角色书；守卫与测试用） */
    fun isStreaming(): Boolean = _streams.value.containsKey(_state.value.convId) || _state.value.convId?.let { it in roleBusy.value } == true

    /** 当前对话进行中的流（非响应式快照） */
    fun currentStream(): Streaming? = _streams.value[_state.value.convId]

    private val jobs = HashMap<String, Job>()
    @Volatile private var touched = false

    val index get() = deps.chats.index
    val settings get() = deps.settings.settings

    init {
        if (restoredConvId != null) select(restoredConvId, restoring = true)
        // 启动：打开最近一次的对话
        if (restoredConvId == null) scope.launch {
            val first = deps.chats.index.first { it.isNotEmpty() }.first()
            if (!touched && _state.value.convId == null) select(first.id)
        }
    }

    init {
        scope.launch {
            var last: String? = "\u0000"
            state.collect { st -> if (st.convId != last) { last = st.convId; onConvIdChange(st.convId) } }
        }
    }

    fun setDraftImages(list: List<String>) = _state.update { it.copy(draftImages = list) }
    fun setDraftFiles(list: List<JsonObject>) = _state.update { it.copy(draftFiles = list) }

    fun consumeToast() = _state.update { it.copy(toast = null) }
    fun toast(msg: String) = _state.update { it.copy(toast = msg) }

    fun select(id: String?) = select(id, restoring = false)

    /** 当前对话的流稳定视图（选会话时随 convId 一起设置，避免切到流式中的会话时丢 live 气泡） */
    private fun streamViewOf(id: String?): StreamView? = id?.let { sid -> _streams.value[sid]?.let { it.view() } }

    private fun select(id: String?, restoring: Boolean) {
        touched = true
        if (id == null) { _state.update { it.copy(convId = null, conv = null, stream = null, completedReveal = null) }; return }
        _state.update { it.copy(convId = id, stream = streamViewOf(id), completedReveal = null) }
        scope.launch {
            val c = runCatching { deps.chats.load(id) }.getOrNull()
            // 恢复的对话已不存在（被删 / 数据被替换）→ 退回打开最近的对话
            if (c == null && restoring) {
                val first = deps.chats.index.value.firstOrNull()
                _state.update { if (it.convId == id) it.copy(convId = first?.id, stream = null) else it }
                if (first != null) select(first.id)
                return@launch
            }
            val s = settings.value
            val normalized = c?.let { normalizeConversationTarget(it, s) }
            _state.update { if (it.convId == id) it.copy(conv = normalized) else it }
            if (normalized != null && normalized != c) runCatching { deps.chats.save(normalized) }
        }
    }

    /** 旧会话可能带着重复 `:flex`，或开关已与模型串不一致；加载时按唯一入口修一次。 */
    private fun normalizeConversationTarget(c: Conversation, s: AppSettings): Conversation {
        val p = s.providers.firstOrNull { it.id == c.providerId } ?: return c
        if (!ProviderRules.isOpenRouterProvider(p) || c.model.isBlank()) return c
        val flex = _flex.value[p.id] ?: ProviderRules.resolveFlex(s.extras, p.id, c.model)
        val model = ProviderRules.effectiveModel(c.model, flex) ?: return c
        return if (model == c.model) c else c.copy(model = model)
    }

    /** 新建对话；当前对话本就是空的时直接复用（与旧版一致，避免一堆空对话） */
    fun newConversation() {
        val cur = _state.value.conv
        touched = true
        if (cur != null && cur.messages.isEmpty() && !isStreaming()) return
        _state.update { it.copy(convId = null, conv = null, stream = null, completedReveal = null) }
    }

    fun delete(id: String) {
        scope.launch {
            jobs[id]?.let { deps.engine.stop(id); it.cancel(); it.join() }
            deps.chats.delete(id)
            if (_state.value.convId == id) {
                _state.update { it.copy(convId = null, conv = null, stream = null, completedReveal = null) }
                deps.chats.index.value.firstOrNull()?.let { select(it.id) }
            }
        }
    }

    fun rename(id: String, title: String) {
        val t = title.trim().ifEmpty { return }
        scope.launch {
            val c = deps.chats.load(id) ?: return@launch
            save(c.copy(title = t), touch = false)
        }
    }

    /**
     * RP 状态块编辑：把内容写进 `conv.rpState` 的对应块。
     * `RpState.setBlock` 返回的是 `{state, changed}` 包裹，不是 state 本身。
     */
    fun setRpBlock(id: String, blockId: String, content: String) =
        setRpBlocks(id, mapOf(blockId to content))

    /**
     * 一次写多块。**必须合并成一次 load/save**：面板一次保存会改好几个块，
     * 逐块调 [setRpBlock] 会各自 load 一份快照再写回，后写的把先写的覆盖掉（踩过）。
     */
    /**
     * 套用世界模板：写块 + （空对话时）把开场白作为第一条助手消息插进去。
     *
     * 旧版 `app.js` 的 applyWorld 就是这么做的 —— 只填系统提示词的话，用户第一眼看到的是空白对话，
     * 会以为世界没生效。开场白只在对话没有任何消息时补，避免把已聊到一半的对话覆盖掉。
     */
    fun applyWorld(id: String, world: com.aichat.app.domain.model.World) {
        if (id in roleBusy.value || _streams.value.containsKey(id)) { toast("请先等待当前生成结束"); return }
        scope.launch {
            val c = deps.chats.load(id) ?: return@launch
            val at = System.currentTimeMillis().toDouble()
            var next = c.copy(rpState = applyWorldRpState(c.rpState, world.blocks, at) ?: c.rpState)
            if (world.greeting.isNotBlank() && next.messages.isEmpty()) {
                next = next.copy(messages = next.messages + Message(newId(), Role.ASSISTANT, world.greeting, now()))
            }
            save(next, touch = next.messages.isNotEmpty())
        }
    }
    /** 把插件算好的 rpState 整体写回（章节摘要/合并后由面板调用） */
    fun setRpStateJson(id: String, state: JsonObject) {
        if (id in roleBusy.value || _streams.value.containsKey(id)) { toast("请先等待当前生成结束"); return }
        scope.launch {
            val c = deps.chats.load(id) ?: return@launch
            save(c.copy(rpState = state), touch = false)
        }
    }

    /**
     * AutoChar 的本地检查点：角色书按字段批生成，每批结束都要落盘，
     * 进程被杀后仍能看到已写入字段。meta 写到 conv.extras.autoChar；
     * opening 仅在最终结果时按正文去重插入。
     */
    suspend fun saveAutoChar(
        id: String,
        rpState: JsonObject? = null,
        meta: JsonObject? = null,
        opening: String? = null,
    ) {
        val c = deps.chats.load(id) ?: return
        var next = c
        if (rpState != null) next = next.copy(rpState = rpState)
        if (meta != null) {
            val extras = next.extras.toMutableMap()
            extras["autoChar"] = meta
            next = next.copy(extras = JsonObject(extras))
        }
        val text = opening?.trim().orEmpty()
        var appended = false
        if (text.isNotEmpty() && next.messages.none { it.role == Role.ASSISTANT && it.content.trim() == text }) {
            next = next.copy(messages = next.messages + Message(newId(), Role.ASSISTANT, text, now()))
            appended = true
        }
        save(next, touch = appended)
    }

    fun setRpBlocks(id: String, blocks: Map<String, String>) {
        if (id in roleBusy.value || _streams.value.containsKey(id)) { toast("请先等待当前生成结束"); return }
        if (blocks.isEmpty()) return
        scope.launch {
            val c = deps.chats.load(id) ?: return@launch
            val now = System.currentTimeMillis().toDouble()
            save(c.copy(rpState = setRpBlocksRpState(c.rpState, blocks, now) ?: c.rpState), touch = false)
        }
    }

    /**
     * 保存 RP 预算参数（max_context / output_reserve / safety_margin / 章节上限 / 触发阈值 / 保留轮数）。
     *
     * 只写数值、只认非负整数；值为空或非法就跳过，避免把手滑清空的输入框写成 0 把上下文锁死。
     * 唯一例外是 summary_model（字符串，摘要省钱档）：空串合法 = 摘要走主模型。
     */
    fun setRpSettings(id: String, values: Map<String, String>) {
        if (id in roleBusy.value || _streams.value.containsKey(id)) { toast("请先等待当前生成结束"); return }
        if (values.isEmpty()) return
        scope.launch {
            val c = deps.chats.load(id) ?: return@launch
            val raw = Js.fromJson(c.rpState) as? JObj ?: JObj()
            val st = RpState.normalizeState(raw)
            val s = (st["settings"] as? JObj) ?: JObj()
            values.forEach { (key, text) ->
                if (key == "summary_model") {
                    s[key] = text.trim()
                    return@forEach
                }
                val v = text.trim().toIntOrNull() ?: return@forEach
                if (v < 0) return@forEach
                when (key) {
                    // 摘要三项在 settings.summary 里，其余在 settings 顶层
                    "chapter_cap_tokens", "trigger_tokens", "keep_recent_turns" -> {
                        val sum = (s["summary"] as? JObj) ?: JObj()
                        sum[key] = v
                        s["summary"] = sum
                    }
                    else -> s[key] = v
                }
            }
            st["settings"] = s
            save(c.copy(rpState = Js.toJson(st) as? JsonObject ?: c.rpState), touch = false)
        }
    }

    /**
     * RP 面板在「新对话」上也要能用：没有对话就先建一个（与 [send] 里的懒创建同一套）。
     * 这样用户可以先写世界观/角色卡，再发第一句。
     */
    fun openRpPanel(): Conversation? = _state.value.conv

    fun ensureConversation() {
        if (_state.value.conv != null) return
        val target = currentTarget() ?: run { toast("请先在设置里添加服务商和模型"); return }
        scope.launch {
            if (_state.value.conv != null) return@launch
            val c = deps.chats.create(target.first.id, target.second)
            _state.update { it.copy(convId = c.id, conv = c) }
        }
    }

    /** 当前生效的服务商 / 模型：对话自己的优先，否则用 settings.lastProviderId/lastModel，再否则第一个可用的 */
    fun currentTarget(s: AppSettings = settings.value): Pair<ProviderConfig, String>? {
        val c = _state.value.conv
        val pid = c?.providerId?.takeIf { it.isNotEmpty() } ?: s.lastProviderId
        val p = s.providers.firstOrNull { it.id == pid } ?: s.providers.firstOrNull { it.models.any { m -> m.isNotBlank() } } ?: return null
        val wanted = c?.model?.takeIf { c.providerId == p.id && it.isNotEmpty() } ?: s.lastModel.takeIf { s.lastProviderId == p.id }
        val m = wanted?.takeIf { it.isNotEmpty() } ?: p.models.firstOrNull { it.isNotBlank() } ?: return null
        val effective = if (ProviderRules.isOpenRouterProvider(p)) {
            val flex = _flex.value[p.id] ?: ProviderRules.resolveFlex(s.extras, p.id, m)
            ProviderRules.effectiveModel(m, flex) ?: m
        } else m
        return p to effective
    }

    fun setModel(providerId: String, model: String) {
        val s = settings.value
        val p = s.providers.firstOrNull { it.id == providerId }
        val normalized = if (ProviderRules.isOpenRouterProvider(p)) {
            val flex = _flex.value[providerId] ?: ProviderRules.resolveFlex(s.extras, providerId, model)
            ProviderRules.effectiveModel(model, flex) ?: model
        } else model
        scope.launch {
            deps.settings.update { it.copy(lastProviderId = providerId, lastModel = normalized) }
            val c = _state.value.conv ?: return@launch
            save(c.copy(providerId = providerId, model = normalized), touch = false)
        }
    }

    /**
     * 思考等级。**按模型存**（服务商 + 模型名一份，写进 `settings.extras.thinkingLevels`）：
     * 思考深度是模型的属性，不是这段对话的属性 —— 同一个模型什么时候聊都该是同一个档位，
     * 换个对话不该重置，重启也不该丢。
     *
     * 落盘：交给 settings 仓库（`deps.settings.update`），它是整份设置文件；
     * 对话不再承担存储（1.7.5 及更早写在 `conv.extras.thinkingLevel`，引擎仍读它做兜底）。
     *
     * `auto` 也照原样存字符串：删键会落成 JSON null，读回来「既非有值也非缺键」，还得再归一一次。
     */
    fun setThinkingLevel(level: String) {
        val c = _state.value.conv
        if (c == null) { toast("没有打开的对话"); return }
        val lv = ProviderRules.normalizeThinkingLevel(level)
        val key = ProviderRules.thinkingKey(c.providerId, c.model)
        // 先盖一层即时值：点一下马上变蓝，不等 settings 那次磁盘写
        _thinking.update { it + (key to lv) }
        val p = settings.value.providers.firstOrNull { it.id == c.providerId }
        toast("思考等级：" + ProviderRules.thinkingLabel(lv) + " → " + ProviderRules.thinkingWireHint(p, c.model, lv))
        scope.launch {
            deps.settings.update { s -> s.copy(extras = ProviderRules.withLevel(s.extras, c.providerId, c.model, lv)) }
            // 写完之后把自己这层覆盖撤掉，之后一律以 settings 为准（避免这层旧值盖住别处改的设置）
            _thinking.update { m -> m - key }
        }
    }

    /**
     * Flex 档。**按服务商存**（写进 `settings.extras.flexProviders`，false 也留痕）：
     * Flex 是服务商的计费档位，不是模型的属性也不是对话的属性 —— 同一服务商换模型、换对话、重启都沿用，
     * 弹层重开不许再从「当前模型串」重播种（1.7.9 及更早的旧 bug：重开弹层把 `:flex` 悄悄洗掉，多付 37%）。
     *
     * 不需要对话存在：键是服务商，开关在弹层里点，与当前选中哪个模型无关。
     */
    fun setFlexOn(providerId: String?, on: Boolean) {
        val key = providerId ?: ""
        // 先盖一层即时值：点一下立刻翻转，不等 settings 那次磁盘写
        _flex.update { it + (key to on) }
        scope.launch {
            val s = settings.value
            val p = s.providers.firstOrNull { it.id == providerId }
            val isOr = ProviderRules.isOpenRouterProvider(p)
            val current = _state.value.conv
            val applyToCurrent = isOr && current?.providerId == providerId
            val normalized = if (applyToCurrent) ProviderRules.effectiveModel(current?.model, on) else null
            if (applyToCurrent && current != null && normalized != null && normalized != current.model) {
                val updated = current.copy(model = normalized)
                _state.update { if (it.conv?.id == updated.id) it.copy(conv = updated) else it }
                save(updated, touch = false)
            }
            deps.settings.update { st ->
                val patchLast = isOr && st.lastProviderId == providerId
                st.copy(
                    extras = ProviderRules.withFlex(st.extras, providerId, on),
                    lastModel = if (patchLast && normalized != null) normalized else st.lastModel,
                )
            }
            _flex.update { m -> m - key }
        }
    }

    /** app.js applyTemplate：tpl=null 为清空；RP 对话先确认（RP_WARN）；已在使用时提示 */
    fun planApplyTemplate(tplId: String?, name: String?, emoji: String?, text: String, skill: Boolean = false): Plan {
        val c = _state.value.conv
        val rp = rpOn(c)
        if (tplId == null) {
            if (c?.systemPrompt.isNullOrEmpty() && c?.templateId == null) return Plan.Toast("当前没有系统提示词")
            val go = { setConversationSystem("", null, null, null, JsonObject(mapOf("kind" to JsonPrimitive("clear")))); toast("已清空本对话的系统提示词") }
            if (rp) return Plan.Ask("清空系统提示词？", RP_WARN, "仍然清空") { go() }
            go(); return Plan.Done
        }
        if (text == (c?.systemPrompt ?: "") && c?.templateId == tplId) return Plan.Toast("已经在使用「$name」")
        val go = {
            setConversationSystem(text, tplId, name, emoji, JsonObject(mapOf("kind" to JsonPrimitive("template"), "name" to JsonPrimitive(name ?: ""))))
            toast(if (skill) "已启用「$name」：直接发一句想法或贴旧设定；之后可说「精修一下」「加秘密」等"
                else "已切换为「$name」" + if (c?.messages?.isNotEmpty() == true) "，从下一条消息开始生效" else "")
        }
        if (rp) return Plan.Ask("切换为「$name」？", RP_WARN, "切换") { go() }
        go(); return Plan.Done
    }

    /** app.js setConvSystem：模板键 templateId/templateName/templateEmoji 是旧版对话 JSON 顶层键（D 契约 #o 类型化字段）。
     *  RP 对话且规范化后内容变了 → RPCache.explicitBaseUpdate（C 的钩子）。JS 只在对话已有消息或 plugins 时保存；这里没有对话就先建一个 */
    fun setConversationSystem(text: String, templateId: String?, templateName: String?, templateEmoji: String?,
                              cause: JsonObject = JsonObject(emptyMap())) {
        scope.launch {
            val c = _state.value.conv ?: deps.chats.create(currentTarget()?.first?.id ?: "", currentTarget()?.second ?: "")
            val before = c.systemPrompt ?: ""
            // 契约 #o：模板键是 Conversation 的类型化字段（编码为顶层键；清除 = 三个都 null → 删键）
            var nc = if (templateId != null) c.copy(systemPrompt = text, templateId = templateId, templateName = templateName ?: "", templateEmoji = templateEmoji ?: "")
                else c.copy(systemPrompt = text, templateId = null, templateName = null, templateEmoji = null)
            if (rpOn(nc)) nc = ChatMounts.rp?.systemPromptChanged(nc, before, text, cause, now()) ?: nc
            _state.update { it.copy(convId = c.id) }
            save(nc, touch = false)
        }
    }

    /** app.js startFromPersona：新对话 + 助手的服务商/模型/系统提示词/温度；角色卡世界书 → rpcache；开场白作为首条助手消息 */
    fun startFromPersona(p: com.aichat.app.domain.model.Persona) {
        if (isStreaming()) { toast("请先停止当前生成"); return }
        scope.launch {
            val s = settings.value
            val cur = currentTarget(s)
            val prov = s.providers.firstOrNull { it.id == p.providerId && p.providerId.isNotEmpty() && it.hasKey }
            val providerId = prov?.id ?: cur?.first?.id ?: ""
            val model = if (prov != null) p.model.ifEmpty { prov.models.firstOrNull { it.isNotBlank() } ?: cur?.second ?: "" } else cur?.second ?: ""
            val c0 = deps.chats.create(providerId, model)
            val ex = c0.extras.toMutableMap()
            ex["personaId"] = JsonPrimitive(p.id)
            p.temperature?.let { ex["temperature"] = JsonPrimitive(it) }
            val lore = (p.extras["loreText"] as? JsonPrimitive)?.content.orEmpty()
            var c = c0.copy(systemPrompt = p.systemPrompt, personaName = p.name, personaEmoji = p.emoji, extras = JsonObject(ex))
            if (lore.isNotEmpty()) {
                c = ChatMounts.rp?.setLore(c, lore) ?: c
                c = c.copy(extras = com.aichat.app.ui.settings.PluginToggles.withConvEnabled(c.extras, "rpcache", true))
            }
            val first = (p.extras["firstMes"] as? JsonPrimitive)?.content.orEmpty()
            if (first.isNotEmpty()) c = c.copy(messages = c.messages + Message(newId(), Role.ASSISTANT, first, now(),
                extras = JsonObject(mapOf("model" to JsonPrimitive(model), "personaName" to JsonPrimitive(p.name), "personaEmoji" to JsonPrimitive(p.emoji)))))
            _state.update { it.copy(convId = c.id, conv = c) }
            save(c, touch = true)
            toast("已切换到「${p.name}」" + if (lore.isNotEmpty()) "（已导入世界书）" else "")
        }
    }

    /** 用世界模板开一个新对话：写入 RP 块，空对话时插入开场白。 */
    fun startFromWorld(w: com.aichat.app.domain.model.World) {
        if (isStreaming()) { toast("请先停止当前生成"); return }
        scope.launch {
            val s = settings.value
            val cur = currentTarget(s)
            val providerId = cur?.first?.id ?: ""
            val model = cur?.second ?: ""
            val c0 = deps.chats.create(providerId, model, w.name.ifBlank { "新对话" })
            var st = RpState.normalizeState(JObj())
            val at = System.currentTimeMillis().toDouble()
            w.blocks.forEach { (blockId, obj) ->
                val text = (obj["content"] as? kotlinx.serialization.json.JsonPrimitive)?.takeIf { it.isString }?.content.orEmpty()
                if (text.isNotBlank()) {
                    val res = RpState.setBlock(st, blockId, text, at, null)
                    st = res["state"] as? JObj ?: st
                }
            }
            var c = c0.copy(
                title = w.name.ifBlank { c0.title },
                rpState = Js.toJson(st) as? kotlinx.serialization.json.JsonObject ?: c0.rpState,
                templateName = w.name,
                templateEmoji = w.emoji.ifBlank { "🌍" },
            )
            if (w.greeting.isNotBlank()) {
                c = c.copy(messages = listOf(Message(newId(), Role.ASSISTANT, w.greeting, now())))
            }
            _state.update { it.copy(convId = c.id, conv = c) }
            save(c, touch = true)
            toast("已用「${w.name.ifBlank { "世界" }}」开始对话")
        }
    }

    /** 发送时联网搜索开关（settings.searchOn，同旧版输入框左侧地球按钮） */
    fun setSearchOn(on: Boolean) {
        scope.launch { deps.settings.update { it.copy(searchOn = on) }; toast(if (on) "联网搜索已开启" else "联网搜索已关闭") }
    }

    /** 对话级插件开关：conv.extras.plugins[id].enabled */
    fun setConversationPlugin(pluginId: String, on: Boolean) {
        if (isStreaming()) { toast("请先等待当前生成结束"); return }
        val c = _state.value.conv ?: return
        scope.launch { save(c.copy(extras = com.aichat.app.ui.settings.PluginToggles.withConvEnabled(c.extras, pluginId, on)), touch = false) }
    }

    /** 单个对话导出（与旧版 exportConvLegacy 同格式，由数据层生成） */
    suspend fun exportJson(id: String): String = deps.chats.exportJson(id)

    fun titleOf(id: String): String = deps.chats.index.value.firstOrNull { it.id == id }?.title ?: "对话"

    // ---------------- 发送 / 生成 ----------------

    fun send(text: String, images: List<String>, files: List<JsonObject> = emptyList()): Boolean {
        val body = text.trim()
        if (body.isEmpty() && images.isEmpty() && files.isEmpty()) return false
        if (isStreaming()) { toast("请先等待当前生成结束"); return false }
        val target = currentTarget()
        if (target == null) { toast("请先在设置里添加服务商和模型"); return false }
        if (searchNotReady()) return false
        scope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
            val conv = _state.value.conv ?: deps.chats.create(target.first.id, target.second).also { c ->
                _state.update { it.copy(convId = c.id, conv = c, stream = null) }
            }
            val pending = Message(PENDING_USER_ID, Role.USER, body, now(), images = images, files = files)
            // 契约 #m：files 交给引擎存进用户消息 files[]，请求时由引擎按 app.js toRequestMsg 展开（扫描版 PDF 提示也在引擎）
            startStream(conv.id, Streaming(conv.id, conv.messages, pending, startedAt = now())) {
                deps.engine.send(conv.id, body, images, files.map { com.aichat.app.data.codec.AttachmentCodec.decode(it) })
            }
        }
        return true
    }

    // ---------------- RP / 冻结 ----------------
    /** app.js rpOn：本对话 rpcache 插件是否生效 */
    fun rpOn(c: Conversation? = _state.value.conv) = c != null && deps.plugins.isActive("rpcache", settings.value, c)
    /** app.js rpFrozen：插件把消息标为 dim（已写入章节摘要 / 超预算未发送） */
    fun frozen(m: Message, c: Conversation? = _state.value.conv) = c != null && deps.plugins.messageState(m, settings.value, c).dim
    private fun markHistory(c: Conversation, kind: String) = ChatMounts.rp?.markHistoryCause(c, kind, now()) ?: c

    private fun searchNotReady(): Boolean {
        val s = settings.value
        if (s.searchOn && !com.aichat.app.ui.settings.SearchConfig.ready(s, deps.keys)) { _state.update { it.copy(askSearchSetup = true) }; return true }
        return false
    }
    fun consumeAskSearch() = _state.update { it.copy(askSearchSetup = false) }

    /** 重新生成（app.js regenerate）：最后一条直接开始；较早的回复先确认（RP 对话附加提示）；冻结的不能重新生成 */
    fun planRegenerate(assistantId: String): Plan {
        val c = _state.value.conv ?: return Plan.Done
        if (isStreaming()) return Plan.Done
        val i = c.messages.indexOfFirst { it.id == assistantId }
        val m = c.messages.getOrNull(i) ?: return Plan.Done
        if (m.role != Role.ASSISTANT) return Plan.Done
        if (i < c.messages.size - 1) {
            if (frozen(m, c)) return Plan.Toast("这条回复已写入章节摘要，不能重新生成")
            val rest = c.messages.size - i - 1
            val rp = rpOn(c)
            return Plan.Ask("从这里重新生成？", "会为这条回复生成一个新版本。之后的 $rest 条对话保留在旧版本里，可以用 ‹ › 切换回去。" +
                (if (rp) "\n\n本对话开启了 RP 缓存优化：从较早的回复重新生成会改变对话历史，下一轮缓存命中率会下降一次。" else ""), "重新生成") {
                regenerate(assistantId, markKind = if (rp) "regen" else null)
            }
        }
        regenerate(assistantId)
        return Plan.Done
    }

    fun regenerate(assistantId: String, markKind: String? = null) {
        val c0 = _state.value.conv ?: return
        if (isStreaming()) return
        if (currentTarget() == null) { toast("请先选择服务商和模型"); return }
        if (searchNotReady()) return
        val c = if (markKind != null) markHistory(c0, markKind) else c0
        val i = c.messages.indexOfFirst { it.id == assistantId }
        val m = c.messages.getOrNull(i) ?: return
        if (m.role != Role.ASSISTANT) return
        // 失败 / 空的回复不保留为版本，直接重试（app.js：(error||stopped) && !content && 最后一条）。
        val failed = (m.error != null || stopped(m) || m.truncated) && m.content.isEmpty() && i == c.messages.size - 1
        if (failed && Versions.count(m) == 1) {
            // 单版本失败：JS pop 掉旧消息再 runChat 新建；引擎（B）照此删掉旧消息、新建一条，Started 带来新 id。
            // UI 这里不改消息，流式期间旧消息不显示（base 只到它之前），收到 Started 后用新 id 显示正在生成的回复。
            scope.launch {
                if (markKind != null) save(c, touch = false)
                startStream(c.id, Streaming(c.id, c.messages.take(i), null, liveId = m.id, prefix = null, startedAt = now())) {
                    deps.engine.regenerate(c.id, m.id)
                }
            }
            return
        }
        // 多版本时失败 / 空回复：JS applySnap(m, {}) 原位清空后重试；否则新开一个版本
        val path = if (failed) c.messages.take(i) + Versions.clearFields(m) else Versions.addVersion(c.messages, i)
        scope.launch {
            val nc = RpHistory.replace(c, path)
            save(nc, touch = true)
            val target = path[i]
            startStream(c.id, Streaming(c.id, path.take(i), null, liveId = target.id, prefix = target.copy(content = "", reasoning = null), startedAt = now())) {
                deps.engine.regenerate(c.id, target.id)
            }
        }
    }

    private fun stopped(m: Message) = (m.extras["stopped"] as? JsonPrimitive)?.content == "true"
    private fun safetyBlocked(m: Message) = m.finishReason == "safety_blocked" ||
        (m.extras["safetyBlocked"] as? JsonPrimitive)?.booleanOrNull == true

    /** app.js canContinueMsg */
    fun canContinue(m: Message) = m.role == Role.ASSISTANT && m.content.isNotEmpty() && m.extras["imageGen"] == null &&
        !safetyBlocked(m) && (m.truncated || m.finishReason == "length" || m.error != null || stopped(m))

    fun continueGeneration(assistantId: String) {
        val c = _state.value.conv ?: return
        if (isStreaming()) return
        val i = c.messages.indexOfFirst { it.id == assistantId }
        val m = c.messages.getOrNull(i) ?: return
        if (!canContinue(m)) return
        if (currentTarget() == null) { toast("请先选择服务商和模型"); return }
        scope.launch {
            startStream(c.id, Streaming(c.id, c.messages.take(i), null, liveId = m.id, prefix = m.copy(error = null), startedAt = now())) {
                deps.engine.continueGeneration(c.id, m.id)
            }
        }
    }

    /** 编辑（只保存）：app.js editMsg 的「保存」——改内容并标 edited */
    fun editMessage(msgId: String, text: String): Boolean {
        val c = _state.value.conv ?: return false
        val m = c.messages.firstOrNull { it.id == msgId } ?: return false
        if (text == m.content) return true
        if (isStreaming()) { toast("请先停止当前生成"); return false }
        if (m.role == Role.USER && text.isBlank() && m.images.isEmpty() && m.files.isEmpty()) { toast("消息不能为空"); return false }
        val nm = m.copy(content = text, extras = JsonObject(m.extras + ("edited" to JsonPrimitive(true)) - "rpSent"))
        scope.launch { save(RpHistory.replace(c, c.messages.map { if (it.id == msgId) nm else it }, edited = true), touch = true); toast("已保存") }
        return true
    }

    /** 编辑并重新发送：在这条用户消息上开新版本（原内容和之后的对话留在旧版本里），然后生成回复 */
    fun editAndResend(userMsgId: String, text: String): Boolean {
        val c = _state.value.conv ?: return false
        if (isStreaming()) { toast("请先停止当前生成"); return false }
        val i = c.messages.indexOfFirst { it.id == userMsgId }
        val m = c.messages.getOrNull(i) ?: return false
        if (m.role != Role.USER) return false
        if (text.isBlank() && m.images.isEmpty() && m.files.isEmpty()) { toast("消息不能为空"); return false }
        if (currentTarget() == null) { toast("请先选择服务商和模型"); return false }
        if (searchNotReady()) return false
        // app.js confirmHistoryChange(m, …, false, 'branch')：编辑器里已提示过，不再弹窗，只记录历史变更原因
        val c1 = if (i < c.messages.size - 1 && rpOn(c)) markHistory(c, "branch") else c
        val init = buildMap {
            put("content", JsonPrimitive(text)); put("createdAt", JsonPrimitive(now()))
            if (m.images.isNotEmpty()) put("images", JsonArray(m.images.map { JsonPrimitive(it) }))
            if (m.files.isNotEmpty()) put("files", JsonArray(m.files))
        }
        val path = Versions.addVersion(c1.messages, i, JsonObject(init))
        val placeholder = Message(newId(), Role.ASSISTANT, "", now())
        scope.launch {
            val nc = RpHistory.replace(c1, path + placeholder)
            save(nc, touch = true)
            startStream(c.id, Streaming(c.id, path, null, liveId = placeholder.id, prefix = placeholder, startedAt = now())) {
                deps.engine.regenerate(c.id, placeholder.id)
            }
        }
        return true
    }

    /** 切换版本（app.js switchVersion）：生成中 / 冻结时提示；RP 对话改较早历史先确认（VER_RP_WARN） */
    fun planSwitch(msgId: String, k: Int): Plan {
        val c = _state.value.conv ?: return Plan.Done
        if (isStreaming()) return Plan.Toast("请先停止当前生成")
        val i = c.messages.indexOfFirst { it.id == msgId }
        val m = c.messages.getOrNull(i) ?: return Plan.Done
        val n = Versions.count(m)
        if (k < 0 || k >= n || k == Versions.index(m)) return Plan.Done
        if (frozen(m, c)) return Plan.Toast("这条消息已写入章节摘要（或超出预算未发送），不能切换版本")
        if (i < c.messages.size - 1 && rpOn(c)) return Plan.Ask("切换到第 ${k + 1} 个版本？", VER_RP_WARN, "继续") { selectVersion(msgId, k, "version") }
        selectVersion(msgId, k)
        return Plan.Done
    }

    fun selectVersion(msgId: String, k: Int, markKind: String? = null) {
        val c0 = _state.value.conv ?: return
        if (isStreaming()) return
        val i = c0.messages.indexOfFirst { it.id == msgId }
        if (i < 0) return
        val c = if (markKind != null) markHistory(c0, markKind) else c0
        val before = c.messages.size - i - 1
        val path = Versions.select(c.messages, i, k)
        if (path === c.messages) return
        scope.launch {
            save(RpHistory.replace(c, path), touch = false)
            val after = path.size - i - 1
            if (before > 0 || after > 0) toast("已切换到第 ${k + 1} 个版本" + if (after > 0) "，后面显示该版本的 $after 条对话" else "（该版本之后还没有对话）")
        }
    }

    /** app.js deleteVersion */
    fun planDeleteVersion(msgId: String, k: Int): Plan {
        val c = _state.value.conv ?: return Plan.Done
        if (isStreaming()) return Plan.Toast("请先停止当前生成")
        val i = c.messages.indexOfFirst { it.id == msgId }
        val m = c.messages.getOrNull(i) ?: return Plan.Done
        if (frozen(m, c)) return Plan.Toast("这条消息已写入章节摘要，不能修改版本")
        val tl = Versions.tailLength(c.messages, i, k)
        val later = rpOn(c) && i < c.messages.size - 1
        return Plan.Ask("删除第 ${k + 1} 个版本？", (if (tl > 0) "这个版本之后的 $tl 条对话也会一起删除。" else "删除后无法恢复。") + (if (later) "\n$VER_RP_WARN" else ""),
            "删除", danger = true) {
            val cur = _state.value.conv ?: return@Ask
            val j = cur.messages.indexOfFirst { it.id == msgId }; if (j < 0) return@Ask
            val c1 = if (later) markHistory(cur, "delete") else cur
            scope.launch { save(RpHistory.replace(c1, Versions.removeVersion(c1.messages, j, k)), touch = false); toast("已删除该版本") }
        }
    }

    /** app.js keepOnlyVersion */
    fun planKeepOnly(msgId: String): Plan {
        val c = _state.value.conv ?: return Plan.Done
        if (isStreaming()) return Plan.Toast("请先停止当前生成")
        val m = c.messages.firstOrNull { it.id == msgId } ?: return Plan.Done
        val n = Versions.count(m)
        return Plan.Ask("只保留当前版本？", "其他 ${n - 1} 个版本（以及它们之后的对话分支）会被删除，当前显示的内容不变。", "只保留这个", danger = true) {
            val cur = _state.value.conv ?: return@Ask
            val j = cur.messages.indexOfFirst { it.id == msgId }; if (j < 0) return@Ask
            scope.launch { save(cur.copy(messages = Versions.keepOnly(cur.messages, j)), touch = false); toast("已只保留当前版本") }
        }
    }

    /** app.js deleteMsg（不确认，直接删；保存时 touch） */
    fun deleteMessage(msgId: String) {
        val c = _state.value.conv ?: return
        if (isStreaming()) return
        scope.launch {
            val kept = c.messages.filterNot { it.id == msgId }
            save(RpHistory.replace(c, kept, edited = true), touch = true)
        }
    }

    /** 编辑器提示（app.js editMsg 的 hint / warn） */
    fun editHint(msgId: String): Pair<String, Boolean>? {
        val c = _state.value.conv ?: return null
        val idx = c.messages.indexOfFirst { it.id == msgId }
        val m = c.messages.getOrNull(idx) ?: return null
        val user = m.role == Role.USER
        val after = c.messages.size - idx - 1
        val rp = rpOn(c)
        var hint = if (user) (if (after > 0) "「保存并重新发送」会从这里开出一个新分支重新生成，原来的内容和之后的 $after 条消息保留在旧版本里（可用 ‹ › 切换回去）；「保存」只修改这条消息。"
            else "「保存并重新发送」会用新内容重新生成回复。")
        else "修改这条 AI 回复的内容，后续对话会以修改后的内容作为上下文。"
        if (m.images.isNotEmpty() || m.files.isNotEmpty()) hint += "图片和文件附件会保留。"
        val warn = rp && (after > 0 || !user)
        if (warn) hint += "\n本对话开启了 RP 缓存优化：修改历史消息会改变历史前缀，下一轮缓存命中率会下降一次。"
        return hint to warn
    }

    fun stop() {
        val id = _state.value.convId ?: return
        deps.engine.stop(id)
        jobs[id]?.cancel()
    }

    private suspend fun save(c: Conversation, touch: Boolean) {
        deps.chats.save(c, touch)
        val fresh = deps.chats.load(c.id) ?: c
        _state.update { if (it.convId == c.id) it.copy(conv = fresh) else it }
    }

    /**
     * 流式吞吐：Delta / Reasoning 先攒在缓冲里，最多每 [FLUSH_MS] 合并成一次状态更新（同 app.js 每帧最多一次 DOM 写入），
     * 其余事件到来前先冲掉缓冲，保证顺序。一次 2000 token 的回复从 ~2000 次重组降到 ~几十次。
     */
    private class DeltaBuffer { val text = StringBuilder(); val reasoning = StringBuilder(); var last = 0L; var timer: Job? = null }

    @Synchronized private fun startStream(convId: String, s: Streaming, open: () -> Flow<StreamEvent>) {
        if (convId in roleBusy.value || _streams.value.containsKey(convId)) {
            toast("请先等待当前生成结束")
            return
        }
        _streams.update { it + (convId to s) }
        if (_state.value.convId == convId) {
            _state.update { it.copy(stream = s.view(), completedReveal = null) }
        }
        val buf = DeltaBuffer()
        fun flush() = synchronized(buf) {
            buf.timer?.cancel(); buf.timer = null
            if (buf.text.isEmpty() && buf.reasoning.isEmpty()) return@synchronized
            val t = buf.text.toString(); val r = buf.reasoning.toString()
            buf.text.setLength(0); buf.reasoning.setLength(0); buf.last = clock()
            _streams.update { cur ->
                val cs = cur[convId] ?: return@update cur
                cur + (convId to cs.copy(text = cs.text + t, reasoning = cs.reasoning + r))
            }
        }
        val job = scope.launch {
            try {
                open().collect { ev ->
                    when (ev) {
                        is StreamEvent.Delta, is StreamEvent.Reasoning -> {
                            val due = synchronized(buf) {
                                if (ev is StreamEvent.Delta) buf.text.append(ev.text) else buf.reasoning.append((ev as StreamEvent.Reasoning).text)
                                val due = clock() - buf.last >= FLUSH_MS
                                if (!due && buf.timer == null) buf.timer = scope.launch { kotlinx.coroutines.delay(FLUSH_MS); flush() }
                                due
                            }
                            if (due) flush()
                        }
                        else -> { flush(); onEvent(convId, ev) }
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Throwable) {
                flush()
                onEvent(convId, StreamEvent.Error(0, e.message ?: e.toString(), ""))
            } finally {
                withContext(NonCancellable) { flush(); finish(convId) }
            }
        }
        jobs[convId] = job
    }

    /** 节流用的单调时钟（与 [now] 的业务时间分开，测试里 now 可以是假的） */
    private fun clock() = System.nanoTime() / 1_000_000

    private fun onEvent(convId: String, ev: StreamEvent) {
        // 契约 #4：给用户的轻提示（如 402 降级重试），不影响正文
        if (ev is StreamEvent.Notice) { _state.update { it.copy(toast = ev.text) }; return }
        _streams.update { cur ->
            val s = cur[convId] ?: return@update cur
            val ns = when (ev) {
                is StreamEvent.Delta -> s.copy(text = s.text + ev.text)
                is StreamEvent.Reasoning -> s.copy(reasoning = s.reasoning + ev.text)
                is StreamEvent.UsageUpdate -> s.copy(usage = ev.usage)
                is StreamEvent.Error -> s.copy(error = ev.message.ifEmpty { "HTTP ${ev.httpStatus}" })
                // 契约 #c：第一个事件给出真实 id（用户消息已落盘、助手消息为空占位），替换乐观显示用的临时 id
                is StreamEvent.Started -> s.copy(pendingUser = s.pendingUser?.copy(id = ev.userMsgId ?: s.pendingUser.id), liveId = ev.assistantMsgId,
                    // 引擎换了助手消息（单版本失败重试时删旧建新）：旧消息的字段（版本 / 续写前缀）不再适用
                    prefix = if (s.prefix != null && s.prefix.id != ev.assistantMsgId && s.liveId != ChatUiState.STREAMING_ID) null else s.prefix)
                else -> s
            }
            cur + (convId to ns)
        }
        // Started 同时修主 state 的稳定视图（乐观用户 id / live id）——结构性变化，允许一次重组
        if (ev is StreamEvent.Started && _state.value.convId == convId) {
            val s = _streams.value[convId]
            _state.update { st -> if (st.convId != convId || s == null) st else st.copy(stream = s.view()) }
        }
    }

    private suspend fun finish(convId: String) {
        jobs.remove(convId)
        val s = _streams.value[convId]
        _streams.update { it - convId }
        var reloaded = deps.chats.load(convId)
        // 带文件发送：把用户消息改回原文 + files（引擎存的是拼接后的文字）
        val fp = s?.filePatch
        if (fp != null && reloaded != null) {
            val uid = s.pendingUser?.id?.takeIf { it != PENDING_USER_ID }
            val idx = reloaded.messages.indexOfLast { it.role == Role.USER && (it.id == uid || (uid == null && it.content == fp.sentText)) }
            if (idx >= 0) {
                val msgs = reloaded.messages.toMutableList()
                msgs[idx] = msgs[idx].copy(content = fp.rawText, files = fp.files)
                deps.chats.save(reloaded.copy(messages = msgs, title = fixTitle(reloaded.title, fp)), touch = false)
                reloaded = deps.chats.load(convId)
            }
        }
        val completedReveal = s?.let { stream ->
            reloaded?.messages?.lastOrNull { it.id == stream.liveId }
                ?.takeIf { it.error == null && !it.truncated && it.content.isNotEmpty() }
                ?.let { CompletedReveal(it.id, stream.startedAt, stream.prefix?.content?.length ?: 0, it.content) }
        }
        // 出错时引擎已把 error 写进助手消息（契约），这里不再重复提示
        _state.update { st ->
            if (st.convId == convId) st.copy(stream = null, conv = reloaded ?: st.conv, completedReveal = completedReveal) else st
        }
    }

    fun dismissReveal(messageId: String, startedAt: Long) {
        _state.update { state ->
            val reveal = state.completedReveal
            if (reveal?.messageId == messageId && reveal.startedAt == startedAt) state.copy(completedReveal = null)
            else state
        }
    }

    private fun fixTitle(title: String, fp: FilePatch): String {
        val sentTitle = fp.sentText.lineSequence().first().take(24)
        if (title != sentTitle) return title
        val name = (fp.files.firstOrNull()?.get("name") as? JsonPrimitive)?.content
        return (fp.rawText.ifBlank { name?.let { "📄 $it" } ?: title }).replace(Regex("\\s+"), " ").take(24)
    }

    private var idSeq = 0
    private fun newId() = now().toString(36) + (++idSeq).toString(36) + (Math.random() * 1e6).toLong().toString(36)

    companion object {
        const val PENDING_USER_ID = "__pending_user__"
        /** 流式合并刷新间隔（ms） */
        const val FLUSH_MS = 50L
        /** app.js 1678 */
        const val VER_RP_WARN = "本对话开启了 RP 缓存优化：切换较早回复的版本会改变对话历史，下一轮缓存命中率会下降一次。"
        /** app.js 4030 */
        const val RP_WARN = "本对话开启了 RP 缓存优化：系统提示词属于 L1 固定前缀，切换提示词会改变固定前缀，下一轮缓存命中率会下降一次（之后恢复）。"
    }
}
