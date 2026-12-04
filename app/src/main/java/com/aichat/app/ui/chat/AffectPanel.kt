package com.aichat.app.ui.chat

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.shape.RoundedCornerShape
import com.aichat.app.ui.theme.Palette
import com.aichat.app.domain.model.Conversation
import com.aichat.app.domain.model.Role
import com.aichat.app.plugins.affect.Affect
import com.aichat.app.plugins.js.JObj
import com.aichat.app.plugins.js.Js
import com.aichat.app.plugins.js.jobj

/**
 * 好感度 / 心情面板。
 *
 * 旧版有这块（当前心情与关系、好感走势、漏标率、护栏命中），原生此前只有顶栏一枚徽章。
 * 统计口径全部走 [Affect] 里刚补的 `series` / `missingStats` / `guardStats`，与 JS 一致。
 */
/** 好感度对话框薄壳：AlertDialog 外壳 + 标题 + 关闭；正文在 [AffectPanelContent]（Hub 的「好感度」Tab 复用）。 */
@Composable
fun AffectPanelDialog(conv: Conversation, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.testTag("affect-close")) { Text("关闭") }
        },
        title = { Text("角色数值") },
        text = {
            AffectPanelContent(conv = conv)
        },
    )
}

/** 对话框 text 槽内容（纯展示，无状态），参数与原对话框一致（去掉只在关闭按钮上用到的 onDismiss）。 */
@Composable
internal fun AffectPanelContent(
    conv: Conversation,
    showDiagnostics: Boolean = true,
    maxHeight: Dp = 460.dp,
) {
    val convJs = remember(conv) { toJs(conv) }

    val current = remember(convJs) { Affect.affectSnapshots(convJs, 1).lastOrNull() }
    val series = remember(convJs) { Affect.series(convJs, 30) }
    val missing = remember(convJs) { Affect.missingStats(convJs, Affect.MISS_WINDOW) }
    val guards = remember(convJs) { Affect.guardStats(convJs) }
    var diagnosticsExpanded by rememberSaveable(conv.id) { mutableStateOf(false) }

    val mood = (current?.get("mood") as? String)?.takeIf { it.isNotEmpty() && it != "null" } ?: "未记录"
    val aff = (current?.get("aff") as? Number)?.toDouble()?.takeIf { it.isFinite() }
    val relation = aff?.let { Affect.tierLabel(Affect.tier(it)) } ?: "未记录"
    val des = current?.get("desire")
    val cor = current?.get("corrupt")

    Column(
        Modifier.fillMaxWidth().heightIn(max = maxHeight).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("当前：$mood · $relation · 好感 ${aff?.let(Affect::affPct) ?: "未记录"}", style = MaterialTheme.typography.bodyMedium)
        StatRow("欲望", Affect.desireLabel(des), des, "affect-desire")
        StatRow("堕落值", Affect.corruptLabel(cor), cor, "affect-corrupt")
        if (current != null && des == null && cor == null) {
            Text(
                "欲望 / 堕落值由模型在 <state> 里报数（d/f）后才开始记录；未记录与真实的 0 分开显示。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (current == null) {
            Text(
                "还没有带 <state> 的回复。第一次聊完就会出现。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (series.isNotEmpty()) {
            Text("最近 ${series.size} 轮好感走势", style = MaterialTheme.typography.labelLarge)
            val line = MaterialTheme.colorScheme.primary
            val grid = MaterialTheme.colorScheme.outlineVariant
            val first = Affect.affPct(series.first())
            val last = Affect.affPct(series.last())
            val trend = when { last > first -> "上升"; last < first -> "下降"; else -> "持平" }
            Canvas(Modifier.fillMaxWidth().height(72.dp).testTag("affect-spark")
                .semantics { contentDescription = "好感走势，${series.size} 个样本，起点 $first，当前 $last，$trend" }) {
                fun y(v: Double) = size.height - 4f - (v.coerceIn(0.0, 1.0).toFloat() * (size.height - 8f))
                // 基准线（BASE_AFF = 0.30）
                val by = y(Affect.BASE_AFF)
                drawLine(grid, Offset(0f, by), Offset(size.width, by), strokeWidth = 1f)
                var prev: Offset? = null
                series.forEachIndexed { i, v ->
                    val x = if (series.size == 1) size.width - 4f else 2f + i * (size.width - 4f) / (series.size - 1)
                    val p = Offset(x, y(v))
                    prev?.let { drawLine(line, it, p, strokeWidth = 3f) } ?: drawCircle(line, radius = 4f, center = p)
                    prev = p
                }
            }
            Text("起点 $first · 当前 $last · $trend", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        if (showDiagnostics) {
        TextButton(onClick = { diagnosticsExpanded = !diagnosticsExpanded }) {
            Text(if (diagnosticsExpanded) "收起诊断详情  ▴" else "诊断详情  ▾")
        }
        if (diagnosticsExpanded) {
        val missTotal = (missing["total"] as? Number)?.toInt() ?: 0
        val missCount = (missing["missing"] as? Number)?.toInt() ?: 0
        Text(
            "漏标：最近 $missTotal 轮里 $missCount 轮没有 <state>",
            style = MaterialTheme.typography.bodySmall,
            color = if (Affect.shouldDemoState(convJs)) MaterialTheme.colorScheme.error
            else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (Affect.shouldDemoState(convJs)) {
            Text(
                "漏标偏多，下一轮请求会拿存盘的好感值给历史助手消息补出 <state> 示范（至多 ${Affect.DEMO_K} 条，不写入历史）。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        val softCount = (guards["softCount"] as? Number)?.toInt() ?: 0
        val hardCount = (guards["hardCount"] as? Number)?.toInt() ?: 0
        Text(
            if (softCount + hardCount == 0) "护栏：这段时间没有触发"
            else "护栏：强制 $hardCount 次 · 软提醒 $softCount 次",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        (guards["all"] as? Map<*, *>)?.let { all ->
            if (all.isNotEmpty()) {
                Text(
                    all.entries.joinToString("、") { (k, v) -> "$k×${(v as? Number)?.toInt() ?: 0}" },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        }
        }
    }
}

/** 单个数值维度行：名称 + 档位标签 + 进度条 + 0-100 数值。 */
@Composable
private fun StatRow(label: String, tier: String, v: Any?, tag: String) {
    val raw = (v as? Number)?.toDouble()?.takeIf { it.isFinite() }
    val pct = raw?.let { if (label == "欲望") Affect.desirePct(it) else Affect.corruptPct(it) }
    Row(
        Modifier.fillMaxWidth().testTag(tag),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
        Text(
            if (pct == null) "未记录" else tier,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (pct != null) LinearProgressIndicator(
            progress = { (pct / 100f).coerceIn(0f, 1f) },
            modifier = Modifier.weight(1f).height(8.dp),
        ) else Box(Modifier.weight(1f).height(8.dp).clip(RoundedCornerShape(4.dp)).background(Palette.Surface3))
        Text(pct?.toString() ?: "未记录", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/**
 * 把对话摊成 JS 语义的 map（Affect 的统计函数按 JS 形状读 `messages[].affect`）。
 *
 * `affect` 存在消息的 extras 里（`extras["affect"]`），`affectInj` 同理。
 */
internal fun toJs(conv: Conversation): JObj {
    val msgs = conv.messages.map { m ->
        jobj(
            "id" to m.id,
            "role" to m.role.wire,
            "content" to m.content,
            "affect" to (m.extras["affect"]?.let { Js.fromJson(it) }),
            "affectInj" to (m.extras["affectInj"]?.let { Js.fromJson(it) }),
        )
    }
    return jobj(
        "id" to conv.id,
        "messages" to msgs,
        "affectMode" to (conv.extras["affectMode"]?.let { Js.fromJson(it) }),
        "affectClock" to (conv.extras["affectClock"]?.let { Js.fromJson(it) }),
        "personaName" to conv.personaName,
    )
}

/** 供测试用：角色是否 assistant（避免测试里写错字符串）。 */
internal fun isAssistant(role: Role): Boolean = role == Role.ASSISTANT
