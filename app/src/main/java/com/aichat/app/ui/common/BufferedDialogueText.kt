package com.aichat.app.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.style.TextDecoration

internal data class DialoguePlacement(val start: Int, val end: Int)

internal fun bufferedDialogueWindow(text: String, visible: Int): String {
    // The newest row is bottom-aligned. Reserving a long burst at once can push the first
    // readable line above the viewport, so extend the layout in windows ahead of the cursor.
    val section = 64
    var end = minOf(text.length, (visible / section + 2) * section)
    var breaks = 0
    for (index in visible until end) {
        if (text[index] == '\n' && ++breaks == 4) {
            end = index
            break
        }
    }
    if (end < text.length && text[end].isLowSurrogate()) end--
    return text.substring(0, end)
}

internal fun placeDialogueParts(source: String, parts: List<DlgPart>): List<DialoguePlacement> {
    var cursor = 0
    return parts.map { part ->
        val fragments = when (part) {
            is DlgPart.Speech -> listOf(part.text)
            is DlgPart.Action -> listOf(part.text)
            is DlgPart.Inner -> listOf(part.text)
            is DlgPart.Narration -> listOf(part.text)
            is DlgPart.Block -> blockFragments(part.block)
        }

        // A speaker label can contain the same text as the start of its dialogue.
        val speaker = (part as? DlgPart.Speech)?.speaker
        val label = speaker?.let {
            Regex("""\s*(?:「|『|“|"|\*)?(?:【${Regex.escape(it)}】|${Regex.escape(it)})\s*[:：]""")
                .matchAt(source, cursor)?.value
        }
        if (label != null) cursor += label.length

        var start: Int? = null
        for (fragment in fragments) {
            if (fragment.isEmpty()) continue
            val found = source.indexOf(fragment, startIndex = cursor)
            if (found >= 0) {
                if (start == null) start = found
                cursor = found + fragment.length
            }
        }
        // Unmappable normalized content is held until all received text has been revealed.
        if (start == null) DialoguePlacement(source.length, source.length)
        else DialoguePlacement(start, cursor)
    }
}

private fun blockFragments(block: MdBlock): List<String> = when (block) {
    is MdBlock.Code -> block.code.lines()
    is MdBlock.Heading -> listOf(block.text)
    is MdBlock.Paragraph -> block.text.lines()
    is MdBlock.Quote -> block.blocks.flatMap(::blockFragments)
    is MdBlock.ListBlock -> block.items.map { it.text }
    is MdBlock.Table -> block.header + block.rows.flatten()
    MdBlock.Rule -> emptyList()
}

/**
 * Paint only the displayed prefix while passing the complete text and its metric styles to Text.
 * The accessible value follows the visible content, and links are restored after the block settles.
 */
@Composable
internal fun bufferDialogueText(
    full: AnnotatedString,
    body: String,
    rawVisible: Int?,
    color: Color,
    surrounded: Boolean = false,
): Pair<AnnotatedString, Modifier> {
    if (rawVisible == null) {
        return fadeRevealedSuffix(full, color) to Modifier
    }
    val end = remember(full.text, body, rawVisible, surrounded) {
        when {
            rawVisible >= body.length -> full.length
            rawVisible == 0 -> 0
            else -> {
                val rendered = Markdown.inline(body.take(rawVisible)).joinToString("") { it.text }
                val displayBody = if (surrounded) full.text.drop(1).dropLast(1) else full.text
                var prefix = displayBody.commonPrefixWith(rendered).length
                if (prefix > 0 && displayBody[prefix - 1].isHighSurrogate()) prefix--
                if (surrounded && prefix > 0) prefix + 1 else prefix
            }
        }
    }
    val inactiveLinks = remember(full) {
        AnnotatedString.Builder(full.text).apply {
            full.spanStyles.forEach { addStyle(it.item, it.start, it.end) }
            full.getLinkAnnotations(0, full.length).forEach { link ->
                link.item.styles?.style?.let { addStyle(it, link.start, link.end) }
            }
        }.toAnnotatedString()
    }
    val visible = inactiveLinks.subSequence(0, end)
    val faded = fadeRevealedSuffix(visible, color)
    val reserved = AnnotatedString.Builder(inactiveLinks).apply {
        faded.spanStyles.forEach { addStyle(it.item, it.start, it.end) }
        if (end < full.length) addStyle(
            SpanStyle(color = Color.Transparent, background = Color.Transparent, textDecoration = TextDecoration.None),
            end,
            full.length,
        )
    }.toAnnotatedString()
    val semantics = Modifier.clearAndSetSemantics {
        if (visible.isNotEmpty()) this.text = visible
    }
    return reserved to semantics
}
