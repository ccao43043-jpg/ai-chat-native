package com.aichat.app.ui.common

import android.icu.text.BreakIterator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.MotionDurationScale
import kotlinx.coroutines.flow.first
import kotlin.math.max

internal const val GLYPH_FADE_NANOS = 150_000_000L
private const val NANOS_PER_SECOND = 1_000_000_000.0
private const val INITIAL_GLYPHS_PER_SECOND = 24.0

internal data class TypedReply(val text: String, val settled: Boolean)

/** Paces only received text. RP can insert a beat after a revealed punctuation mark. */
@Composable
internal fun rememberTypewrittenText(
    text: String,
    reveal: Boolean,
    initialVisibleLength: Int = 0,
    requestKey: Any? = Unit,
    streaming: Boolean = true,
    punctuationPauses: Boolean = false,
): TypedReply {
    if (!reveal) return TypedReply(text, settled = true)

    val ends = remember(text) { graphemeEnds(text) }
    val target by rememberUpdatedState(ends.size)
    val receiving by rememberUpdatedState(streaming)
    val currentText by rememberUpdatedState(text)
    val currentEnds by rememberUpdatedState(ends)
    var visible by rememberSaveable(requestKey) {
        mutableIntStateOf(ends.count { it <= initialVisibleLength })
    }
    var settled by remember(requestKey) { mutableStateOf(true) }

    LaunchedEffect(requestKey, punctuationPauses) {
        val scale = coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
        var observed = visible
        var lastArrival: Long? = null
        var lastFrame: Long? = null
        var rate = INITIAL_GLYPHS_PER_SECOND
        var credit = 0.0
        var fadesAt = 0L
        // Frame time at which the beat after the last revealed punctuation ends; 0 means free.
        var resumeAt = 0L

        while (true) {
            if (visible == target && settled) {
                snapshotFlow { target }.first { it != visible }
                lastFrame = null
            }
            if (scale <= 0f || target < visible) {
                visible = target
                observed = target
                settled = true
                credit = 0.0
                resumeAt = 0L
                continue
            }
            val now = withFrameNanos { it }
            val current = target
            val appended = current - observed
            if (appended > 0) {
                val previous = lastArrival
                rate = if (previous == null) {
                    max(INITIAL_GLYPHS_PER_SECOND, appended.toDouble().coerceAtMost(96.0))
                } else {
                    val interval = (now - previous).coerceAtLeast(16_000_000L)
                    val sample = (appended * NANOS_PER_SECOND / interval).coerceIn(4.0, 240.0)
                    0.25 * rate + 0.75 * sample
                }
                observed = current
                lastArrival = now
            }
            val pending = current - visible
            // While a punctuation beat runs, no frame time is converted into reveal credit.
            if (pending > 0 && now >= resumeAt) {
                val elapsed = (now - maxOf(lastFrame ?: now, resumeAt)).coerceIn(0L, 50_000_000L)
                // Keep an occasional large burst from leaving a long tail after the provider finishes.
                val minimumRate = pending / if (receiving) 1.4 else .42
                credit += elapsed * max(rate, minimumRate) / NANOS_PER_SECOND / scale
                var step = credit.toInt().coerceAtMost(pending)
                var beat = 0L
                if (punctuationPauses) {
                    for (index in visible until visible + step) {
                        val start = if (index == 0) 0 else currentEnds[index - 1]
                        beat = punctuationPauseNanos(currentText, start)
                        if (beat > 0L) {
                            step = index - visible + 1
                            break
                        }
                    }
                }
                if (step > 0) {
                    visible += step
                    credit = if (beat > 0L) 0.0 else credit - step
                    fadesAt = now + (GLYPH_FADE_NANOS * scale).toLong()
                    if (beat > 0L) resumeAt = now + (beat * scale).toLong()
                }
            }
            settled = visible == current && now >= fadesAt && now >= resumeAt
            lastFrame = now
            if (visible == current) credit = 0.0
        }
    }

    val end = ends.getOrNull(visible.coerceAtMost(ends.size) - 1) ?: 0
    return TypedReply(text.substring(0, end), settled && visible == ends.size)
}

private fun punctuationPauseNanos(text: String, index: Int): Long {
    val before = text.getOrNull(index - 1)
    val after = text.getOrNull(index + 1)
    val millis = when (text[index]) {
        '，', '、' -> 140
        '。', '！', '？' -> 280
        '…', '⋯' -> 180
        '\n', '\r' -> 320
        ',' -> 112
        '!', '?' -> 224
        '.' -> when {
            before == '.' || after == '.' -> 180
            before?.isLetterOrDigit() == true && after?.isLetterOrDigit() == true -> 0
            else -> 224
        }
        else -> 0
    }
    return millis * 1_000_000L
}

private fun graphemeEnds(text: String): IntArray {
    val iterator = BreakIterator.getCharacterInstance()
    iterator.setText(text)
    val ends = ArrayList<Int>()
    var end = iterator.next()
    while (end != BreakIterator.DONE) {
        if (end < text.length || !text.last().isHighSurrogate()) ends.add(end)
        end = iterator.next()
    }
    return ends.toIntArray()
}
