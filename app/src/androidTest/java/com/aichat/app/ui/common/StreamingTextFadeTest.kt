package com.aichat.app.ui.common

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.AnnotatedString
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalTestApi::class)
class StreamingTextFadeTest {
    @get:Rule
    val rule = createComposeRule(effectContext = object : MotionDurationScale {
        override val scaleFactor = 1f
    })

    @Test
    fun newGlyphDarkensWhileExistingPrefixStaysSolid() {
        val word = mutableStateOf("旧")
        var styled = AnnotatedString("")
        rule.mainClock.autoAdvance = false
        rule.setContent {
            CompositionLocalProvider(LocalStreamingTextFade provides true) {
                val value = fadeRevealedSuffix(AnnotatedString(word.value), Color.White)
                SideEffect { styled = value }
            }
        }
        rule.mainClock.advanceTimeBy(320)
        rule.runOnUiThread { word.value += "新" }
        rule.mainClock.advanceTimeBy(48)
        fun alphaAt(index: Int): Float = styled.spanStyles.lastOrNull {
            index in it.start until it.end && it.item.color != Color.Unspecified
        }?.item?.color?.alpha ?: 1f
        val early = alphaAt(1)
        assertTrue("Existing glyph faded again", alphaAt(0) >= .99f)
        assertTrue("New glyph was immediately opaque", early in .05f..0.9f)
        rule.mainClock.advanceTimeBy(64)
        assertTrue("New glyph alpha did not rise", alphaAt(1) > early)
        rule.mainClock.advanceTimeBy(400)
        assertTrue("New glyph never reached full opacity", alphaAt(1) >= .99f)
    }
}
