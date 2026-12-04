package com.aichat.app.ui.chat

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aichat.app.domain.cost.UsageReport
import com.aichat.app.domain.model.AppSettings
import com.aichat.app.domain.model.Conversation
import com.aichat.app.ui.common.LocalUiDeps
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * 聊天页挂载点（给 B / C）：
 *  - [usage]：顶栏费用 / 用量浮层（B 的 ui/usage 注册；参数 = 当前对话、设置）。未注册时用 [DefaultUsageChip]（只汇总本对话 token）。
 *  - [headerExtras]：顶栏下方一行（C 的 RP 状态条 / headerBadges 等）。
 */
/**
 * RP 相关的 UI 钩子（C 的 rpcache 注册；未注册时 A 只做通用逻辑）。均返回改写后的对话，A 随后保存。
 * 对应 app.js：RPCache.markHistoryCause（改较早历史前）、RPCache.explicitBaseUpdate（改系统提示词）、RPCache.setLore（助手卡世界书）。
 */
interface RpUiHooks {
    /** kind：version | regen | branch | delete */
    fun markHistoryCause(conv: Conversation, kind: String, now: Long): Conversation = conv
    fun systemPromptChanged(conv: Conversation, before: String, after: String, cause: kotlinx.serialization.json.JsonObject, now: Long): Conversation = conv
    fun setLore(conv: Conversation, loreText: String): Conversation = conv
}

object ChatMounts {
    var rp: RpUiHooks? = null
    var usage: (@Composable (Conversation?, AppSettings) -> Unit)? = null
    var headerExtras: (@Composable (Conversation?, AppSettings) -> Unit)? = null
}

@Composable
fun DefaultUsageChip(conv: Conversation?, settings: AppSettings) {
    if (conv == null || !settings.showTopCost) return
    val us = remember(conv.messages) { conv.messages.mapNotNull { it.usage } }
    if (us.isEmpty()) return
    val inT = us.sumOf { it.prompt ?: 0 }; val outT = us.sumOf { it.completion ?: 0 }; val hit = us.sumOf { it.hit ?: 0 }

    // 价目在 usage-stats-meta.json 里；拿不到就只显示 token（不要瞎猜价格）
    val deps = LocalUiDeps.current
    val repo = deps.usage
    var prices by remember(repo) { mutableStateOf<JsonObject?>(null) }
    var priceMode by remember(repo) { mutableStateOf("auto") }
    var calib by remember(repo) { mutableStateOf<JsonObject?>(null) }
    LaunchedEffect(repo) {
        if (repo == null) return@LaunchedEffect
        val meta = runCatching { repo.meta() }.getOrNull() ?: return@LaunchedEffect
        prices = UsageReport.pricesOf(meta)
        priceMode = UsageReport.priceModeOf(meta)
        calib = UsageReport.calibOf(meta)
    }

    val totals = remember(conv.messages, prices, priceMode, calib) {
        conv.messages.fold(UsageReport.Totals()) { acc, m ->
            val u = m.usage ?: return@fold acc
            // 每条消息用的模型优先取一等字段；旧数据在 extras.model，再否则跟随对话当前模型
            val model = m.model ?: (m.extras["model"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: conv.model
            acc + UsageReport.ofMessage(u, model, m.createdAt, prices, priceMode, calib)
        }
    }
    val hasCost = totals.pricedRequests > 0 && prices != null

    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true }, modifier = Modifier.testTag("usage-chip")) {
            Text(if (hasCost) money(totals.cost) else "${compact(inT + outT)} Token", fontSize = 12.sp)
        }
        DropdownMenu(open, { open = false }) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text("本对话用量", style = MaterialTheme.typography.labelLarge)
                Text("输入 $inT · 输出 $outT", style = MaterialTheme.typography.bodySmall)
                if (hit > 0) Text("缓存命中 $hit（${hit * 100 / maxOf(1, inT)}%）", style = MaterialTheme.typography.bodySmall)
                if (hasCost) {
                    Text(money(totals.cost), style = MaterialTheme.typography.titleMedium)
                    Text(
                        "按价目表实时计算" + if (priceMode == "auto") "（auto：非高峰时段走折扣价）" else "",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Text(
                        "没有价目表，只显示 token；可在用量统计页查看历史",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/** 金额：小于 1 分钱用 4 位小数，否则 2 位（与用量页同一口径） */
internal fun money(v: Double): String = when {
    v <= 0.0 -> "$0"
    v < 0.01 -> String.format("$%.4f", v)
    v < 1 -> String.format("$%.3f", v)
    else -> String.format("$%.2f", v)
}

private fun compact(n: Long) = when { n >= 1_000_000 -> String.format("%.1fM", n / 1e6); n >= 1000 -> String.format("%.1fk", n / 1e3); else -> "$n" }
