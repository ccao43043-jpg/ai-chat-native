package com.aichat.app.ui.chat

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.aichat.app.data.repo.JsonDocStore
import com.aichat.app.domain.ChatPlugin
import com.aichat.app.domain.model.AppSettings
import com.aichat.app.domain.model.Conversation
import com.aichat.app.domain.model.World
import com.aichat.app.plugins.rp.AutoCharService
import com.aichat.app.plugins.rp.RpCachePlugin
import com.aichat.app.plugins.rp.RpMemoryPlugin
import com.aichat.app.ui.settings.PluginToggles
import com.aichat.app.ui.theme.Palette
import kotlinx.serialization.json.JsonObject

enum class RpHubTab(val label: String, val key: String) {
    STATUS("状态", "status"),
    MEMORY("记忆", "memory"),
    CHAPTER("章节", "chapter"),
    MORE("更多", "more"),
}

private enum class RpMoreTab(val label: String, val key: String) {
    SETTINGS("角色与世界设定", "settings"),
    LORE("世界书", "lore"),
    INSPECT("检视", "inspect"),
    PLUGINS("本对话插件", "plugins"),
}

@Composable
fun RpHubDialog(
    conv: Conversation,
    settings: AppSettings,
    worlds: List<World>,
    initialTab: RpHubTab = RpHubTab.STATUS,
    busy: Boolean = false,
    progress: AutoCharService.Progress? = null,
    outcome: AutoCharService.Outcome? = null,
    plugins: List<ChatPlugin> = emptyList(),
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
    var tab by rememberSaveable(conv.id) { mutableStateOf(initialTab) }
    var moreTab by rememberSaveable(conv.id) { mutableStateOf(RpMoreTab.SETTINGS) }
    var chapterBusy by rememberSaveable(conv.id) { mutableStateOf(false) }
    var editedSettings by rememberSaveable(conv.id) { mutableStateOf(emptyMap<String, String>()) }
    val originalSettings = remember(conv.id, conv.rpState) { blockContents(conv) }
    val changedSettings = editedSettings.filter { (id, value) -> value != originalSettings[id].orEmpty() }
    val hasUnsavedSettings = changedSettings.isNotEmpty()
    var confirmDiscard by rememberSaveable(conv.id) { mutableStateOf(false) }
    val savedPages = rememberSaveableStateHolder()

    fun requestDismiss() {
        if (chapterBusy) return
        if (hasUnsavedSettings) confirmDiscard = true else onDismiss()
    }

    fun back() {
        when {
            tab == RpHubTab.MORE && moreTab != RpMoreTab.SETTINGS -> moreTab = RpMoreTab.SETTINGS
            tab != RpHubTab.STATUS -> tab = RpHubTab.STATUS
            tab == RpHubTab.STATUS -> requestDismiss()
        }
    }
    BackHandler(onBack = ::back)

    Dialog(
        onDismissRequest = ::requestDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier.fillMaxSize().testTag("rp-hub"),
            color = MaterialTheme.colorScheme.background,
        ) {
            Column(Modifier.fillMaxSize().navigationBarsPadding()) {
                Row(
                    Modifier.fillMaxWidth().padding(start = 4.dp, end = 12.dp, top = 8.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = ::back, enabled = !chapterBusy, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Filled.ArrowBack, "返回", tint = Palette.Accent)
                    }
                    Column(Modifier.weight(1f)) {
                        Text("RP 面板", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                        Text(
                            listOfNotNull(conv.personaName, conv.title.takeIf { it != conv.personaName }).joinToString(" · ").ifEmpty { "当前对话" },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                    TextButton(onClick = ::requestDismiss, enabled = !chapterBusy) { Text("完成") }
                }
                ScrollableTabRow(
                    selectedTabIndex = tab.ordinal,
                    edgePadding = 12.dp,
                    modifier = Modifier.testTag("rp-hub-tabs"),
                ) {
                    RpHubTab.entries.forEach { entry ->
                        Tab(
                            selected = tab == entry,
                            onClick = { tab = entry },
                            modifier = Modifier.testTag("rp-hub-tab-${entry.key}"),
                            text = { Text(entry.label) },
                        )
                    }
                }
                if (tab == RpHubTab.MORE) {
                    ScrollableTabRow(selectedTabIndex = moreTab.ordinal, edgePadding = 12.dp) {
                        RpMoreTab.entries.forEach { entry ->
                            Tab(selected = moreTab == entry, onClick = { moreTab = entry }, text = { Text(entry.label) })
                        }
                    }
                }
                Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp).testTag("rp-hub-content")) {
                    when (tab) {
                        RpHubTab.STATUS -> savedPages.SaveableStateProvider("status-${conv.id}") {
                            RpOverviewContent(conv, onEdit = { tab = RpHubTab.MORE; moreTab = RpMoreTab.SETTINGS })
                        }
                        RpHubTab.MEMORY -> savedPages.SaveableStateProvider("memory-${conv.id}") {
                            RpMemoryPanelContent(conv, settings, rpMemoryStore, rpMemoryPlugin, onToast,
                                maxContentHeight = androidx.compose.ui.unit.Dp.Unspecified)
                        }
                        RpHubTab.CHAPTER -> savedPages.SaveableStateProvider("chapter-${conv.id}") {
                            RpChapterContent(conv, settings, rpCachePlugin, onSaveRpState, onToast,
                                busy = chapterBusy, onBusyChange = { chapterBusy = it },
                                maxContentHeight = androidx.compose.ui.unit.Dp.Unspecified)
                        }
                        RpHubTab.MORE -> savedPages.SaveableStateProvider("more-${conv.id}-${moreTab.key}") {
                            when (moreTab) {
                                RpMoreTab.SETTINGS -> RpPanelContent(
                                    conv, worlds,
                                    onDismiss = { moreTab = RpMoreTab.SETTINGS; tab = RpHubTab.STATUS },
                                    onSave = { changes ->
                                        onSaveRpBlocks(changes)
                                        editedSettings = emptyMap()
                                        moreTab = RpMoreTab.SETTINGS
                                        tab = RpHubTab.STATUS
                                    },
                                    onPickWorld = onPickWorld,
                                    busy = busy,
                                    progress = progress,
                                    outcome = outcome,
                                    onGenerate = onGenerate,
                                    maxContentHeight = androidx.compose.ui.unit.Dp.Unspecified,
                                    editedState = editedSettings,
                                    onEditedStateChange = { editedSettings = it },
                                )
                                RpMoreTab.LORE -> RpLoreContent(conv, onSaveRpState, onToast,
                                    maxContentHeight = androidx.compose.ui.unit.Dp.Unspecified)
                                RpMoreTab.INSPECT -> RpInspectContent(conv, settings, onDismiss = {}, onSaveSettings = onSaveRpSettings,
                                    maxContentHeight = androidx.compose.ui.unit.Dp.Unspecified)
                                RpMoreTab.PLUGINS -> ConvPluginsContent(plugins, conv, settings, isActiveOf, onSetConversationPlugin)
                            }
                        }
                    }
                }
            }
        }
    }
    if (confirmDiscard) AlertDialog(
        onDismissRequest = { confirmDiscard = false },
        title = { Text("还有未保存的设定") },
        text = { Text("保存当前设定、放弃改动，或返回继续编辑。") },
        confirmButton = {
            TextButton(enabled = !busy, onClick = {
                onSaveRpBlocks(changedSettings)
                editedSettings = emptyMap()
                confirmDiscard = false
                onDismiss()
            }) { Text("保存并关闭") }
        },
        dismissButton = {
            TextButton(onClick = { confirmDiscard = false; editedSettings = emptyMap(); onDismiss() }) {
                Text("放弃并关闭")
            }
            TextButton(onClick = { confirmDiscard = false }) { Text("继续编辑") }
        },
    )
}

@Composable
private fun RpOverviewContent(conv: Conversation, onEdit: () -> Unit) {
    Column(Modifier.fillMaxSize().testTag("rp-overview")) {
        Surface(
            color = Palette.Surface,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
        ) {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(conv.personaEmoji?.takeIf { it.isNotBlank() } ?: "✦", style = MaterialTheme.typography.headlineMedium)
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(conv.personaName?.takeIf { it.isNotBlank() } ?: "本会话角色", style = MaterialTheme.typography.titleMedium)
                    Text("角色状态与最近数值", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                TextButton(onClick = onEdit) { Text("编辑设定") }
            }
        }
        AffectPanelContent(conv, showDiagnostics = true, maxHeight = androidx.compose.ui.unit.Dp.Unspecified)
    }
}

@Composable
internal fun ConvPluginsContent(
    plugins: List<ChatPlugin>,
    conv: Conversation?,
    settings: AppSettings,
    isActiveOf: (ChatPlugin) -> Boolean,
    onSetConversationPlugin: (String, Boolean) -> Unit,
) {
    val perConv = plugins.filter { it.perConversation }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("这些开关只影响当前对话。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (perConv.isEmpty()) Text("没有可按对话开关的插件")
        perConv.forEach { plugin ->
            val eligible = conv != null && PluginToggles.enabled(settings, plugin) && plugin.canActivate(conv, settings)
            val active = eligible && isActiveOf(plugin)
            Surface(color = Palette.Surface, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.padding(horizontal = 14.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(plugin.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                    Switch(active, { onSetConversationPlugin(plugin.id, it) }, enabled = eligible)
                }
            }
        }
    }
}
