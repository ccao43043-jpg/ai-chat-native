package com.aichat.app.ui.chat

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.aichat.app.data.repo.JsonDocStore
import com.aichat.app.domain.ChatPlugin
import com.aichat.app.domain.model.AppSettings
import com.aichat.app.domain.model.Conversation
import com.aichat.app.domain.model.World
import com.aichat.app.plugins.rp.AutoCharService
import com.aichat.app.plugins.rp.RpCachePlugin
import com.aichat.app.plugins.rp.RpMemoryPlugin
import com.aichat.app.ui.settings.PluginToggles
import kotlinx.serialization.json.JsonObject

/**
 * RP 合并面板：一张 AlertDialog + Tab（状态 / 记忆 / 章节 / 世界书 / 好感度 / 检视 / 插件），
 * 收编原来溢出菜单里的六个 RP 独立入口和「本对话插件」对话框。
 *
 * 每个 Tab 直接复用各面板抽出的 internal Content（[RpPanelContent] / [RpMemoryPanelContent] /
 * [RpChapterContent] / [RpLoreContent] / [AffectPanelContent] / [RpInspectContent] /
 * [ConvPluginsContent]），原对话框壳保持兼容（spec B）。
 */
enum class RpHubTab(val label: String, val key: String) {
    STATUS("状态", "status"),
    MEMORY("记忆", "memory"),
    CHAPTER("章节", "chapter"),
    LORE("世界书", "lore"),
    AFFECT("好感度", "affect"),
    INSPECT("检视", "inspect"),
    PLUGINS("插件", "plugins"),
}

/**
 * @param initialTab 打开时选中的 Tab（菜单/徽章入口可以直跳对应页）。
 * @param plugins 注册表的全量插件；插件 Tab 内部按 [ChatPlugin.perConversation] 过滤。
 * @param isActiveOf 本会话是否在跑（deps.plugins.isActive(p.id, settings, conv)，conv 由调用方闭包）。
 */
@Composable
fun RpHubDialog(
    conv: Conversation,
    settings: AppSettings,
    worlds: List<World>,
    initialTab: RpHubTab = RpHubTab.STATUS,
    /** 状态 Tab 的「AI 角色书」分批生成状态 */
    busy: Boolean = false,
    progress: AutoCharService.Progress? = null,
    outcome: AutoCharService.Outcome? = null,
    plugins: List<ChatPlugin> = emptyList(),
    /** rp-memory.json 存储；null 时记忆 Tab 显示演示模式空态 */
    rpMemoryStore: JsonDocStore? = null,
    rpMemoryPlugin: RpMemoryPlugin? = null,
    rpCachePlugin: RpCachePlugin? = null,
    onDismiss: () -> Unit,
    onSaveRpBlocks: (Map<String, String>) -> Unit,
    onPickWorld: (World) -> Unit,
    onGenerate: ((overwrite: Boolean, only: List<String>?) -> Unit)? = null,
    onSaveRpState: (JsonObject) -> Unit,
    onSaveRpSettings: (Map<String, String>) -> Unit,
    onSetConversationPlugin: (String, Boolean) -> Unit,
    isActiveOf: (ChatPlugin) -> Boolean,
    onToast: (String) -> Unit,
) {
    var tab by remember(initialTab) { mutableStateOf(initialTab) }
    // 章节 Tab 的生成中状态：content 负责发请求，busy 抬到这里（与 RpChapterDialog 薄壳同一套接线）
    var chapterBusy by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = { if (!chapterBusy) onDismiss() },
        modifier = Modifier.testTag("rp-hub"),
        title = { Text("RP 面板") },
        text = {
            Column(Modifier.testTag("rp-hub-content")) {
                ScrollableTabRow(
                    selectedTabIndex = tab.ordinal,
                    edgePadding = 0.dp,
                    modifier = Modifier.testTag("rp-hub-tabs"),
                ) {
                    RpHubTab.entries.forEach { t ->
                        Tab(
                            selected = tab == t,
                            onClick = { tab = t },
                            modifier = Modifier.testTag("rp-hub-tab-" + t.key),
                            text = { Text(t.label) },
                        )
                    }
                }
                // 各 Tab 的 content 自带滚动与高度上限，这里只负责切换
                Box(Modifier.padding(top = 8.dp).fillMaxWidth()) {
                    when (tab) {
                        RpHubTab.STATUS -> RpPanelContent(
                            conv = conv,
                            worlds = worlds,
                            onDismiss = onDismiss,
                            onSave = onSaveRpBlocks,
                            onPickWorld = onPickWorld,
                            busy = busy,
                            progress = progress,
                            outcome = outcome,
                            onGenerate = onGenerate,
                        )
                        RpHubTab.MEMORY -> RpMemoryPanelContent(
                            conv = conv,
                            settings = settings,
                            store = rpMemoryStore,
                            plugin = rpMemoryPlugin,
                            onToast = onToast,
                        )
                        RpHubTab.CHAPTER -> RpChapterContent(
                            conv = conv,
                            settings = settings,
                            plugin = rpCachePlugin,
                            onSaveState = onSaveRpState,
                            onToast = onToast,
                            busy = chapterBusy,
                            onBusyChange = { chapterBusy = it },
                        )
                        RpHubTab.LORE -> RpLoreContent(
                            conv = conv,
                            onSaveState = onSaveRpState,
                            onToast = onToast,
                        )
                        RpHubTab.AFFECT -> AffectPanelContent(conv = conv)
                        RpHubTab.INSPECT -> RpInspectContent(
                            conv = conv,
                            settings = settings,
                            onDismiss = onDismiss,
                            onSaveSettings = onSaveRpSettings,
                        )
                        RpHubTab.PLUGINS -> ConvPluginsContent(
                            plugins = plugins,
                            conv = conv,
                            settings = settings,
                            isActiveOf = isActiveOf,
                            onSetConversationPlugin = onSetConversationPlugin,
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("完成") } },
    )
}

/**
 * 「本对话插件」的 text 槽内容：按对话开关的插件列表（含好感度 affect —— 它是 perConversation
 * 插件，这条开关路径不能丢）。原来内联在 ChatScreen 里，Hub 收编后抽到这里。
 *
 * @param plugins 注册表的全量插件，perConversation 过滤在这里做。
 */
@Composable
internal fun ConvPluginsContent(
    plugins: List<ChatPlugin>,
    conv: Conversation?,
    settings: AppSettings,
    isActiveOf: (ChatPlugin) -> Boolean,
    onSetConversationPlugin: (String, Boolean) -> Unit,
) {
    val perConv = plugins.filter { it.perConversation }
    Column(Modifier.fillMaxWidth()) {
        if (perConv.isEmpty()) Text("没有可按对话开关的插件")
        perConv.forEach { p ->
            val on = conv?.let { PluginToggles.convEnabled(it.extras, p.id) } ?: (conv != null && isActiveOf(p))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(p.name, Modifier.weight(1f))
                Switch(on, { onSetConversationPlugin(p.id, it) }, enabled = conv != null)
            }
        }
    }
}
