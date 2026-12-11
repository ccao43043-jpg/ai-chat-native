package com.aichat.app.ui.common

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Deterministic instrumentation tests for [rememberTypewrittenText].
 *
 * The Compose test clock is paused and advanced manually, and the motion duration scale is pinned
 * to 1f so the system animator setting cannot make the reveal instant. Because the reveal is
 * driven by withFrameNanos the observable output is fully deterministic.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class TypewriterTest {

    @get:Rule
    val composeRule = createComposeRule(effectContext = object : MotionDurationScale {
        override val scaleFactor = 1f
    })

    /** Captures the value produced by the composable during composition. */
    private class Probe {
        @Volatile
        var text: String = ""
    }

    private fun assertNext(probe: Probe, expected: String) {
        val previous = probe.text
        repeat(8) {
            composeRule.mainClock.advanceTimeByFrame()
            if (probe.text != previous) {
                assertEquals(expected, probe.text)
                return
            }
        }
        assertEquals(expected, probe.text)
    }
    @Test
    fun firstBurstContinuesFromPrefixThenRevealsOneGraphemePerStep() {
        composeRule.mainClock.autoAdvance = false
        val probe = Probe()

        composeRule.setContent {
            probe.text = rememberTypewrittenText(
                text = "abcdef",
                reveal = true,
                initialVisibleLength = 2,
            ).text
        }

        composeRule.mainClock.advanceTimeByFrame()
        // Continuation prefix is visible before the first reveal step fires.
        assertEquals("ab", probe.text)

        assertNext(probe, "abc")

        assertNext(probe, "abcd")
    }

    @Test
    fun streamedChunksKeepRevealingWithoutResettingTiming() {
        composeRule.mainClock.autoAdvance = false
        val textState = mutableStateOf("ab")
        val probe = Probe()

        composeRule.setContent {
            probe.text = rememberTypewrittenText(
                text = textState.value,
                reveal = true,
                initialVisibleLength = 0,
            ).text
        }

        composeRule.mainClock.advanceTimeByFrame()
        assertEquals("", probe.text)

        assertNext(probe, "a")

        assertNext(probe, "ab")

        // A new chunk arrives. It must not restart the animation from the beginning.
        composeRule.runOnUiThread { textState.value = "abcd" }
        composeRule.mainClock.advanceTimeByFrame()
        assertEquals("ab", probe.text)

        assertNext(probe, "abc")

        assertNext(probe, "abcd")
    }

    @Test
    fun newChunksEveryFrameDoNotStarveReveal() {
        composeRule.mainClock.autoAdvance = false
        val textState = mutableStateOf("雨夜书店")
        val probe = Probe()
        composeRule.setContent {
            probe.text = rememberTypewrittenText(text = textState.value, reveal = true).text
        }
        repeat(12) {
            composeRule.runOnUiThread { textState.value += "一" }
            composeRule.mainClock.advanceTimeByFrame()
        }
        check(probe.text.isNotEmpty() && probe.text.length < textState.value.length)
        check(textState.value.startsWith(probe.text))
        composeRule.mainClock.advanceTimeBy(1000L)
        assertEquals(textState.value, probe.text)
    }

    @Test
    fun emojiGraphemeClustersAreNeverSplit() {
        composeRule.mainClock.autoAdvance = false
        val family = "\uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67\u200D\uD83D\uDC66"
        val text = "a${family}b"
        val probe = Probe()

        composeRule.setContent {
            probe.text = rememberTypewrittenText(
                text = text,
                reveal = true,
                initialVisibleLength = 0,
            ).text
        }

        composeRule.mainClock.advanceTimeByFrame()
        assertEquals("", probe.text)

        assertNext(probe, "a")

        // The whole ZWJ family emoji is a single grapheme cluster and appears atomically.
        assertNext(probe, "a$family")

        assertNext(probe, text)
    }

    @Test
    fun historyPrefixIsVisibleImmediatelyAndOnlyNewTextAnimates() {
        composeRule.mainClock.autoAdvance = false
        val history = "Hello "
        val fullText = history + "world!"
        val probe = Probe()

        composeRule.setContent {
            probe.text = rememberTypewrittenText(
                text = fullText,
                reveal = true,
                initialVisibleLength = history.length,
            ).text
        }

        composeRule.mainClock.advanceTimeByFrame()
        assertEquals(history, probe.text)

        assertNext(probe, history + "w")

        assertNext(probe, history + "wo")

        // Drain the rest of the reveal.
        composeRule.mainClock.advanceTimeBy(1000L)
        assertEquals(fullText, probe.text)
    }

    @Test
    fun revealFalseReturnsFullTextImmediately() {
        composeRule.mainClock.autoAdvance = false
        val probe = Probe()

        composeRule.setContent {
            probe.text = rememberTypewrittenText(
                text = "abcdef",
                reveal = false,
                initialVisibleLength = 1,
            ).text
        }

        composeRule.mainClock.advanceTimeByFrame()
        assertEquals("abcdef", probe.text)
    }

}
