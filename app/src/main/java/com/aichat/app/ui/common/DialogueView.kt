package com.aichat.app.ui.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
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
 *   台词  淡色底 + 2dp 实线 + 名字 + 17sp 高对比正文
 *          —— 一条消息里唯一有底、有竖线、有角色身份的内容
 *          —— 解析不出说话人时退到主题色（primary），分层依然成立
 *   动作  无底色、无竖线，衬线斜体 + 缩进
 *          —— 像舞台指示，靠缩进退后，不再靠一根线抢视线
 *   内心  无底色，主题色斜体 + 虚线，括号保留
 *          —— 借括号与虚线表明"这是谁在想"，不抢台词的存在感
 *   旁白  无底色，衬线常规体、齐左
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
    rpMode: Boolean = false,
    bufferedPrefixLength: Int? = null,
) {
    // 解析异常（极端输入）时退回整段旁白，不让一条消息拖垮列表
    val parts = remember(text, defaultSpeaker, rpMode) {
        runCatching { Dialogue.parts(text, DialogueContext(rpMode, defaultSpeaker)) }
            .getOrElse { listOf(DlgPart.Narration(text)) }
    }
    val fallback = defaultSpeaker.orEmpty()
    // RP 模式下说话人归属由 Dialogue.parts 负责：null 表示"未识别的多人台词"，
    // 必须一路保持为空串（SpeechCard 会退到主题色匿名样式），不能再被默认说话人顶替；
    // 传统模式沿用默认说话人兜底。Inner 的兜底行为两种模式都不变。
    val speechFallback = if (rpMode) "" else fallback
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(DlgGap)) {
        val placements = if (bufferedPrefixLength == null) null else remember(text, parts) {
            placeDialogueParts(text, parts)
        }
        parts.forEachIndexed { index, part ->
            val placement = placements?.get(index)
            val prefix = bufferedPrefixLength ?: text.length
            val visible = placement?.let {
                if (prefix >= text.length) Int.MAX_VALUE else (prefix - it.start).coerceAtLeast(0)
            }
            val hidden = placement != null && prefix < text.length &&
                prefix < if (part is DlgPart.Block) placement.end else placement.start + 1
            val visibility = if (!hidden) Modifier else Modifier.alpha(0f)
                .clearAndSetSemantics { }
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
                    }
                }
            Box(visibility) {
                DlgPartView(part, speechFallback, fallback, onCopy, visible)
            }
        }
    }
}

@Composable
private fun DlgPartView(
    p: DlgPart,
    speechFallback: String,
    innerFallback: String,
    onCopy: (String) -> Unit,
    rawVisible: Int?,
) {
    val base = MaterialTheme.typography.bodyLarge
    when (p) {
        is DlgPart.Block -> MarkdownBlock(p.block, onCopy)
        is DlgPart.Speech -> SpeechCard(p.speaker ?: speechFallback, p.text, base, rawVisible)
        is DlgPart.Action -> ActionLine(p.text, base, rawVisible)
        is DlgPart.Inner -> InnerLine(p.text, p.speaker ?: innerFallback, base, rawVisible)
        is DlgPart.Narration -> NarrationLine(p.text, base, rawVisible)
    }
}

/**
 * 一个角色 + 一句台词 = 一张卡片。
 *
 * 名字、首字徽记和台词放在同一个容器里，避免名字悬在气泡外、再靠一根细线
 * 强行关联。卡片本身是台词唯一的底色，因此也不需要外层助手气泡再来框一次。
 *
 * 淡底 + 2dp 实线是台词的固定签名：即使没解析出说话人，也仍要一眼看出
 * "这是被说出来的话"，此时退到主题色（primary），不留下一条没有主人的线。
 */
@Composable
private fun SpeechCard(speaker: String, text: String, base: TextStyle, rawVisible: Int?) {
    val name = speaker.trim()
    val skin = remember(name) { Speakers.skin(name) }
    val accent = if (name.isEmpty()) MaterialTheme.colorScheme.primary else skin.color
    val codeBg = MaterialTheme.colorScheme.surfaceVariant
    val linkColor = MaterialTheme.colorScheme.primary
    val spoken = remember(text, codeBg, linkColor) { quoted(text, codeBg, linkColor) }
    Column(
        Modifier.fillMaxWidth().widthIn(max = 720.dp)
            .drawBehind {
                // 先铺一层很淡的角色色底，再压上 2dp 实线：台词始终是有实体的一块
                drawRect(accent.copy(alpha = 0.06f))
                drawLine(accent, Offset(1.dp.toPx(), 0f), Offset(1.dp.toPx(), size.height), 2.dp.toPx())
            }
            .padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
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
        val (rendered, semantics) = bufferDialogueText(spoken, text, rawVisible, Palette.Fg)
        Text(
            rendered,
            modifier = semantics,
            style = base.copy(
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.Medium,
                fontSize = 17.sp,
                lineHeight = 28.sp,
            ),
            color = Palette.Fg,
        )
    }
}

/**
 * 动作 / 舞台指示：缩进 + 衬线斜体，不再画竖线。
 * 它只在描述发生了什么，不参与「谁在说话」的颜色编码；靠缩进退后一格，
 * 避免和台词那条实线互相争抢"这里有内容"的信号。
 */
@Composable
private fun ActionLine(text: String, base: TextStyle, rawVisible: Int?) {
    val codeBg = MaterialTheme.colorScheme.surfaceVariant
    val linkColor = MaterialTheme.colorScheme.primary
    val annotated = remember(text, codeBg, linkColor) { toAnnotated(Markdown.inline(text), codeBg, linkColor) }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 4.dp, top = 1.dp, bottom = 1.dp),
    ) {
        val (rendered, semantics) = bufferDialogueText(annotated, text, rawVisible, Palette.Fg2.copy(alpha = 0.88f))
        Text(
            rendered,
            modifier = semantics,
            style = base.copy(
                fontFamily = FontFamily.Serif,
                fontStyle = FontStyle.Italic,
                fontSize = 16.sp,
                lineHeight = 26.sp,
                letterSpacing = 0.16.sp,
            ),
            color = Palette.Fg2.copy(alpha = 0.88f),
        )
    }
}

/**
 * 内心独白：主题色斜体 + 细虚线，先与台词区分开，再读到括号。
 * 虚线与括号是"不是正说话"的两层提示，取主题色的淡化色而不是硬编码琥珀，
 * 换主题时不会和整体配色脱节；虚线仍带角色色，保留"这是谁在想"。
 */
@Composable
private fun InnerLine(text: String, speaker: String, base: TextStyle, rawVisible: Int?) {
    val skin = remember(speaker) { Speakers.skin(speaker) }
    val tint = MaterialTheme.colorScheme.tertiary
    val codeBg = MaterialTheme.colorScheme.surfaceVariant
    val linkColor = MaterialTheme.colorScheme.primary
    val annotated = remember(text, tint, codeBg, linkColor) {
        buildAnnotatedString {
            val mark = SpanStyle(color = tint, fontStyle = FontStyle.Italic)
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
        val (rendered, semantics) = bufferDialogueText(annotated, text, rawVisible, tint, surrounded = true)
        Text(
            rendered,
            modifier = semantics,
            style = base.copy(
                fontFamily = FontFamily.Serif,
                fontStyle = FontStyle.Italic,
                fontSize = 15.sp,
                lineHeight = 25.sp,
                letterSpacing = 0.14.sp,
            ),
            color = tint,
        )
    }
}

/** 旁白：无底色、无角色色，齐左排，靠衬线字体回到「小说正文」。 */
@Composable
private fun NarrationLine(text: String, base: TextStyle, rawVisible: Int?) {
    val codeBg = MaterialTheme.colorScheme.surfaceVariant
    val linkColor = MaterialTheme.colorScheme.primary
    val annotated = remember(text, codeBg, linkColor) { toAnnotated(Markdown.inline(text), codeBg, linkColor) }
    val (rendered, semantics) = bufferDialogueText(annotated, text, rawVisible, Palette.Fg2.copy(alpha = 0.92f))
    Text(
        rendered,
        modifier = semantics,
        style = base.copy(
            fontFamily = FontFamily.Serif,
            fontWeight = FontWeight.Normal,
            fontSize = 16.sp,
            lineHeight = 26.sp,
        ),
        color = Palette.Fg2.copy(alpha = 0.92f),
    )
}

/** 台词正文：行内 Markdown 照常生效。 */
private fun quoted(text: String, codeBg: Color, linkColor: Color): AnnotatedString = buildAnnotatedString {
    append(toAnnotated(Markdown.inline(text), codeBg, linkColor))
}
