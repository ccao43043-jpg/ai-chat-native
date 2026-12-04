package com.aichat.app.ui.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aichat.app.ui.theme.Palette
import com.aichat.app.ui.theme.Speakers

/*
 * 对话式渲染：把同一条 RP 回复变成一张可扫读的「剧本卡片」。
 *
 * 视觉层级只有一句话：台词是有色的实体，其余三类都是它的注脚。
 *
 *   台词  角色色卡片 + 首字徽记 + 名字 + 16sp 无衬线正文
 *          —— 一条消息里唯一有底、有名、有角色身份的内容
 *   动作  无底色，衬线斜体 + 中性细竖线
 *          —— 像舞台指示，清楚但主动退后
 *   内心  无底色，角色色斜体 + 虚线
 *          —— 借角色色表明"这是谁在想"，不抢台词的存在感
 *   旁白  无底色，衬线常规体 + 更松的行距
 *          —— 场景文字，回到小说正文的节奏
 *
 * 旧版在每个角色的小气泡外再套一个大助手气泡，盒中盒让层级互相打架；
 * 现在对白消息不再画外层容器，角色卡片直接落在消息流里。这样视觉分组由
 * "谁在说话"承担，而不是再由一个巨大的灰色盒子重复一次。
 *
 * 每个角色的色相仍由 Speakers.skin(name) 稳定生成，跨消息、跨会话不变；
 * 底色浓淡只做轻微变化，形状和排版语言保持一致，避免上一版四种气泡像四套组件。
 */

/** 对话正文各块之间的距离。比普通 Markdown 更松，读起来像分镜而不是文档。 */
private val DlgGap = 11.dp

@Composable
fun DialogueBody(
    text: String,
    defaultSpeaker: String? = null,
    modifier: Modifier = Modifier,
    onCopy: (String) -> Unit = {},
) {
    // 解析异常（极端输入）时退回整段旁白，不让一条消息拖垮列表
    val parts = remember(text, defaultSpeaker) {
        runCatching { Dialogue.parts(text, defaultSpeaker) }
            .getOrElse { listOf(DlgPart.Narration(text)) }
    }
    val fallback = defaultSpeaker.orEmpty()
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(DlgGap)) {
        parts.forEach { p -> DlgPartView(p, fallback, onCopy) }
    }
}

/**
 * 流式揭示：与 MarkdownReveal 完全相同的追赶策略（每帧补差额的 1/5，至少 1 字），
 * 只是把渲染目标换成对话分层。
 */
@Composable
fun DialogueReveal(
    text: String,
    defaultSpeaker: String? = null,
    modifier: Modifier = Modifier,
    onCopy: (String) -> Unit = {},
) {
    var shown by remember { mutableIntStateOf(text.length) }
    LaunchedEffect(text) {
        val target = text.length
        if (shown > target) shown = target      // 切消息 / 版本回退：直接对齐，不做倒放
        while (shown < target) {
            withFrameNanos { }
            val gap = target - shown
            shown = (shown + ((gap + 4) / 5).coerceAtLeast(1)).coerceAtMost(target)
        }
    }
    DialogueBody(if (shown >= text.length) text else text.substring(0, shown), defaultSpeaker, modifier, onCopy)
}

@Composable
private fun DlgPartView(p: DlgPart, fallback: String, onCopy: (String) -> Unit) {
    val base = MaterialTheme.typography.bodyLarge
    when (p) {
        is DlgPart.Block -> MarkdownBlock(p.block, onCopy)
        is DlgPart.Speech -> SpeechCard(p.speaker ?: fallback, p.text, base)
        is DlgPart.Action -> ActionLine(p.text, base)
        is DlgPart.Inner -> InnerLine(p.text, p.speaker ?: fallback, base)
        is DlgPart.Narration -> NarrationLine(p.text, base)
    }
}

/**
 * 一个角色 + 一句台词 = 一张卡片。
 *
 * 名字、首字徽记和台词放在同一个容器里，避免名字悬在气泡外、再靠一根细线
 * 强行关联。卡片本身是台词唯一的底色，因此也不需要外层助手气泡再来框一次。
 */
@Composable
private fun SpeechCard(speaker: String, text: String, base: TextStyle) {
    val name = speaker.trim()
    val skin = remember(name) { Speakers.skin(name) }
    val codeBg = MaterialTheme.colorScheme.surfaceVariant
    val linkColor = MaterialTheme.colorScheme.primary
    val spoken = remember(text, codeBg, linkColor) { quoted(text, codeBg, linkColor) }
    Column(
        Modifier.fillMaxWidth().widthIn(max = 720.dp)
            .then(if (name.isNotEmpty()) Modifier.drawBehind {
                drawLine(skin.color, Offset(1.dp.toPx(), 0f), Offset(1.dp.toPx(), size.height), 2.dp.toPx())
            } else Modifier)
            .padding(start = if (name.isNotEmpty()) 12.dp else 0.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
    ) {
        if (name.isNotEmpty()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    name,
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = skin.color.copy(alpha = 0.96f),
                )
            }
            Spacer(Modifier.height(4.dp))
        }
        Text(
            spoken,
            style = base.copy(fontFamily = FontFamily.Serif, fontSize = 17.sp, lineHeight = 28.sp),
            color = Palette.Fg,
        )
    }
}

/**
 * 动作 / 舞台指示：中性细线 + 衬线斜体。
 * 它只在描述发生了什么，不参与「谁在说话」的颜色编码。
 */
@Composable
private fun ActionLine(text: String, base: TextStyle) {
    val codeBg = MaterialTheme.colorScheme.surfaceVariant
    val linkColor = MaterialTheme.colorScheme.primary
    val annotated = remember(text, codeBg, linkColor) { toAnnotated(Markdown.inline(text), codeBg, linkColor) }
    Row(
        Modifier
            .fillMaxWidth()
            .drawBehind {
                drawLine(
                    color = Palette.Line2,
                    start = Offset(1.dp.toPx(), 3.dp.toPx()),
                    end = Offset(1.dp.toPx(), size.height - 3.dp.toPx()),
                    strokeWidth = 1.5.dp.toPx(),
                )
            }
            .padding(start = 12.dp, top = 1.dp, bottom = 1.dp),
    ) {
        Text(
            annotated,
            style = base.copy(
                fontFamily = FontFamily.Serif,
                fontStyle = FontStyle.Italic,
                fontSize = 15.sp,
                lineHeight = 25.sp,
                letterSpacing = 0.16.sp,
            ),
            color = Palette.Fg2.copy(alpha = 0.88f),
        )
    }
}

/**
 * 内心独白：琥珀色斜体 + 细虚线，先与台词区分开，再读到括号。
 * 虚线是"不是正说话"的第二层提示，不会像另一颗气泡那样抢正文。
 */
@Composable
private fun InnerLine(text: String, speaker: String, base: TextStyle) {
    val skin = remember(speaker) { Speakers.skin(speaker) }
    val codeBg = MaterialTheme.colorScheme.surfaceVariant
    val linkColor = MaterialTheme.colorScheme.primary
    val annotated = remember(text, skin.color, codeBg, linkColor) {
        buildAnnotatedString {
            val mark = SpanStyle(color = Color(0xFFE4B96D), fontStyle = FontStyle.Italic)
            pushStyle(mark); append("（"); pop()
            append(toAnnotated(Markdown.inline(text), codeBg, linkColor))
            pushStyle(mark); append("）"); pop()
        }
    }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 4.dp)
            .drawBehind {
                drawLine(
                    color = skin.color.copy(alpha = 0.52f),
                    start = Offset(1.dp.toPx(), 2.dp.toPx()),
                    end = Offset(1.dp.toPx(), size.height - 2.dp.toPx()),
                    strokeWidth = 1.5.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 4.dp.toPx())),
                )
            }
            .padding(start = 12.dp, top = 1.dp, bottom = 1.dp),
    ) {
        Text(
            annotated,
            style = base.copy(
                fontFamily = FontFamily.Serif,
                fontStyle = FontStyle.Italic,
                fontSize = 15.sp,
                lineHeight = 25.sp,
                letterSpacing = 0.14.sp,
            ),
            color = Color(0xFFE4B96D),
        )
    }
}

/** 旁白：无底色、无角色色，靠衬线字体和更松的字距回到「小说正文」。 */
@Composable
private fun NarrationLine(text: String, base: TextStyle) {
    val codeBg = MaterialTheme.colorScheme.surfaceVariant
    val linkColor = MaterialTheme.colorScheme.primary
    val annotated = remember(text, codeBg, linkColor) { toAnnotated(Markdown.inline(text), codeBg, linkColor) }
    Text(
        annotated,
        style = base.copy(
            fontFamily = FontFamily.Serif,
            fontSize = 16.sp,
            lineHeight = 27.sp,
            letterSpacing = 0.24.sp,
        ),
        color = Palette.Fg2.copy(alpha = 0.92f),
        modifier = Modifier.padding(start = 2.dp, end = 2.dp),
    )
}

/** 台词正文：行内 Markdown 照常生效。 */
private fun quoted(text: String, codeBg: Color, linkColor: Color): AnnotatedString = buildAnnotatedString {
    append(toAnnotated(Markdown.inline(text), codeBg, linkColor))
}
