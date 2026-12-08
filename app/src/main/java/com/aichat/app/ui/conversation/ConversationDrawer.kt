package com.aichat.app.ui.conversation

import androidx.annotation.DrawableRes
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Create
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aichat.app.R
import com.aichat.app.domain.model.ConversationMeta
import com.aichat.app.ui.common.Pressable
import com.aichat.app.ui.common.pressScale
import com.aichat.app.ui.theme.Palette
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 抽屉底部各项的计数（旧版 v0.29 的「已启用 4」「8 助手 · 6 提示词」「10 个模板」）。
 * 全部可空：拿不到就不显示，不猜。
 */
data class DrawerSummary(
    val enabledPlugins: Int? = null,
    val personaCount: Int? = null,
    val promptCount: Int? = null,
    val templateCount: Int? = null,
    val worldCount: Int? = null,
    val hasBalanceKey: Boolean? = null,
)

/**
 * 对话抽屉：
 *   新建 → 搜索 → 历史会话（独立滚动）→ 固定底部导航
 *   （创作组 / 插件 / 用量 / 余额 / 设置）
 *
 * 历史列表单独滚动、底部导航固定，长历史也不会把设置和功能入口顶出屏幕；
 * 助手 / 世界 / 模板 / 生图收进默认折叠的「创作与资料」，窄屏也能看到第一条会话。
 * 测试依赖的 tag：drawer / drawer-new / drawer-search / drawer-creative /
 * drawer-personas / drawer-settings / conv-<id> / rename-field。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ConversationDrawer(
    index: List<ConversationMeta>,
    currentId: String?,
    onSelect: (String) -> Unit,
    onNew: () -> Unit,
    onRename: (String, String) -> Unit,
    onDelete: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onExport: ((String) -> Unit)? = null,
    onOpenPersonas: (() -> Unit)? = null,
    summary: DrawerSummary? = null,
    onOpenPlugins: (() -> Unit)? = null,
    onOpenWorlds: (() -> Unit)? = null,
    onOpenTemplates: (() -> Unit)? = null,
    onOpenUsage: (() -> Unit)? = null,
    onOpenBalance: (() -> Unit)? = null,
    onOpenImage: (() -> Unit)? = null,
) {
    var renaming by remember { mutableStateOf<ConversationMeta?>(null) }
    var deleting by remember { mutableStateOf<ConversationMeta?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    // 创作与资料（助手 / 世界 / 模板 / 生图）默认收起：这四项不常用，
    // 全展开会把历史会话挤到屏幕外，窄屏手机上连第一行都看不到。
    var creativeExpanded by rememberSaveable { mutableStateOf(false) }

    val shown = remember(index, query) {
        val q = query.trim()
        if (q.isEmpty()) index else index.filter {
            it.title.contains(q, ignoreCase = true) ||
                (it.model?.contains(q, ignoreCase = true) == true)
        }
    }

    ModalDrawerSheet(Modifier.testTag("drawer")) {
        Column(Modifier.fillMaxSize()) {
            // ── 新建 ──
            Surface(
                onClick = onNew,
                shape = RoundedCornerShape(14.dp),
                color = Palette.Accent,
                modifier = Modifier.fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 10.dp)
                    .height(42.dp).testTag("drawer-new"),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Filled.Add, null, Modifier.size(18.dp), tint = Palette.OnAccent)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "新对话", color = Palette.OnAccent, fontWeight = FontWeight.SemiBold,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }

            // ── 搜索（固定在历史列表上方） ──
            SearchRow(query) { query = it }

            Text(
                "历史会话",
                style = MaterialTheme.typography.titleSmall,
                color = Palette.Fg,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 6.dp),
            )

            // ── 历史会话：单独滚动，底部导航始终停在屏幕内 ──
            LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
                if (shown.isEmpty()) {
                    item {
                        Column(
                            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                if (query.isEmpty()) "还没有对话" else "没有匹配「$query」的对话",
                                style = MaterialTheme.typography.bodyMedium, color = Palette.Fg3,
                            )
                            if (query.isEmpty()) {
                                Spacer(Modifier.height(6.dp))
                                Text("点击上方「新对话」开始", style = MaterialTheme.typography.bodySmall, color = Palette.Fg3)
                            }
                        }
                    }
                } else {
                    items(shown, key = { it.id }) { m ->
                        ConvRow(
                            m, m.id == currentId,
                            onClick = { onSelect(m.id) },
                            onRename = { renaming = m },
                            onDelete = { deleting = m },
                            onExport = onExport?.let { f -> { f(m.id) } },
                        )
                    }
                }
                item { Spacer(Modifier.height(8.dp)) }
            }

            // ── 固定底部导航：不随历史列表滚走 ──
            HorizontalDivider(color = Palette.Line)
            CreativeGroup(creativeExpanded, { creativeExpanded = !creativeExpanded }) {
                onOpenImage?.let { f ->
                    DrawerEntry(R.drawable.ic_drawer_image, "生图", "drawer-image", f, trailing = "文字生成图片")
                }
                onOpenPersonas?.let { f ->
                    DrawerEntry(
                        R.drawable.ic_drawer_people, "助手", "drawer-personas", f,
                        trailing = summary?.let { s ->
                            listOfNotNull(
                                s.personaCount?.let { n -> "$n 助手" },
                                s.promptCount?.let { n -> "$n 常用语" },
                            ).joinToString(" · ").ifEmpty { null }
                        },
                    )
                }
                onOpenWorlds?.let { f ->
                    DrawerEntry(
                        R.drawable.ic_drawer_world, "世界", "drawer-worlds", f,
                        trailing = summary?.worldCount?.let { n -> "$n 个世界" } ?: "世界模板",
                    )
                }
                onOpenTemplates?.let { f ->
                    DrawerEntry(
                        R.drawable.ic_drawer_template, "切换对话指令", "drawer-templates", f,
                        trailing = summary?.templateCount?.let { n -> "$n 个指令" },
                    )
                }
            }
            onOpenPlugins?.let { f ->
                DrawerEntry(
                    R.drawable.ic_drawer_plugin, "插件", "drawer-plugins", f,
                    trailing = summary?.enabledPlugins?.let { n -> "已启用 $n" },
                )
            }
            onOpenUsage?.let { f ->
                DrawerEntry(R.drawable.ic_drawer_usage, "用量", "drawer-usage", f, trailing = "Token 统计")
            }
            onOpenBalance?.let { f ->
                DrawerEntry(
                    R.drawable.ic_drawer_wallet, "余额", "drawer-balance", f,
                    trailing = when (summary?.hasBalanceKey) {
                        true -> "查看余额"
                        false -> "未配置 Key"
                        null -> null
                    },
                )
            }

            // 设置固定在抽屉最底部
            HorizontalDivider(color = Palette.Line)
            DrawerEntry(Icons.Filled.Settings, "设置", "drawer-settings", onOpenSettings)
            Spacer(Modifier.height(8.dp).navigationBarsPadding())
        }
    }

    renaming?.let { m ->
        var t by rememberSaveable(m.id) { mutableStateOf(m.title) }
        AlertDialog(onDismissRequest = { renaming = null }, title = { Text("重命名对话") },
            text = { com.aichat.app.ui.common.SoftField(t, { t = it }, singleLine = true, modifier = Modifier.testTag("rename-field")) },
            confirmButton = { TextButton(onClick = { onRename(m.id, t); renaming = null }, enabled = t.isNotBlank()) { Text("确定") } },
            dismissButton = { TextButton(onClick = { renaming = null }) { Text("取消") } })
    }
    deleting?.let { m ->
        AlertDialog(onDismissRequest = { deleting = null }, title = { Text("删除对话？") },
            text = { Text("将删除「${m.title}」，不可恢复。") },
            confirmButton = { TextButton(onClick = { onDelete(m.id); deleting = null }) { Text("删除", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("取消") } })
    }
}

/**
 * 默认折叠的「创作与资料」分组（生图 / 助手 / 世界 / 指令）。
 * 只有展开时才组合子项；展开后的内容限制在有界高度内并可滚动，
 * 避免键盘弹出或窄屏时把搜索框和固定底部的设置顶出屏幕。
 */
@Composable
private fun CreativeGroup(
    expanded: Boolean,
    onToggle: () -> Unit,
    content: @Composable () -> Unit,
) {
    val src = remember { MutableInteractionSource() }
    Row(
        Modifier.fillMaxWidth().height(42.dp)
            .pressScale(src)
            .clickable(
                interactionSource = src,
                indication = LocalIndication.current,
                role = Role.Button,
                onClick = onToggle,
            )
            .semantics { stateDescription = if (expanded) "已展开" else "已收起" }
            .testTag("drawer-creative")
            .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "创作与资料",
            style = MaterialTheme.typography.bodyMedium,
            color = Palette.Fg,
            modifier = Modifier.weight(1f),
        )
        Icon(
            if (expanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
            contentDescription = if (expanded) "收起创作与资料" else "展开创作与资料",
            modifier = Modifier.size(20.dp),
            tint = Palette.Fg3,
        )
    }
    if (expanded) {
        Column(
            Modifier.fillMaxWidth()
                .heightIn(max = 220.dp)
                .verticalScroll(rememberScrollState()),
        ) {
            content()
        }
    }
}

@Composable
private fun DrawerSection(title: String) {
    Text(
        title,
        style = MaterialTheme.typography.labelMedium,
        color = Palette.Fg3,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 4.dp),
    )
}

/** 搜索框：灰色圆角，图标 + 占位 */
@Composable
private fun SearchRow(query: String, onQuery: (String) -> Unit) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = Palette.Surface2,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(44.dp).testTag("drawer-search"),
    ) {
        Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Search, "搜索对话", Modifier.size(18.dp), tint = Palette.Fg3)
            Spacer(Modifier.width(8.dp))
            Box(Modifier.weight(1f)) {
                if (query.isEmpty()) {
                    Text("搜索对话", style = MaterialTheme.typography.bodyMedium, color = Palette.Fg3)
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQuery,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = Palette.Fg),
                    cursorBrush = SolidColor(Palette.Accent),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ConvRow(
    m: ConversationMeta,
    selected: Boolean,
    onClick: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    onExport: (() -> Unit)? = null,
) {
    var menu by remember { mutableStateOf(false) }
    val src = remember { MutableInteractionSource() }
    // 局部变量必须和参数 `selected` 区分：semantics lambda 的接收者
    // SemanticsPropertyReceiver 自己也有 selected 属性，写 `selected = selected`
    // 右边会解析到接收者上，变成自己赋给自己。
    val isSel = selected
    Surface(
        color = Color.Transparent,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp)
            .pressScale(src)
            .combinedClickable(
                interactionSource = src,
                indication = LocalIndication.current,
                onClick = onClick,
                onLongClick = { menu = true },
                role = Role.Button,
            )
            // 读屏要能听出「这是当前打开的对话」：原来选中态只体现在
            // 字色 Fg vs Fg2 和字重上，视觉之外完全没有信息。
            // combinedClickable 没有 selected 参数，所以单独挂 semantics。
            .semantics(mergeDescendants = true) { this.selected = isSel }
            .testTag("conv-${m.id}"),
    ) {
        Row(
            // 行高 7+7+内容 → 至少 48dp：原来两行文字约 46dp、单行只有 32dp，
            // 单行标题的会话在列表里很难点中。
            Modifier.heightIn(min = 48.dp).padding(start = 12.dp, end = 4.dp, top = 7.dp, bottom = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    (m.personaEmoji?.let { "$it " } ?: "") + m.title,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (selected) Palette.Fg else Palette.Fg2,
                    fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                )
                val sub = listOf(m.model, formatTime(m.updatedAt)).filter { !it.isNullOrEmpty() }.joinToString(" · ")
                if (sub.isNotEmpty()) {
                    Text(sub, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall, color = Palette.Fg3)
                }
            }
            Box {
                // 44dp 命中区（原 36dp）：这个按钮紧贴行右缘，36dp 时手指
                // 很容易滑到行本身上，变成「打开对话」而不是「打开菜单」。
                IconButton(onClick = { menu = true }, modifier = Modifier.size(44.dp)) {
                    Icon(Icons.Filled.MoreVert, "更多操作", Modifier.size(18.dp), tint = Palette.Fg3)
                }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem(text = { Text("重命名") }, onClick = { menu = false; onRename() })
                    if (onExport != null) DropdownMenuItem(text = { Text("导出") }, onClick = { menu = false; onExport() })
                    DropdownMenuItem(text = { Text("删除", color = MaterialTheme.colorScheme.error) }, onClick = { menu = false; onDelete() })
                }
            }
        }
    }
}

/** 功能行：图标 + 文案 + 右侧计数（不带箭头，和 Kimi 一致） */
@Composable
private fun DrawerEntry(
    @DrawableRes icon: Int,
    label: String,
    tag: String,
    onClick: () -> Unit,
    trailing: String? = null,
) {
    Pressable(onClick = onClick, modifier = Modifier.fillMaxWidth().height(42.dp).testTag(tag)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(painterResource(icon), null, Modifier.size(18.dp), tint = Palette.Fg2)
            Spacer(Modifier.width(14.dp))
            Text(label, style = MaterialTheme.typography.bodyMedium, color = Palette.Fg, modifier = Modifier.weight(1f))
            if (trailing != null) {
                Text(trailing, style = MaterialTheme.typography.bodySmall, color = Palette.Fg3, fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun DrawerEntry(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tag: String,
    onClick: () -> Unit,
    trailing: String? = null,
) {
    Pressable(onClick = onClick, modifier = Modifier.fillMaxWidth().height(42.dp).testTag(tag)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, null, Modifier.size(18.dp), tint = Palette.Fg2)
            Spacer(Modifier.width(14.dp))
            Text(label, style = MaterialTheme.typography.bodyMedium, color = Palette.Fg, modifier = Modifier.weight(1f))
            if (trailing != null) {
                Text(trailing, style = MaterialTheme.typography.bodySmall, color = Palette.Fg3, fontSize = 12.sp)
            }
        }
    }
}

/**
 * 今天显示 HH:mm，今年显示 M/d，否则 yyyy/M/d。
 *
 * 原来每次调用都 new 四个 [SimpleDateFormat]。这个函数在 LazyColumn 的
 * item 里被逐行调用，抽屉一滚就是几十次 —— 而 SimpleDateFormat 的构造要解析
 * pattern、查 Locale、建 Calendar 和 DecimalFormat，是这条路径上最贵的分配。
 * 改成 ThreadLocal 缓存后，每线程只构造一次，滚动时零分配。
 *
 * 用 ThreadLocal 而不是普通 val：SimpleDateFormat 不是线程安全的，
 * 而 Compose 的重组/预组合可能落在不同线程上。
 */
/**
 * 按 pattern 取一个线程私用的 SimpleDateFormat。
 *
 * 返回类型显式写成非空 `SimpleDateFormat`：ThreadLocal.get() 在 Kotlin 里是
 * 平台类型（SimpleDateFormat!），不写的话每次 .format() 都会报
 * 「Only safe (?.) or non-null asserted (!!.) calls are allowed」。
 * initialValue() 恒返回非空，所以这个声明是成立的。
 */
private fun fmt(pattern: String): ThreadLocal<SimpleDateFormat> = object : ThreadLocal<SimpleDateFormat>() {
    override fun initialValue(): SimpleDateFormat = SimpleDateFormat(pattern, Locale.ROOT)
}

private val fmtDay = fmt("yyyyMMdd")
private val fmtYear = fmt("yyyy")
private val fmtTime = fmt("HH:mm")
private val fmtMonthDay = fmt("M/d")
private val fmtFull = fmt("yyyy/M/d")

private fun ThreadLocal<SimpleDateFormat>.fmtOf(d: Date): String = get()!!.format(d)

fun formatTime(ms: Long, nowMs: Long = System.currentTimeMillis()): String {
    if (ms <= 0) return ""
    val d = Date(ms); val n = Date(nowMs)
    return when {
        fmtDay.fmtOf(d) == fmtDay.fmtOf(n) -> fmtTime.fmtOf(d)
        fmtYear.fmtOf(d) == fmtYear.fmtOf(n) -> fmtMonthDay.fmtOf(d)
        else -> fmtFull.fmtOf(d)
    }
}
