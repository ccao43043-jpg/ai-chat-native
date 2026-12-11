package com.aichat.app.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import kotlinx.coroutines.flow.first

internal val LocalStreamingTextFade = compositionLocalOf { false }

private data class FadingRange(val start: Int, val end: Int, val appearedAt: Long)
private data class FadeFrame(val text: String, val ranges: List<FadingRange> = emptyList(), val now: Long = 0)

private const val START_ALPHA = .25f

/** Keeps the old prefix opaque while independently settling each newly rendered suffix. */
@Composable
internal fun fadeRevealedSuffix(text: AnnotatedString, color: Color): AnnotatedString {
    val enabled = LocalStreamingTextFade.current
    var frame by remember { mutableStateOf(FadeFrame(if (enabled) "" else text.text)) }
    if (!enabled) {
        SideEffect { if (frame.text != text.text || frame.ranges.isNotEmpty()) frame = FadeFrame(text.text) }
        return text
    }

    val latest by rememberUpdatedState(text.text)
    var duration by remember { mutableStateOf(GLYPH_FADE_NANOS) }
    LaunchedEffect(Unit) {
        val scale = coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
        duration = (GLYPH_FADE_NANOS * scale).toLong()
        if (duration <= 0) return@LaunchedEffect

        while (true) {
            if (frame.ranges.isEmpty() && frame.text == latest) {
                snapshotFlow { latest }.first { it != frame.text }
            }
            val now = withFrameNanos { it }
            val current = latest
            val prefix = commonPrefixLength(frame.text, current)
            val ranges = frame.ranges.mapNotNull { range ->
                if (now - range.appearedAt >= duration || range.start >= prefix) null
                else range.copy(end = minOf(range.end, prefix))
            }
            frame = FadeFrame(
                text = current,
                ranges = if (prefix < current.length) ranges + FadingRange(prefix, current.length, now) else ranges,
                now = now,
            )
        }
    }

    if (duration <= 0) return text
    val common = commonPrefixLength(frame.text, text.text)
    if (frame.ranges.isEmpty() && common == text.length) return text
    return AnnotatedString.Builder(text).apply {
        for (range in frame.ranges) {
            val progress = ((frame.now - range.appearedAt).toFloat() / duration).coerceIn(0f, 1f)
            fadeRange(text, color, range.start, minOf(range.end, common), START_ALPHA + (1f - START_ALPHA) * progress)
        }
        fadeRange(text, color, common, text.length, START_ALPHA)
    }.toAnnotatedString()
}

private fun commonPrefixLength(first: String, second: String): Int {
    val end = minOf(first.length, second.length)
    var i = 0
    while (i < end && first[i] == second[i]) i++
    if (i > 0 && first[i - 1].isHighSurrogate()) i--
    return i
}

private fun AnnotatedString.Builder.fadeRange(
    text: AnnotatedString,
    color: Color,
    start: Int,
    end: Int,
    alpha: Float,
) {
    if (start >= end) return
    addStyle(SpanStyle(color = color.copy(alpha = color.alpha * alpha)), start, end)
    for (span in text.spanStyles) {
        val foreground = span.item.color
        val left = maxOf(span.start, start)
        val right = minOf(span.end, end)
        if (foreground != Color.Unspecified && left < right) {
            addStyle(SpanStyle(color = foreground.copy(alpha = foreground.alpha * alpha)), left, right)
        }
    }
}
