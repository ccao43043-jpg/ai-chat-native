package com.aichat.app.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Create
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aichat.app.ui.common.LocalUiDeps
import com.aichat.app.ui.theme.Palette
import com.aichat.app.ui.theme.Space
import kotlinx.coroutines.launch

/**
 * 设置壳：自带一个小返回栈。返回键 / 左上角返回 = 弹栈；栈空 = 关闭设置（回到聊天）。
 * 子页面可以自己用 BackHandler 先拦截（例如服务商编辑页的「放弃修改？」）。
 */
@Composable
fun SettingsScreen(start: SettingsDestination, onClose: () -> Unit, onStartPersona: ((com.aichat.app.domain.model.Persona) -> Unit)? = null, onStartWorld: ((com.aichat.app.domain.model.World) -> Unit)? = null) {
    // 栈元素：SettingsDestination.name 或 "panel:<pluginId>"（插件面板挂载点）
    val stack = remember(start) { mutableStateListOf(start.name) }
    val snack = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val toast: (String) -> Unit = { m -> scope.launch { snack.showSnackbar(m) } }
    var forward by remember { mutableStateOf(true) }
    val back: () -> Unit = { if (stack.size > 1) { forward = false; stack.removeAt(stack.size - 1) } else onClose() }
    BackHandler(onBack = back)
    val top = stack.last()
    val panel = top.removePrefix("panel:").takeIf { top.startsWith("panel:") }
    val dest = if (panel != null) SettingsDestination.Plugins else SettingsDestination.valueOf(top)
    val mounted = SettingsMounts.get(dest)
    val pages = rememberSaveableStateHolder()
    Box(Modifier.fillMaxSize().background(Palette.Bg).testTag("settings")) {
        AnimatedContent(
            targetState = top,
            transitionSpec = {
                val ease = FastOutSlowInEasing
                if (forward) {
                    slideInHorizontally(tween(260, easing = ease)) { it } togetherWith slideOutHorizontally(tween(220, easing = ease)) { -it / 4 }
                } else {
                    slideInHorizontally(tween(260, easing = ease)) { -it / 4 } togetherWith slideOutHorizontally(tween(220, easing = ease)) { it }
                }
            },
            label = "settingsPage",
        ) { page ->
        val pagePanel = page.removePrefix("panel:").takeIf { page.startsWith("panel:") }
        val pageDest = if (pagePanel != null) SettingsDestination.Plugins else SettingsDestination.valueOf(page)
        val pageMounted = SettingsMounts.get(pageDest)
        pages.SaveableStateProvider(page) {
        when {
            pagePanel != null -> PluginPanels.get(pagePanel)?.invoke(back) ?: SettingsPageScaffold(pagePanel ?: page, back) { Text("该插件没有面板", Modifier.padding(20.dp)) }
            pageMounted != null -> pageMounted(back)
            pageDest == SettingsDestination.Main -> SettingsMain(onBack = back, open = { forward = true; stack.add(it.name) })
            pageDest == SettingsDestination.Search -> SearchSettingsScreen(onBack = back, toast = toast)
            pageDest == SettingsDestination.Plugins -> PluginsScreen(onBack = back, openPanel = { forward = true; stack.add("panel:$it") })
            pageDest == SettingsDestination.Prompts -> com.aichat.app.ui.library.PromptsScreen(onBack = back, toast = toast)
            pageDest == SettingsDestination.Templates -> com.aichat.app.ui.library.TemplatesScreen(onBack = back, toast = toast)
            pageDest == SettingsDestination.Personas -> com.aichat.app.ui.library.PersonasScreen(onBack = back, toast = toast,
                onStart = { p -> onStartPersona?.invoke(p); onClose() })
            pageDest == SettingsDestination.General -> GeneralSettings(onBack = back, toast = toast)
            pageDest == SettingsDestination.AutoChar -> AutoCharSettings(onBack = back, toast = toast)
            pageDest == SettingsDestination.Usage -> UsageScreen(onBack = back, toast = toast)
            pageDest == SettingsDestination.Providers -> ProvidersScreen(onBack = back, toast = toast)
            pageDest == SettingsDestination.DataBackup -> DataBackupScreen(onBack = back, toast = toast)
        pageDest == SettingsDestination.Worlds -> WorldsScreen(onBack = back, toast = toast, onStart = { w -> onStartWorld?.invoke(w); onClose() })
        pageDest == SettingsDestination.Balance -> BalanceScreen(onBack = back, toast = toast)
        pageDest == SettingsDestination.Knowledge -> KnowledgeScreen(onBack = back, toast = toast)
            else -> SettingsPageScaffold(pageDest.title, back) {
                Text("「${pageDest.title}」还没做好", modifier = Modifier.padding(20.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        }
        }
        SnackbarHost(snack, Modifier.align(Alignment.BottomCenter).imePadding())
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsPageScaffold(title: String, onBack: () -> Unit, actions: @Composable () -> Unit = {}, content: @Composable () -> Unit) {
    Scaffold(containerColor = Palette.Bg, topBar = {
        TopAppBar(
            title = { Text(title) },
            navigationIcon = { IconButton(onClick = onBack, Modifier.testTag("settings-back")) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回") } },
            actions = { actions() },
            colors = androidx.compose.material3.TopAppBarDefaults.topAppBarColors(containerColor = Palette.Bg),
        )
    }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().imePadding().verticalScroll(rememberScrollState())) { content() }
    }
}

@Composable
fun SettingsRow(title: String, subtitle: String? = null, tag: String? = null, onClick: () -> Unit) {
    androidx.compose.material3.Surface(
        color = com.aichat.app.ui.theme.Palette.Surface,
        shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).clickable(onClick = onClick)
            .let { if (tag != null) it.testTag(tag) else it },
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            Text(title, color = com.aichat.app.ui.theme.Palette.Fg, fontSize = 15.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            if (subtitle != null) Text(subtitle, fontSize = 12.sp, color = com.aichat.app.ui.theme.Palette.Fg3, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        }
    }
}

/**
 * 设置枢纽页：概览卡讲清"现在用的是谁"，下面按意图分四组。
 *
 * 分组的依据是用户想干什么，不是代码结构：换模型 → 加能力 → 管内容 → 保数据。
 * 右侧的值让人不用点进去就知道现状；「待实现」写在副标题里，不另起一行。
 */
@Composable
private fun SettingsMain(onBack: () -> Unit, open: (SettingsDestination) -> Unit) {
    val deps = LocalUiDeps.current
    val s by deps.settings.settings.collectAsStateWithLifecycle()
    val primary = s.providers.firstOrNull { it.id == s.lastProviderId } ?: s.providers.firstOrNull()
    val keys = s.providers.count { it.hasKey }
    val worlds by deps.library.worlds.collectAsState(initial = emptyList())
    SettingsPageScaffold("设置", onBack) {
        Column(Modifier.padding(horizontal = Space.page).padding(top = 4.dp)) {
            HubOverviewCard(
                title = primary?.name ?: "还没有服务商",
                subtitle = if (primary == null) "添加一个服务商就能开始对话" else
                    "已填 Key $keys 个 · 模型 ${primary.models.firstOrNull() ?: "未选"}",
                status = "数据只在本机 · 不需要账号",
                onClick = { open(SettingsDestination.Providers) },
                icon = Icons.Filled.AccountCircle,
            )

            SettingsGroup("模型与服务") {
                SettingsTileRow(Icons.Filled.AccountCircle, "服务商", "地址、Key、可用模型",
                    value = "${s.providers.size} 个", tag = "row-providers") { open(SettingsDestination.Providers) }
                SettingsTileRow(Icons.Filled.Settings, "对话默认参数", "系统提示词、温度、最大输出、流式",
                    tag = "row-general") { open(SettingsDestination.General) }
                SettingsTileRow(Icons.Filled.Search, "联网搜索", "答案里带上网页结果",
                    value = if (s.searchOn) "已开启" else "已关闭", tag = "row-search") { open(SettingsDestination.Search) }
            }

            SettingsGroup("能力") {
                SettingsTileRow(Icons.Filled.Build, "插件", "缓存、资料库、好感度、用量",
                    tag = "row-plugins") { open(SettingsDestination.Plugins) }
                SettingsTileRow(Icons.Filled.Face, "助手库", "常用助手、角色卡导入导出",
                    tag = "row-personas") { open(SettingsDestination.Personas) }
                SettingsTileRow(Icons.Filled.Face, "角色生成", "RP 首条消息后自动生成 / 先询问",
                    value = when (s.autoCharMode.ifEmpty { "auto" }) { "off" -> "已关闭"; "ask" -> "先询问"; else -> "直接生成" },
                    tag = "row-autochar") { open(SettingsDestination.AutoChar) }
            }

            SettingsGroup("内容") {
                SettingsTileRow(Icons.Filled.Create, "提示词库", "常用文字，一键插入输入框",
                    tag = "row-prompts") { open(SettingsDestination.Prompts) }
                SettingsTileRow(Icons.AutoMirrored.Filled.List, "提示词模板", "切换本对话的系统提示词",
                    tag = "row-templates") { open(SettingsDestination.Templates) }
                SettingsTileRow(Icons.Filled.Place, "世界模板", "可复用的世界观 / 角色卡 / 规则",
                    value = "${worlds.size} 个", tag = "row-worlds") {
                    open(SettingsDestination.Worlds)
                }
                SettingsTileRow(Icons.Filled.Info, "知识库", "按世界保存，聊天时按需检索注入",
                    tag = "row-knowledge") { open(SettingsDestination.Knowledge) }
            }

            SettingsGroup("数据") {
                SettingsTileRow(Icons.Filled.Share, "数据与备份", "导出 / 导入整库 zip、导出全部对话 JSON",
                    tag = "row-backup") { open(SettingsDestination.DataBackup) }
                SettingsTileRow(Icons.Filled.DateRange, "用量统计", "按区间、模型、单日看 token 与费用",
                    tag = "row-usage") { open(SettingsDestination.Usage) }
                SettingsTileRow(Icons.Filled.ShoppingCart, "余额", "DeepSeek / 硅基流动 / Moonshot / OpenRouter",
                    tag = "row-balance") { open(SettingsDestination.Balance) }
            }

            Spacer(Modifier.height(Space.group))
            Text(
                "版本 1.8.0 · 数据只存在这台设备上",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = Space.tight, vertical = Space.titleGap),
            )
        }
    }
}

/** 解析温度：空 = 未设（JS ''），否则 0–2 */
fun parseTemperature(s: String): Result<Double?> {
    val t = s.trim(); if (t.isEmpty()) return Result.success(null)
    val v = t.toDoubleOrNull() ?: return Result.failure(IllegalArgumentException("温度需为数字"))
    return if (v in 0.0..2.0) Result.success(v) else Result.failure(IllegalArgumentException("温度范围 0–2"))
}
/** 解析最大输出：空 = 未设，否则正整数 */
fun parseMaxTokens(s: String): Result<Int?> {
    val t = s.trim(); if (t.isEmpty()) return Result.success(null)
    val v = t.toIntOrNull() ?: return Result.failure(IllegalArgumentException("最大输出需为整数"))
    return if (v > 0) Result.success(v) else Result.failure(IllegalArgumentException("最大输出需大于 0"))
}
/** 解析 top_p：空 = 未设，否则 0–1 */
fun parseTopP(s: String): Result<Double?> {
    val t = s.trim(); if (t.isEmpty()) return Result.success(null)
    val v = t.toDoubleOrNull() ?: return Result.failure(IllegalArgumentException("top_p 需为数字"))
    return if (v in 0.0..1.0) Result.success(v) else Result.failure(IllegalArgumentException("top_p 范围 0–1"))
}
/** 解析 frequency_penalty：空 = 未设，否则 -2–2 */
fun parseFrequencyPenalty(s: String): Result<Double?> {
    val t = s.trim(); if (t.isEmpty()) return Result.success(null)
    val v = t.toDoubleOrNull() ?: return Result.failure(IllegalArgumentException("重复惩罚需为数字"))
    return if (v in -2.0..2.0) Result.success(v) else Result.failure(IllegalArgumentException("重复惩罚范围 -2–2"))
}

@Composable
private fun GeneralSettings(onBack: () -> Unit, toast: (String) -> Unit) {
    val deps = LocalUiDeps.current
    val s by deps.settings.settings.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var sys by rememberSaveable { mutableStateOf(s.systemPrompt) }
    var temp by rememberSaveable { mutableStateOf(s.temperature?.toString().orEmpty()) }
    var maxT by rememberSaveable { mutableStateOf(s.maxTokens?.toString().orEmpty()) }
    var topP by rememberSaveable { mutableStateOf(s.topP?.toString().orEmpty()) }
    var freq by rememberSaveable { mutableStateOf(s.frequencyPenalty?.toString().orEmpty()) }
    var stream by rememberSaveable { mutableStateOf(s.stream) }
    val save = {
        val t = parseTemperature(temp); val m = parseMaxTokens(maxT)
        val p = parseTopP(topP); val f = parseFrequencyPenalty(freq)
        val err = t.exceptionOrNull() ?: m.exceptionOrNull() ?: p.exceptionOrNull() ?: f.exceptionOrNull()
        if (err != null) toast(err.message ?: "输入有误")
        else scope.launch {
            deps.settings.update { it.copy(systemPrompt = sys, temperature = t.getOrNull(), maxTokens = m.getOrNull(), topP = p.getOrNull(), frequencyPenalty = f.getOrNull(), stream = stream) }
            toast("已保存")
        }
    }
    SettingsPageScaffold("对话默认参数", onBack, actions = { TextButton(onClick = { save() }, Modifier.testTag("general-save")) { Text("保存") } }) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            com.aichat.app.ui.common.SoftField(sys, { sys = it }, label = { Text("默认系统提示词") }, minLines = 3, maxLines = 10, modifier = Modifier.fillMaxWidth())
            com.aichat.app.ui.common.SoftField(temp, { temp = it }, label = { Text("温度（留空 = 服务商默认）") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
            com.aichat.app.ui.common.SoftField(maxT, { maxT = it }, label = { Text("最大输出 tokens（留空 = 自动）") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
            com.aichat.app.ui.common.SoftField(topP, { topP = it }, label = { Text("top_p（留空 = 服务商默认，0–1）") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
            com.aichat.app.ui.common.SoftField(freq, { freq = it }, label = { Text("重复惩罚 frequency_penalty（留空 = 服务商默认，-2–2）") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("流式输出", modifier = Modifier.weight(1f)); Switch(stream, { stream = it })
            }
        }
    }
}

@Composable
private fun AutoCharSettings(onBack: () -> Unit, toast: (String) -> Unit) {
    val deps = LocalUiDeps.current
    val s by deps.settings.settings.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val current = s.autoCharMode.ifEmpty { "auto" }
    val description = when (current) {
        "off" -> "不自动询问，也不自动生成；RP 面板里仍可手动生成角色卡。"
        "ask" -> "首条用户消息后显示询问条；点「不用」会记住这个世界的选择。"
        else -> "首条用户消息满足条件时直接生成，不显示询问条；换世界后会重新判断。"
    }
    SettingsPageScaffold("角色生成", onBack) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("首条消息后", style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("off" to "不自动", "ask" to "先询问", "auto" to "直接生成").forEach { (key, label) ->
                    FilterChip(
                        selected = current == key,
                        onClick = {
                            scope.launch {
                                deps.settings.update { it.copy(autoCharMode = key) }
                                toast("已切换为$label")
                            }
                        },
                        label = { Text(label) },
                        modifier = Modifier.testTag("autochar-mode-$key"),
                    )
                }
            }
            Text(description, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            SettingsGroup("生成方式") {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("按字段分成 2–4 个短批次", style = MaterialTheme.typography.bodyMedium)
                    Text("每批只带相关上下文；单批失败不会清空已成功字段，可从失败批次继续。",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("世界模板中只补角色卡与示例对白，不改写世界观。",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}
