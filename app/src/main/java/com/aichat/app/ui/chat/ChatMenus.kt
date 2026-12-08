package com.aichat.app.ui.chat

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.aichat.app.ui.theme.Palette

internal val MenuItemPad = PaddingValues(horizontal = 16.dp, vertical = 0.dp)

@Composable
internal fun MenuSection(label: String) {
    Text(
        label,
        style = MaterialTheme.typography.labelSmall,
        color = Palette.Fg3,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 2.dp),
    )
}

@Composable
internal fun MenuEntry(label: String, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(label, style = MaterialTheme.typography.bodyMedium, color = Palette.Fg) },
        onClick = onClick,
        contentPadding = MenuItemPad,
        // 48dp 是 Material 3 菜单项的默认高度；原来的 40dp 在长按弹出的
        // 溢出菜单里偏挤，连续点几项容易误触相邻项。
        modifier = Modifier.height(48.dp),
    )
}

/**
 * 溢出菜单精简版：每区最多一项——对话区「导出本对话」、RP 区「RP 面板」（合并面板
 * [RpHubDialog] 的唯一菜单入口）、其他区「数据与备份」。设置走左侧抽屉，体检/生图与
 * 六个 RP 独立入口已撤下（功能代码保留，见 ContextInspectorDialog / ImageGen / 各面板）。
 *
 * [extraMenu] 动态项原样保留：插件错误条目的文案「插件错误（N）」由 ChatScreen 拼装，
 * 被 PluginErrorsUiTest 锁定，不能改格式。
 *
 * [headerContent] 是顶栏下沉下来的状态区（用量 / 插件徽标）；为空时不渲染任何段落。
 */
@Composable
internal fun ChatOverflowMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    conv: com.aichat.app.domain.model.Conversation?,
    extraMenu: List<Pair<String, () -> Unit>>,
    onExport: () -> Unit,
    onRpHub: () -> Unit,
    onBackup: () -> Unit,
    // 可选状态区：用量 / 插件顶栏徽标（含动作）。为空时不渲染，菜单里不留空段。
    headerContent: (@Composable () -> Unit)? = null,
) {
    DropdownMenu(expanded, onDismiss) {
        if (headerContent != null) {
            MenuSection("状态")
            headerContent()
            HorizontalDivider(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                color = Palette.Line,
            )
        }
        MenuSection("对话")
        if (conv != null) MenuEntry("导出本对话", onExport)
        HorizontalDivider(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
            color = Palette.Line,
        )
        MenuSection("RP")
        MenuEntry("RP 面板", onRpHub)
        HorizontalDivider(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
            color = Palette.Line,
        )
        MenuSection("其他")
        MenuEntry("数据与备份", onBackup)
        extraMenu.forEach { (label, act) -> MenuEntry(label) { onDismiss(); act() } }
    }
}