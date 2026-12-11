package com.aichat.app.ui.common

import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalTestApi::class)
class AdaptiveRevealRateTest {
    @get:Rule
    val rule = createComposeRule(effectContext = object : MotionDurationScale {
        override val scaleFactor = 1f
    })

    @Test
    fun equalBurstsRevealFasterAfterCloserArrivals() {
        val slow = mutableStateOf("")
        val fast = mutableStateOf("")
        var slowVisible = 0
        var fastVisible = 0
        rule.mainClock.autoAdvance = false
        rule.setContent {
            val slowFrame = rememberTypewrittenText(slow.value, reveal = true)
            val fastFrame = rememberTypewrittenText(fast.value, reveal = true)
            SideEffect {
                slowVisible = slowFrame.text.length
                fastVisible = fastFrame.text.length
            }
        }
        rule.runOnUiThread { slow.value = "雨".repeat(12) }
        rule.mainClock.advanceTimeBy(480)
        rule.runOnUiThread { fast.value = "雨".repeat(12) }
        rule.mainClock.advanceTimeBy(80)

        val slowBefore = slowVisible
        val fastBefore = fastVisible
        rule.runOnUiThread {
            slow.value += "夜".repeat(36)
            fast.value += "夜".repeat(36)
        }
        rule.mainClock.advanceTimeBy(160)
        assertTrue("slow=${slowVisible - slowBefore}, fast=${fastVisible - fastBefore}",
            fastVisible - fastBefore > slowVisible - slowBefore)
        assertTrue(slowVisible <= slow.value.length && fastVisible <= fast.value.length)
    }
}
