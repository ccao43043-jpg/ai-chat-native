package com.aichat.app.ui.chat
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.size
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aichat.app.plugins.rp.AutoChar
import com.aichat.app.plugins.rp.AutoCharService
import com.aichat.app.domain.model.Conversation
import com.aichat.app.net.ProviderRules
import com.aichat.app.ui.common.ConfirmDialog
import com.aichat.app.ui.common.EditorAction
import com.aichat.app.ui.common.FullScreenEditor
import com.aichat.app.ui.common.ImageViewer
import com.aichat.app.ui.library.PromptSheet
import com.aichat.app.ui.library.TemplateSheet
import com.aichat.app.ui.common.LocalUiDeps
import com.aichat.app.ui.common.Adaptive
import com.aichat.app.ui.common.pressScale
import com.aichat.app.ui.common.rememberIsWideScreen
import com.aichat.app.domain.Badge
import androidx.compose.ui.semantics.Role
import com.aichat.app.ui.common.rememberAnimationsOn
import com.aichat.app.ui.conversation.ConversationDrawer
import com.aichat.app.data.files.FileText
import com.aichat.app.engine.ChunkRetrieval
import com.aichat.app.engine.FileContext
import com.aichat.app.ui.settings.SettingsDestination
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.ui.text.font.FontWeight
import com.aichat.app.ui.theme.Motion
import com.aichat.app.ui.theme.Palette
import com.aichat.app.plugins.js.Js
import com.aichat.app.plugins.js.JObj
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull

/**
 * 聊天页：顶栏（抽屉 / 标题 + 模型切换 / 更多）、消息列表（reverseLayout，流式时贴底）、输入区。
 * 返回键：看图 > 弹层/对话框（各自处理）> 抽屉 > 交给上层。
 */

@OptIn(ExperimentalMaterial3Api::class)@Composable
fun ChatScreen(
    controller: ChatController,
    onOpenSettings: (SettingsDestination) -> Unit,
    /** 顶栏「更多」菜单的挂载点：B/C 可以在这里追加项（用量、RP 面板等） */
    extraMenu: List<Pair<String, () -> Unit>> = emptyList(),
    /** 「据此生图」：把对话提炼出的提示词带去生图页 */
    onOpenImage: (String) -> Unit = {},
    /** 抽屉里的「生图」入口：不带提示词，直接进生图页 */
    onOpenImageTab: () -> Unit = {},
) {
    val deps = LocalUiDeps.current
    val st by controller.state.collectAsStateWithLifecycle()
    val index by controller.index.collectAsStateWithLifecycle()
    // 思考等级单独订阅：它不会被 conv 快照回写覆盖，弹层高亮以它为准
    val thinking by controller.thinking.collectAsStateWithLifecycle()
    // Flex 档同理单独订阅（按服务商）：弹层开关以「覆盖层 → settings → 当前模型串」为准
    val flex by controller.flex.collectAsStateWithLifecycle()
    val settings by controller.settings.collectAsStateWithLifecycle()
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val snack = remember { SnackbarHostState() }
    var input by rememberSaveable { mutableStateOf("") }
    var picker by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var viewing by remember { mutableStateOf<String?>(null) }
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    var plan by remember { mutableStateOf<Plan?>(null) }
    var versionMenu by rememberSaveable { mutableStateOf<String?>(null) }
    var panel by rememberSaveable { mutableStateOf<String?>(null) }
    var sheet by rememberSaveable { mutableStateOf(0) }          // 1 = 提示词库，2 = 模板
    // RP 的六个独立面板 + 「本对话插件」收敛成一个合并面板（RpHubDialog）：
    // null = 关闭；非 null = 打开并停在该 Tab。打开前照旧 controller.ensureConversation()，
    // Hub 与旧面板一样只在 conv != null 时组合（spec B）。
    var rpHub by remember { mutableStateOf<RpHubTab?>(null) }
    var pluginErrPanel by remember { mutableStateOf(false) }
    // 「上下文体检」的菜单入口已撤下（spec A，功能代码保留）；状态与挂载点留着，方便以后从别处再挂。
    var ctxInspect by remember { mutableStateOf(false) }
    // 用 AI 生成角色设定：AutoChar 那套纯函数一直没接线，新 RP 会话里用户从没被问过
    var autoOffer by remember(st.convId) { mutableStateOf(false) }
    var autoBusy by remember(st.convId) { mutableStateOf(false) }
    var autoProgress by remember(st.convId) { mutableStateOf<AutoCharService.Progress?>(null) }
    var autoOutcome by remember(st.convId) { mutableStateOf<AutoCharService.Outcome?>(null) }
    val autoChar = remember(deps) { deps.autoCharAsk?.let { AutoCharService(it) } }
    val roleChar = remember(deps) { (deps.roleBookAsk ?: deps.autoCharAsk)?.let { AutoCharService(it) } }
    val pluginErrs by deps.plugins.errors.collectAsStateWithLifecycle()
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var exportId by remember { mutableStateOf<String?>(null) }
    val exporter = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val id = exportId; exportId = null
        if (uri == null || id == null) return@rememberLauncherForActivityResult
        scope.launch {
            val r = runCatching {
                val json = controller.exportJson(id)
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    ctx.contentResolver.openOutputStream(uri)!!.use { it.write(json.toByteArray()) }
                }
            }
            controller.toast(if (r.isSuccess) "已导出对话" else "导出失败：${r.exceptionOrNull()?.message}")
        }
    }
    val exportConv: (String) -> Unit = { id ->
        exportId = id
        exporter.launch(controller.titleOf(id).replace(Regex("[\\\\/:*?\"<>|\\s]+"), "_").take(40) + ".json")
    }
    val listState = rememberLazyListState()

    LaunchedEffect(st.toast) { st.toast?.let { snack.showSnackbar(it); controller.consumeToast() } }
    BackHandler(enabled = drawer.isOpen) { scope.launch { drawer.close() } }

    val target = controller.currentTarget(settings)
    val messages = st.messages
    val conv = st.conv
    // 忙/闲只翻转「流开始 / 结束」两个沿——根部收集它，流式增量 tick 不再触发整屏重组（评审 §5.1）
    val busy by remember(st.convId) { controller.busyOf(st.convId) }.collectAsStateWithLifecycle(initialValue = false)

    // 新消息 / 切对话时回到底部。
    //
    // 旧版无条件 `scrollToItem(0)`，翻历史时会被弹走；上一版改成「只在底部时才滚」，
    // 结果最该贴底的场景反而失效：自己发出一条消息后，列表往往还停在首屏最上面
    // （`reverseLayout = true`，item 0 是最新消息，首屏 = 顶部），守卫判定「不在底部」→ 不跟随。
    // 现在分四种情况：
    //   1. 切对话：无条件贴底，并恢复跟随；
    //   2. 自己发出消息（条数变多且最新一条是 user）：无条件贴底，并恢复跟随；
    //   3. 其他增长（插件开场白、删除、编辑重发）：只在跟随状态下贴底；
    //   4. 用户手动往上翻（拖动中且不在底部附近）→ 停止跟随，直到他翻回底部或再发一条。
    var follow by remember(st.convId) { mutableStateOf(true) }
    var lastConvId by remember { mutableStateOf(st.convId) }
    var lastCount by remember { mutableStateOf(messages.size) }

    LaunchedEffect(listState) {
        snapshotFlow { listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset }
            .collect { (index, offset) ->
                // 只认用户拖动：程序化 animateScrollToItem 期间 isScrollInProgress 也为真，
                // 但那时 index/offset 一路趋近 0，不会误判成「翻走了」。
                if (!listState.isScrollInProgress) return@collect
                follow = index == 0 && offset < 80
            }
    }

    LaunchedEffect(st.convId, messages.size) {
        if (messages.isEmpty()) return@LaunchedEffect
        val switched = lastConvId != st.convId
        val grew = messages.size > lastCount
        val mine = grew && messages.lastOrNull()?.role == com.aichat.app.domain.model.Role.USER
        lastConvId = st.convId
        lastCount = messages.size
        if (switched) {
            follow = true
            listState.scrollToItem(0)
            return@LaunchedEffect
        }
        if (mine) follow = true
        if (follow) listState.animateScrollToItem(0)
    }

    // 抽屉底部各行的计数（旧版 v0.29 也展示这些）
    val personas by deps.library.personas.collectAsState()
    val prompts by deps.library.prompts.collectAsState()
    val templates by deps.library.templates.collectAsState()
    val worlds by deps.library.worlds.collectAsState()
    // 重启后先把上一次的检查点恢复成 Outcome，RP 面板才能显示已写入/失败批次并只重跑失败批。
    LaunchedEffect(st.convId, conv == null) {
        autoOutcome = conv?.let { restoreAutoOutcome(it, roleChar ?: autoChar) }
    }

    /**
     * AutoChar 的唯一执行入口：自动询问、手动生成、覆盖生成和失败批重跑都走这里。
     * 每批结束先落 rpState 检查点，最终再写状态与开场白；异常只在当前调用内失败，不会卡死 busy。
     */
    fun startAutoChar(
        svc: AutoCharService?,
        c: Conversation,
        automatic: Boolean,
        overwrite: Boolean = false,
        only: List<String>? = null,
    ) {
        if (svc == null) {
            controller.toast("角色生成未就绪：请先配置可用的服务商")
            return
        }
        if (autoBusy) return
        autoBusy = true
        autoOffer = false
        autoProgress = null
        if (!automatic && only == null) autoOutcome = null
        if (!automatic) controller.toast("正在分批生成角色书…")
        scope.launch {
            try {
                controller.saveAutoChar(
                    c.id,
                    meta = autoMetaJson(c, svc, status = "running", asked = true),
                )
                val result = svc.generate(
                    c, templates, settings, svc.skillOf(templates),
                    overwrite = overwrite,
                    only = only,
                    onProgress = { progress, checkpoint ->
                        autoProgress = progress
                        controller.saveAutoChar(
                            c.id,
                            rpState = Js.toJson(checkpoint) as? JsonObject,
                            meta = autoMetaJson(
                                c, svc, status = "running", asked = true, progress = progress,
                            ),
                        )
                    },
                )
                autoOutcome = result
                controller.saveAutoChar(
                    c.id,
                    rpState = result.state?.let { Js.toJson(it) as? JsonObject },
                    meta = autoMetaJson(
                        c, svc, status = result.status, asked = true, outcome = result,
                        completed = result.status == "done",
                    ),
                    opening = result.opening,
                )
                val tail = if (result.failedBatches.isNotEmpty()) {
                    "；${result.failedBatches.size} 个批次失败，可在 RP 面板只重跑失败批次"
                } else ""
                controller.toast(result.message + tail)
                controller.select(c.id)
            } catch (t: kotlinx.coroutines.CancellationException) {
                throw t
            } catch (t: Throwable) {
                autoOutcome = null
                controller.saveAutoChar(
                    c.id,
                    meta = autoMetaJson(
                        c, svc, status = "failed", asked = true,
                        opening = "",
                    ),
                )
                controller.toast("角色生成失败：${t.message ?: "未知错误"}")
            } finally {
                autoBusy = false
                autoProgress = null
            }
        }
    }
    val drawerSummary = remember(settings, personas, prompts, templates, worlds) {
        com.aichat.app.ui.conversation.DrawerSummary(
            enabledPlugins = deps.plugins.plugins.count { com.aichat.app.ui.settings.PluginToggles.enabled(settings, it) },
            personaCount = personas.size,
            promptCount = prompts.size,
            templateCount = templates.size,
            worldCount = worlds.size,
            hasBalanceKey = settings.providers.any { it.hasKey },
        )
    }

    ModalNavigationDrawer(drawerState = drawer, drawerContent = {
        ConversationDrawer(index, st.convId,
            onSelect = { controller.select(it); scope.launch { drawer.close() } },
            onNew = { controller.newConversation(); scope.launch { drawer.close() } },
            onRename = controller::rename,
            onDelete = controller::delete,
            onOpenSettings = { onOpenSettings(SettingsDestination.Main) },
            onExport = exportConv,
            onOpenPersonas = { onOpenSettings(SettingsDestination.Personas) },
            summary = drawerSummary,
            onOpenPlugins = { onOpenSettings(SettingsDestination.Plugins) },
            onOpenWorlds = { onOpenSettings(SettingsDestination.Worlds) },
            onOpenTemplates = { onOpenSettings(SettingsDestination.Templates) },
            onOpenUsage = { onOpenSettings(SettingsDestination.Usage) },
            onOpenBalance = { onOpenSettings(SettingsDestination.Balance) },
            onOpenImage = { scope.launch { drawer.close() }; onOpenImageTab() })
    }) {
        Scaffold(
            containerColor = Palette.Bg,
            contentWindowInsets = WindowInsets(0),
            // 底部没有 Tab 栏了，Snackbar 默认会压住输入条，抬到它上面
            snackbarHost = { SnackbarHost(snack, modifier = Modifier.padding(bottom = 112.dp)) },
            topBar = {
                // headerBadges 会走插件 hook（RP 插件里是 O(n) 扫描消息），
                // 而 topBar 这个 lambda 在流式期间每帧都可能重组。
                // 不 remember 的话，打字/流式时顶栏会反复触发全量扫描。
                val hbadges = remember(conv, settings) {
                    if (conv != null) deps.plugins.headerBadges(settings, conv) else emptyList<Badge>()
                }
                val modelLabel = when {
                    settings.providers.isEmpty() -> "未配置"
                    else -> target?.let { "实际使用：" + it.second } ?: "选择模型"
                }
                val modelMotion = if (rememberAnimationsOn()) Motion.quick else 0
                // 状态区（用量 / 插件徽标）收进溢出菜单，顶栏只留标题 + 模型，整体高度更紧凑。
                // 无对话、无徽标、无自定义用量挂载时不渲染该段，菜单里不留空区。
                val headerContent: (@Composable () -> Unit)? =
                    if (conv == null && hbadges.isEmpty() && ChatMounts.usage == null) null else {
                        {
                            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                                ChatMounts.usage?.invoke(conv, settings) ?: DefaultUsageChip(conv, settings)
                                if (hbadges.isNotEmpty()) Row(
                                    Modifier.fillMaxWidth().padding(top = 4.dp).horizontalScroll(rememberScrollState())
                                        .testTag("header-badges"),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    hbadges.forEach { b ->
                                        BadgeChip(b, prefix = when (b.plugin) { "affect" -> "💓 "; else -> "" },
                                            onClick = {
                                                // 先从菜单收起，再打开面板 / 弹详情，避免浮层叠加。
                                                menu = false
                                                if (b.action != null) panel = b.action else b.detail?.let(controller::toast)
                                            })
                                    }
                                }
                            }
                        }
                    }
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val drawerPress = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
                    Box(
                        Modifier.size(48.dp).clip(androidx.compose.foundation.shape.CircleShape)
                            .background(Palette.Surface2)
                            .pressScale(drawerPress)
                            .clickable(interactionSource = drawerPress, indication = null, role = Role.Button,
                                onClickLabel = "打开对话列表") { scope.launch { drawer.open() } }
                            .testTag("open-drawer"),
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Filled.Menu, "对话列表") }
                    // 标题与模型竖向叠在中间区，夹在左侧抽屉与右侧错误/更多按钮之间。
                    Column(
                        Modifier.weight(1f).padding(horizontal = 10.dp),
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text(
                            conv?.title ?: "新对话",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.titleMedium,
                            fontSize = 21.sp,
                            lineHeight = 28.sp,
                            fontWeight = FontWeight.Medium,
                        )
                        val modelPress = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                .clip(androidx.compose.foundation.shape.RoundedCornerShape(999.dp))
                                .pressScale(modelPress)
                                .clickable(
                                    interactionSource = modelPress,
                                    indication = null,
                                    role = Role.Button,
                                    onClickLabel = "切换模型",
                                ) {
                                    if (settings.providers.isEmpty()) onOpenSettings(SettingsDestination.Providers) else picker = true
                                }
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                                .testTag("model-switch"),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            AnimatedContent(
                                targetState = modelLabel,
                                transitionSpec = { fadeIn(tween(modelMotion)) togetherWith fadeOut(tween(modelMotion)) },
                                label = "model-in-use",
                                modifier = Modifier.weight(1f).testTag("model-in-use"),
                            ) { label ->
                                Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 14.sp, lineHeight = 20.sp, color = Palette.Fg2)
                            }
                            Icon(Icons.Filled.ArrowDropDown, null, Modifier.size(16.dp), tint = Palette.Fg3)
                        }
                    }
                    // 红点独立成一个行内目标：44dp 命中盒不能再叠在「更多」按钮上，
                    // 否则会把按钮的点击整块截走——有插件错误时溢出菜单反而打不开。
                    // 放在「更多」左侧：出错时按钮左移一个目标，只在错误出现/清空时跳动一次。
                    PluginErrorDot(count = pluginErrs.size, onClick = { pluginErrPanel = true })
                    Box {
                        val morePress = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
                        Box(
                            Modifier.size(48.dp).clip(androidx.compose.foundation.shape.CircleShape)
                                .background(Palette.Surface2)
                                .pressScale(morePress)
                                .clickable(interactionSource = morePress, indication = null, role = Role.Button,
                                    onClickLabel = "更多操作") { menu = true },
                            contentAlignment = Alignment.Center,
                        ) { Icon(Icons.Filled.MoreVert, "更多") }
                        ChatOverflowMenu(
                            expanded = menu,
                            onDismiss = { menu = false },
                            conv = conv,
                            // 有插件错误时，菜单第一项就是入口（不依赖顶栏那个小气泡被发现）；
                            // 「插件错误（N）」的文案格式被 PluginErrorsUiTest 锁定，不能改。
                            extraMenu = if (pluginErrs.isEmpty()) extraMenu else
                                listOf("插件错误（${pluginErrs.size}）" to { menu = false; pluginErrPanel = true }) + extraMenu,
                            onExport = { menu = false; conv?.let { exportConv(it.id) } },
                            // RP 类入口收敛：合并面板，先懒建对话（体检/生图入口已撤，功能代码保留）
                            onRpHub = { menu = false; controller.ensureConversation(); rpHub = RpHubTab.STATUS },
                            onBackup = { menu = false; onOpenSettings(SettingsDestination.DataBackup) },
                            headerContent = headerContent,
                        )
                    }
                }
            },
        ) { pad ->
            Column(Modifier.padding(pad).fillMaxSize()) {
                if (deps.isFake) Text("演示模式：数据层 / 网络层尚未接入，回复由 fake 引擎生成，不会保存",
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp))
                // fillMaxWidth 不能省：Column 默认 Start 对齐，Box 只按内容宽度测量，
                // 空对话时里面的「有什么可以帮你？」会被挤到左边贴边，而不是居中。
                // 大屏限宽：平板/折叠屏展开态下，消息列表和输入条会被拉到全宽，
                // 一行六十多个汉字读起来很费劲，输入条也宽到拇指够不着发送键。
                // 这里把两者收口到 720dp 并居中；手机（<600dp）走 else 分支，
                // Modifier 与改动前完全一致，布局逐像素不变。
                val wide = rememberIsWideScreen()
                Box(
                    Modifier.weight(1f).fillMaxWidth(),
                    contentAlignment = if (wide) Alignment.TopCenter else Alignment.TopStart,
                ) {
                    if (messages.isEmpty() && st.stream == null) {
                        EmptyHero(
                        hasProvider = settings.providers.isNotEmpty(),
                        onSetup = { onOpenSettings(SettingsDestination.Providers) },
                        onPick = { input = it },
                    )
                    } else {
                        // 性能：流式增量只改 live 气泡（该项内部订阅 controller.streamOf）；st.messages 稳定层
                        // 在整个流期间实例不变，已有条目不重组。插件的 messageState / badges（RP 插件里是
                        // O(n) 扫描）按消息 + 对话缓存，并且异常不外泄。
                        val rev = remember(st.messages) { st.messages.asReversed() }
                        val liveKey = st.stream?.liveId
                        val lastId = liveKey ?: st.messages.lastOrNull()?.id
                        // 世界判定只跟会话的世界配置和服务层有关，与消息无关：整段算一次并缓存，
                        // 消息增长 / 流式 flush 带来的重组不会每条消息都重新解析 rpState。
                        val hasWorldRef = remember(conv?.rpState, conv?.extras, autoChar) {
                            worldConfigured(conv, autoChar)
                        }
                        // RP 分层按「对话」判定一次，不能因为消息/会话上挂了人格名就打开：
                        // 普通助手人格（如 p-translator）也有 personaId 与名字，那只是说话人身份。
                        // 只有显式 RP 证据才进入分层：
                        //   1. 会话挂着世界（hasWorldRef）；
                        //   2. personaId 命中的角色卡在 extras 里带 RP 卡元数据；
                        //   3. 已有自动角色状态；
                        //   4. 会话挂的是显式 RP 模板（判定复用 RP 生成的 AutoChar.isRpTemplate，
                        //      普通提示词模板不算；自动角色生成关着时同样成立）；
                        //   5. personaId 缺失时，保守回退到会话人格名（兼容 v1.9.6 老角色会话）。
                        val conversationRpMode = remember(
                            conv?.id, conv?.rpState, conv?.extras, conv?.personaName, conv?.templateId,
                            templates, personas, autoChar, hasWorldRef,
                        ) {
                            if (conv == null) hasWorldRef else {
                                val personaId = (conv.extras["personaId"] as? JsonPrimitive)
                                    ?.contentOrNull?.takeIf { it.isNotBlank() }
                                val personaHasRpCard = personaId != null &&
                                    hasRpCardMetadata(personas.firstOrNull { it.id == personaId }?.extras)
                                val autoState = autoChar?.let { runCatching { it.stateOf(conv) }.getOrNull() }
                                val rpTemplate = conv.templateId?.takeIf { it.isNotBlank() }?.let { id ->
                                    runCatching { AutoChar.isRpTemplate(mapOf("templateId" to id), templates.filter { it.id == id }.map { mapOf("id" to it.id, "skill" to it.skill, "tags" to it.tags) }) }.getOrDefault(false)
                                } ?: false
                                hasWorldRef || personaHasRpCard || present(autoState) || rpTemplate ||
                                    (personaId == null && !conv.personaName.isNullOrBlank())
                            }
                        }
                        val row: @Composable (com.aichat.app.domain.model.Message, Boolean) -> Unit = { m, live ->
                            val active = st.stream?.takeIf { live && it.liveId == m.id }
                            val saved = st.completedReveal?.takeIf { it.messageId == m.id && it.text == m.content }
                            val isUser = m.role == com.aichat.app.domain.model.Role.USER
                            val ms = remember(m, conv, settings, live) { if (conv != null && !live) runCatching { deps.plugins.messageState(m, settings, conv) }.getOrNull() else null }
                            val badges = remember(m, conv, settings, live) { if (conv != null && !live) runCatching { deps.plugins.messageBadges(m, settings, conv) }.getOrDefault(emptyList()) else emptyList() }
                            val isLast = lastId == m.id
                            val headName = remember(m.extras, conv?.personaName, conv?.personaEmoji) { if (isUser) null else {
                                val pn = (m.extras["personaName"] as? kotlinx.serialization.json.JsonPrimitive)?.content ?: conv?.personaName
                                val pe = (m.extras["personaEmoji"] as? kotlinx.serialization.json.JsonPrimitive)?.content ?: conv?.personaEmoji
                                val model = m.model ?: (m.extras["model"] as? kotlinx.serialization.json.JsonPrimitive)?.content
                                listOfNotNull(pn?.let { listOfNotNull(pe, it).joinToString(" ") }, model).joinToString(" · ").ifEmpty { null }
                            } }
                            // 说话人身份：消息人格快照优先，其次会话 persona。
                            // 注意这只是「谁在说」，不参与 RP 判定——RP 已在上层按对话算好（conversationRpMode）。
                            val msgPersona = (m.extras["personaName"] as? kotlinx.serialization.json.JsonPrimitive)
                                ?.contentOrNull?.takeIf { it.isNotBlank() }
                            val convPersona = conv?.personaName?.takeIf { it.isNotBlank() }
                            val canCont = !isUser && !live && controller.canContinue(m)
                            val actions = remember(m, live, isUser, canCont) { if (live) MessageActions() else MessageActions(
                                onEdit = if (isUser || m.content.isNotEmpty()) ({ editing = m.id }) else null,
                                onRegenerate = if (isUser) null else ({ plan = controller.planRegenerate(m.id) }),
                                onContinue = if (canCont) ({ controller.continueGeneration(m.id) }) else null,
                                onVersion = { k -> plan = controller.planSwitch(m.id, k) },
                                onVersionMenu = { if (controller.isStreaming()) controller.toast("请先停止当前生成") else versionMenu = m.id },
                                onDelete = { controller.deleteMessage(m.id) },
                                onShareCard = if (isUser) null else ({
                                                                        ShareCards.shareCard(ctx, conv?.templateName ?: conv?.title.orEmpty(),
                                        conv?.personaName ?: "角色", conv?.personaEmoji ?: "✦", m.content)
                                }),
                                onShareScene = if (isUser) null else ({
                                                                        val all = conv?.messages.orEmpty()
                                    val i = all.indexOfFirst { it.id == m.id }.let { if (it < 0) all.lastIndex else it }
                                    val window = all.subList((i - 5).coerceAtLeast(0), (i + 1).coerceAtMost(all.size))
                                    ShareCards.shareScene(ctx, conv?.templateName ?: conv?.title.orEmpty(),
                                        conv?.personaName ?: "角色", conv?.personaEmoji ?: "✦", window)
                                }),
                                onBadge = { b -> if (b.action != null) panel = b.action else b.detail?.let(controller::toast) },
                            ) }
                            MessageItem(m, streaming = live && !isUser, badges = badges,
                                onToast = controller::toast, onImage = { viewing = it },
                                view = MessageView(busy = busy, dim = ms?.dim == true, label = ms?.label, isLast = isLast, headName = headName,
                                    // 对话分层的默认说话人：消息自带的人格快照优先，否则会话里唯一的角色
                                    speaker = msgPersona ?: convPersona,
                                    // RP 分层只看会话级证据（世界 / 角色卡 RP 元数据 / 自动角色状态 /
                                    // personaId 缺失时的老会话人格名），普通助手人格名不再触发。
                                    rpMode = conversationRpMode),
                                actions = actions,
                                revealStartedAt = active?.startedAt ?: saved?.startedAt,
                                revealedPrefixLength = active?.prefixLength ?: saved?.prefixLength ?: 0,
                                onRevealFinished = saved?.let { reveal ->
                                    { controller.dismissReveal(m.id, reveal.startedAt) }
                                },
                            )
                        }
                        LazyColumn(state = listState, reverseLayout = true,
                            // widthIn 必须在 fillMaxSize 外层：反过来的话 fillMaxSize 先把
                            // 约束锁成「屏宽」，内层 widthIn 的 720 会被 Constraints.constrain
                            // 抬回屏宽，宽屏收口就成了空操作。
                            modifier = Modifier
                                .let { if (wide) it.widthIn(max = Adaptive.contentMax) else it }
                                .fillMaxSize()
                                .testTag("messages"),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.Bottom)) {
                            val offset = if (liveKey == null) 0 else 1
                            items(rev.size + offset,
                                key = { i -> if (i < offset) checkNotNull(liveKey) else rev[i - offset].id },
                                contentType = { i ->
                                    if (i < offset) com.aichat.app.domain.model.Role.ASSISTANT else rev[i - offset].role
                                },
                            ) { i ->
                                val m = if (i < offset) {
                                    // This item alone consumes hot deltas and keeps its key when saved.
                                    val live by remember(controller, st.convId) {
                                        controller.streamOf(st.convId)
                                    }.collectAsStateWithLifecycle(initialValue = null)
                                    val latest = remember { mutableStateOf<com.aichat.app.domain.model.Message?>(null) }
                                    live?.toLiveMessage()?.takeIf { it.id == liveKey }?.let { latest.value = it }
                                    latest.value
                                } else rev[i - offset]
                                if (m != null) row(m, i < offset || m.id == ChatController.PENDING_USER_ID)
                            }
                            if (!conv?.personaName.isNullOrBlank()) item(key = "rp-conversation-header") {
                                RpConversationHeader(conv!!) { rpHub = RpHubTab.STATUS }
                            }
                        }
                        // 「回到底部」浮标。列表是 reverseLayout，index 0 = 最新一条，
                        // 所以 follow=false 意味着用户往上翻历史了。
                        //
                        // 原来没有任何回到底部的入口：往上翻几十条之后，想回到最新
                        // 消息只能一路手动滑回去；更糟的是流式生成期间用户根本不知道
                        // 新内容正在下面追加。这里补一个 44dp 的浮标，点一下回到最新。
                        // 用 animateFloatAsState + graphicsLayer 而不是 AnimatedVisibility：
                        // 这个 Box 嵌在 Column 里，AnimatedVisibility 会解析到
                        // ColumnScope 的重载，和 Modifier.align(BoxScope) 打架。
                        val fabAlpha by animateFloatAsState(
                            targetValue = if (follow) 0f else 1f,
                            animationSpec = tween(Motion.quick),
                            label = "scroll-bottom",
                        )
                        if (fabAlpha > 0f) {
                            val press = remember { MutableInteractionSource() }
                            Box(
                                Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp)
                                    .graphicsLayer { alpha = fabAlpha }
                                    .size(44.dp).clip(CircleShape)
                                    .background(Palette.Surface2)
                                    .border(1.dp, Palette.Line, CircleShape)
                                    .pressScale(press)
                                    .clickable(interactionSource = press, indication = null,
                                        role = Role.Button, onClickLabel = "回到最新消息") {
                                        follow = true
                                        scope.launch { listState.animateScrollToItem(0) }
                                    }
                                    .testTag("scroll-bottom"),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Icons.Filled.KeyboardArrowDown, "回到最新消息",
                                    Modifier.size(24.dp), tint = Palette.Fg2)
                            }
                        }
                    }
                }
                ChatMounts.headerExtras?.invoke(conv, settings)
                val autoWorldKey = conv?.let { c -> autoChar?.worldKey(c) }.orEmpty()
                LaunchedEffect(
                    st.convId,
                    conv?.messages?.size,
                    settings.autoCharMode,
                    autoWorldKey,
                    autoBusy,
                ) {
                    val c = conv
                    val svc = autoChar
                    if (c == null || svc == null) {
                        autoOffer = false
                        return@LaunchedEffect
                    }
                    if (autoBusy) return@LaunchedEffect
                    when (svc.modeOf(settings)) {
                        "off" -> autoOffer = false
                        "ask" -> autoOffer = svc.offer(c, templates, settings)
                        else -> {
                            autoOffer = false
                            if (svc.offer(c, templates, settings)) startAutoChar(svc, c, automatic = true)
                        }
                    }
                }
                if (autoOffer && autoChar != null && conv != null) {
                    val inWorld = com.aichat.app.plugins.rp.AutoChar.scopeOf(autoChar.convJs(conv)) ==
                        com.aichat.app.plugins.rp.AutoChar.Scope.CHARACTER_ONLY
                    AutoCharOfferBar(
                        inWorld = inWorld,
                        busy = autoBusy,
                        onDismiss = {
                            autoOffer = false
                            val c = conv
                            val svc = autoChar
                            if (c != null && svc != null) scope.launch {
                                controller.saveAutoChar(
                                    c.id,
                                    meta = autoMetaJson(
                                        c, svc, status = "dismissed", asked = true, dismissed = true,
                                    ),
                                )
                            }
                        },
                        onGenerate = {
                            val c = conv
                            if (c != null) startAutoChar(autoChar, c, automatic = false)
                        },
                    )
                }
                val tplName = conv?.templateName?.takeIf { it.isNotEmpty() }
                val tplEmoji = conv?.templateEmoji.orEmpty()
                InputBar(input, { input = it }, st.draftImages, controller::setDraftImages, busy,
                    onSend = { if (controller.send(input, st.draftImages, st.draftFiles)) { input = ""; controller.setDraftImages(emptyList()); controller.setDraftFiles(emptyList()) } },
                    onStop = controller::stop, onToast = controller::toast,
                    // 与消息列表同宽居中，否则大屏上正文收口了、输入条还横贯全屏
                    modifier = Modifier.imePadding().navigationBarsPadding().align(Alignment.CenterHorizontally)
                        .let { if (wide) it.widthIn(max = Adaptive.contentMax) else it },
                    files = st.draftFiles, onFiles = controller::setDraftFiles,
                    fileSourceMax = if (FileContext.chunkEnabled(settings.plugins)) ChunkRetrieval.SOURCE_MAX else FileText.DEFAULT_FILE_MAX,
                    tools = InputTools(onPrompts = { sheet = 1 }, onTemplates = { sheet = 2 },
                        templateLabel = tplName?.let { listOfNotNull(tplEmoji.takeIf { e -> e.isNotEmpty() }, it).joinToString(" ") },
                        searchOn = settings.searchOn, onSearch = controller::setSearchOn))
            }
        }
    }

    editing?.let { id ->
        val m = conv?.messages?.firstOrNull { it.id == id }
        if (m == null) editing = null else {
            val user = m.role == com.aichat.app.domain.model.Role.USER
            val (hint, warn) = controller.editHint(id) ?: (null to false)
            FullScreenEditor(
                title = if (user) "编辑消息" else "编辑 AI 回复",
                initial = m.content,
                actions = if (user) listOf(EditorAction("save", "保存"), EditorAction("resend", "保存并重新发送", primary = true))
                    else listOf(EditorAction("save", "保存", primary = true)),
                hint = hint, warn = warn, placeholder = if (user) "输入消息…" else "回复内容…",
                onResult = { key, text ->
                    val ok = if (key == "resend") controller.editAndResend(id, text) else controller.editMessage(id, text)
                    if (ok) editing = null
                },
                onDismiss = { editing = null })
        }
    }
    when (val p = plan) {
        is Plan.Toast -> LaunchedEffect(p) { controller.toast(p.text); plan = null }
        is Plan.Ask -> ConfirmDialog(p.title, p.body, p.okText, danger = p.danger, onOk = { plan = null; p.run() }, onDismiss = { plan = null })
        else -> {}
    }
    versionMenu?.let { id ->
        val m = conv?.messages?.firstOrNull { it.id == id }
        if (m == null || Versions.count(m) < 2) versionMenu = null else {
            val n = Versions.count(m); val cur = Versions.index(m)
            androidx.compose.material3.AlertDialog(onDismissRequest = { versionMenu = null },
                title = { Text((if (m.role == com.aichat.app.domain.model.Role.USER) "消息" else "回复") + "版本 ${cur + 1} / $n") },
                text = { Column(Modifier.testTag("version-menu")) {
                    (0 until n).filter { it != cur }.forEach { k ->
                        TextButton(onClick = { versionMenu = null; plan = controller.planSwitch(id, k) }) {
                            Text("切换到第 ${k + 1} 个：" + Versions.versionContent(m, k).replace(Regex("\\s+"), " ").take(24), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    TextButton(onClick = { versionMenu = null; plan = controller.planKeepOnly(id) }) { Text("只保留当前版本（第 ${cur + 1} 个）") }
                    TextButton(onClick = { versionMenu = null; plan = controller.planDeleteVersion(id, cur) }) {
                        Text("删除当前版本", color = MaterialTheme.colorScheme.error)
                    }
                } },
                confirmButton = { TextButton(onClick = { versionMenu = null }) { Text("取消") } })
        }
    }
    if (st.askSearchSetup) ConfirmDialog("还没有配置联网搜索", "联网搜索需要一个搜索服务。推荐 Tavily（注册即送免费额度）或国内的博查 Bocha，在设置中填入 API Key 即可。", "去设置",
        onOk = { controller.consumeAskSearch(); onOpenSettings(SettingsDestination.Search) }, onDismiss = controller::consumeAskSearch)
    panel?.let { id ->
        val page = com.aichat.app.ui.settings.PluginPanels.get(id) ?: com.aichat.app.ui.settings.PluginPanels.get(id.substringBefore('.'))
        androidx.compose.ui.window.Dialog(onDismissRequest = { panel = null },
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
            androidx.compose.material3.Surface(Modifier.fillMaxSize()) {
                if (page != null) page { panel = null }
                else com.aichat.app.ui.settings.SettingsPageScaffold(id, { panel = null }) {
                    Text("这个面板还不能打开", Modifier.padding(20.dp))
                }
            }
        }
    }
    if (sheet == 1) PromptSheet(onPick = { t -> input = if (input.isEmpty()) t else input + (if (input.endsWith("\n")) "" else "\n") + t; sheet = 0 },
        onManage = { sheet = 0; onOpenSettings(SettingsDestination.Prompts) }, onDismiss = { sheet = 0 })
    if (sheet == 2) TemplateSheet(
        currentTemplateId = conv?.templateId,
        hasSystem = !conv?.systemPrompt.isNullOrEmpty(),
        onApply = { t, text -> sheet = 0; plan = controller.planApplyTemplate(t?.id, t?.name, t?.emoji, text, t?.skill == true) },
        onManage = { sheet = 0; onOpenSettings(SettingsDestination.Templates) }, onDismiss = { sheet = 0 })
    // RP 合并面板：状态 / 记忆 / 章节 / 世界书 / 好感度 / 检视 / 插件 各 Tab 的接线与
    // 原独立对话框一一对应（回调语义不变），只是收敛到 rpHub 一个状态。
    if (rpHub != null && conv != null) {
        RpHubDialog(
            conv = conv,
            settings = settings,
            worlds = worlds,
            initialTab = rpHub ?: RpHubTab.STATUS,
            busy = autoBusy,
            progress = autoProgress,
            outcome = autoOutcome,
            plugins = deps.plugins.plugins,
            rpMemoryStore = deps.rpMemory,
            rpMemoryPlugin = deps.plugins.plugins.firstOrNull { it.id == "rpmemory" } as? com.aichat.app.plugins.rp.RpMemoryPlugin,
            rpCachePlugin = deps.plugins.plugins.firstOrNull { it.id == "rpcache" } as? com.aichat.app.plugins.rp.RpCachePlugin,
            onDismiss = { rpHub = null },
            onSaveRpBlocks = { blocks -> controller.setRpBlocks(conv.id, blocks) },
            // 选世界时顺手补开场白（旧版 applyWorld 的行为）；块仍由「保存」统一写
            onPickWorld = { w -> controller.applyWorld(conv.id, w) },
            onGenerate = { overwrite, only ->
                startAutoChar(roleChar, conv, automatic = false, overwrite = overwrite, only = only)
            },
            onSaveRpState = { controller.setRpStateJson(conv.id, it) },
            onSaveRpSettings = { values ->
                controller.setRpSettings(conv.id, values)
            },
            onSetConversationPlugin = { id, on -> controller.setConversationPlugin(id, on) },
            isActiveOf = { p -> deps.plugins.isActive(p.id, settings, conv) },
            onToast = controller::toast,
        )
    }
    if (ctxInspect) {
        ContextInspectorDialog(conv, onDismiss = { ctxInspect = false })
    }
    if (pluginErrPanel) {
        PluginErrorsDialog(
            errors = pluginErrs,
            onDismiss = { pluginErrPanel = false },
            onClear = { deps.plugins.clearErrors(); pluginErrPanel = false },
            nameOf = { id -> deps.plugins.plugins.firstOrNull { it.id == id }?.name ?: id },
        )
    }

    if (picker) ModelPicker(settings.providers, target?.first?.id, target?.second,
        onPick = { p, m -> controller.setModel(p, m); picker = false },
        onManage = { picker = false; onOpenSettings(SettingsDestination.Providers) },
        onDismiss = { picker = false },
        // 档位属于「模型」：按 服务商+模型 查，跨对话共享，所以切对话不会变回自动。
        // 先看即时覆盖层（点一下立刻变蓝），再回落到 settings 里存的值
        currentThinking = thinking[ProviderRules.thinkingKey(target?.first?.id, target?.second)]
            ?: controller.thinkingLevelOf(target?.first?.id, target?.second),
        onThinkingLevel = { controller.setThinkingLevel(it) },
        flexByProvider = remember(settings.providers, flex, target) {
            settings.providers.associate { provider ->
                provider.id to (flex[provider.id] ?: controller.flexOnOf(
                    provider.id,
                    target?.second.takeIf { target?.first?.id == provider.id },
                ))
            }
        },
        onFlexChange = { providerId, on -> controller.setFlexOn(providerId, on) })
    viewing?.let { ImageViewer(it) { viewing = null } }
}

@Composable
private fun RpConversationHeader(conv: Conversation, onClick: () -> Unit) {
    val current = remember(conv) {
        com.aichat.app.plugins.affect.Affect.affectSnapshots(toJs(conv), 1).lastOrNull()
    }
    val mood = (current?.get("mood") as? String)?.takeIf { it.isNotBlank() && it != "null" }
    val aff = current?.get("aff") as? Number
    Surface(
        onClick = onClick,
        color = Palette.Surface,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp)
            .testTag("rp-conversation-header"),
    ) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(conv.personaEmoji?.takeIf { it.isNotBlank() } ?: "✦", fontSize = 24.sp)
            Column(Modifier.weight(1f).padding(start = 10.dp)) {
                Text(conv.personaName ?: "角色", style = MaterialTheme.typography.titleSmall, color = Palette.Fg)
                Text(
                    listOfNotNull(mood, aff?.let { "好感 ${com.aichat.app.plugins.affect.Affect.affPct(it)} · ${com.aichat.app.plugins.affect.Affect.tierLabel(com.aichat.app.plugins.affect.Affect.tier(it.toDouble()))}" })
                        .joinToString(" · ").ifEmpty { "角色状态尚未记录" },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text("查看状态  ›", style = MaterialTheme.typography.labelMedium, color = Palette.Accent)
        }
    }
}


/** 读取 conv.extras.autoChar，把上次检查点还原成 UI 可展示的 Outcome。 */
private fun restoreAutoOutcome(
    conv: Conversation,
    svc: AutoCharService?,
): AutoCharService.Outcome? {
    val meta = conv.extras["autoChar"] as? JsonObject ?: return null
    val rawStatus = (meta["status"] as? JsonPrimitive)?.content.orEmpty()
    if (rawStatus !in setOf("running", "done", "partial", "already", "failed")) return null
    val scope = svc?.let { AutoChar.scopeOf(it.convJs(conv)) } ?: AutoChar.Scope.FULL
    val applied = jsonStrings(meta, "applied")
    val dropped = jsonStrings(meta, "dropped")
    val failed = jsonStrings(meta, "failedBatches")
    val status = if (rawStatus == "running") {
        if (applied.isNotEmpty()) "partial" else "failed"
    } else rawStatus
    val specs = svc?.batchesOf(scope).orEmpty().associateBy { it.key }
    val batches = failed.map { key ->
        AutoCharService.BatchResult(
            key = key,
            title = specs[key]?.title ?: key,
            status = "failed",
            reason = "上次生成未完成",
        )
    }
    val message = when {
        rawStatus == "running" -> "上次生成未完成，已写入的字段已保留"
        status == "partial" -> "部分批次失败，已保留成功字段"
        status == "already" -> "这个世界的角色卡已经有了，没有覆盖"
        status == "done" -> "已写入角色设定"
        else -> "上次生成失败"
    }
    return AutoCharService.Outcome(
        ok = status == "done" || status == "partial" || status == "already",
        scope = scope,
        status = status,
        applied = applied,
        dropped = dropped,
        failedBatches = failed,
        state = Js.fromJson(conv.rpState) as? JObj,
        opening = (meta["opening"] as? JsonPrimitive)?.content.orEmpty(),
        batches = batches,
        message = message,
    )
}

/**
 * conv.extras.autoChar 的统一形状。检查点只追加已有进度，不覆盖 rpState；
 * 最终结果再带 opening，由 ChatController.saveAutoChar 按正文去重插入。
 */
private fun autoMetaJson(
    conv: Conversation,
    svc: AutoCharService?,
    status: String,
    asked: Boolean,
    dismissed: Boolean = false,
    completed: Boolean = false,
    progress: AutoCharService.Progress? = null,
    outcome: AutoCharService.Outcome? = null,
    opening: String? = null,
): JsonObject {
    val base = conv.extras["autoChar"] as? JsonObject ?: JsonObject(emptyMap())
    val batches = outcome?.batches ?: progress?.batches.orEmpty()
    val applied = when {
        outcome != null -> outcome.applied
        progress != null -> batches.flatMap { it.applied }
        else -> jsonStrings(base, "applied")
    }.distinct()
    val dropped = when {
        outcome != null -> outcome.dropped
        progress != null -> batches.flatMap { it.dropped }
        else -> jsonStrings(base, "dropped")
    }.distinct()
    val failed = when {
        outcome != null -> outcome.failedBatches
        progress != null -> batches.filter { it.status == "failed" }.map { it.key }
        else -> jsonStrings(base, "failedBatches")
    }.distinct()
    val failedTitles = batches.filter { it.status == "failed" }.map { it.title }.distinct()
    val openingText = opening ?: (base["opening"] as? JsonPrimitive)?.content.orEmpty()
    val worldId = svc?.worldKey(conv)
        ?: (base["worldId"] as? JsonPrimitive)?.content.orEmpty()
    return buildJsonObject {
        base.forEach { (key, value) -> put(key, value) }
        put("worldId", JsonPrimitive(worldId))
        put("asked", JsonPrimitive(asked))
        put("dismissed", JsonPrimitive(dismissed))
        put("completed", JsonPrimitive(completed))
        put("status", JsonPrimitive(status))
        put("opening", JsonPrimitive(openingText))
        put("running", JsonPrimitive(if (status == "running") progress?.running.orEmpty() else ""))
        put("current", JsonPrimitive(progress?.current ?: 0))
        put("total", JsonPrimitive(progress?.total ?: 0))
        put("applied", JsonArray(applied.map { JsonPrimitive(it) }))
        put("dropped", JsonArray(dropped.map { JsonPrimitive(it) }))
        put("failedBatches", JsonArray(failed.map { JsonPrimitive(it) }))
        put("failedTitles", JsonArray(failedTitles.map { JsonPrimitive(it) }))
    }
}

private fun jsonStrings(obj: JsonObject, key: String): List<String> =
    (obj[key] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.content }.orEmpty()

/** 角色卡里显式的 RP 元数据键：任一非空即说明这是角色扮演卡，而不是普通助手人格。 */
private val RP_CARD_KEYS = listOf("cardSpec", "cardRaw", "firstMes", "loreText", "mesExample")

/** 人格 extras 是否带显式角色卡元数据（按 id 命中人格时使用）。 */
private fun hasRpCardMetadata(extras: Any?): Boolean =
    (extras as? Map<*, *>)?.let { map -> RP_CARD_KEYS.any { key -> present(map[key]) } } ?: false

/**
 * 宽松的「有值」判定：null / 空白串 / 空集合 / 空对象都算没有。
 * stateOf 的返回类型随实现可能是 JsonObject、Map 或普通对象，这里不绑定具体类型。
 */
private fun present(value: Any?): Boolean = when (value) {
    null -> false
    is JsonPrimitive -> !value.contentOrNull.isNullOrBlank()
    is CharSequence -> value.isNotBlank()
    is JsonObject -> value.isNotEmpty()
    is JsonArray -> value.isNotEmpty()
    is Map<*, *> -> value.isNotEmpty()
    is Collection<*> -> value.isNotEmpty()
    else -> true
}

/**
 * 会话是否显式挂着世界——RP 分层只认配置，不看消息正文。
 *
 * 世界引用有三代写法，都要认：
 *  1. 服务层 [AutoCharService.worldKey] 认得的世界键：原生 startFromWorld / applyWorld 把世界与
 *     设定块写进会话、但没留原始引用时，只有它能看出来（对话页别处也在用它）；
 *  2. `Worlds.makeWorldRef` 写下的对象（`{id, ...}`，不是字符串），以及更早的字符串形态；
 *  3. 老数据的根字段 `extras.worldId` / `extras.worldRef`。
 * 解析一律走 contentOrNull：JsonNull 的 content 是 "null"，不能当成世界名。
 */
private fun worldConfigured(conv: Conversation?, svc: AutoCharService?): Boolean {
    if (conv == null) return false
    if (!svc?.worldKey(conv).isNullOrBlank()) return true
    return listOfNotNull(
        conv.rpState?.get("worldRef"),
        conv.extras["worldRef"],
        conv.extras["worldId"],
    ).any { ref ->
        when (ref) {
            is JsonPrimitive -> !ref.contentOrNull.isNullOrBlank()
            is JsonObject -> !(ref["id"] as? JsonPrimitive)?.contentOrNull.isNullOrBlank()
            else -> false
        }
    }
}
