package com.aichat.app.ui.common

import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import com.aichat.app.domain.model.Message
import com.aichat.app.domain.model.Role
import com.aichat.app.ui.chat.MessageItem
import com.aichat.app.ui.chat.MessageView
import com.aichat.app.ui.theme.AiChatTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalTestApi::class)
class RpBufferedRevealTest {
    @get:Rule
    val rule = createComposeRule(effectContext = object : MotionDurationScale {
        override val scaleFactor = 1f
    })

    @Test
    fun bufferedWordsKeepTheirLinePositionsAndExposeOnlyTheVisiblePrefix() {
        val body = "雨声渐远，她抬起头，看见昏黄的灯慢慢亮了起来。"
        val count = mutableIntStateOf(2)
        var layout: TextLayoutResult? = null
        rule.setContent {
            val (rendered, semantics) = bufferDialogueText(AnnotatedString(body), body, count.intValue, Color.White)
            Text(rendered, modifier = semantics.width(105.dp), onTextLayout = { layout = it })
        }
        val before = rule.runOnIdle { checkNotNull(layout) }
        assertEquals(body, before.layoutInput.text.text)
        assertTrue(before.lineCount > 1)
        assertEquals(0f, before.layoutInput.text.spanStyles.last().item.color.alpha)
        rule.onNodeWithText(body).assertDoesNotExist()
        rule.onNodeWithText(body.take(2)).assertExists()

        rule.runOnUiThread { count.intValue = 16 }
        val after = rule.runOnIdle { checkNotNull(layout) }
        assertEquals(before.size, after.size)
        assertEquals(before.getBoundingBox(1), after.getBoundingBox(1))
        assertEquals(before.getBoundingBox(15), after.getBoundingBox(15))
        rule.onNodeWithText(body.take(16)).assertExists()
    }

    @Test
    fun aLargeBurstCannotSkipThePauseAfterAComma() {
        var visible = ""
        rule.mainClock.autoAdvance = false
        rule.setContent {
            visible = rememberTypewrittenText("来，" + "坐".repeat(55), true, streaming = false, punctuationPauses = true).text
        }
        repeat(8) {
            if (!visible.endsWith("，")) rule.mainClock.advanceTimeByFrame()
        }
        assertEquals("来，", visible)
        rule.mainClock.advanceTimeBy(96)
        assertEquals("来，", visible)
        rule.mainClock.advanceTimeBy(160)
        assertTrue(visible.startsWith("来，坐"))
    }

    @Test
    fun tappingTheBufferedDialogueRevealsTheWholeReply() {
        val line = "你等我一下，我很快回来。"
        rule.mainClock.autoAdvance = false
        rule.setContent {
            AiChatTheme {
                MessageItem(
                    Message("tap", Role.ASSISTANT, "「$line」", 1),
                    streaming = false,
                    badges = emptyList(),
                    onToast = {},
                    onImage = {},
                    view = MessageView(rpMode = true, speaker = "林"),
                    revealStartedAt = 1,
                )
            }
        }
        rule.mainClock.advanceTimeBy(96)
        rule.onNodeWithText(line).assertDoesNotExist()
        rule.onNodeWithTag("rp-tap-reveal").performClick()
        rule.mainClock.advanceTimeBy(48)
        rule.onNodeWithText(line).assertExists()
    }

    @Test
    fun aLongBurstDoesNotReserveTheEntireReplyBelowTheRevealPoint() {
        val text = ("雨".repeat(22) + "\n").repeat(30)
        val initial = bufferedDialogueWindow(text, 0)
        assertTrue(initial.length in 64..128)
        assertEquals(3, initial.count { it == '\n' })
        assertTrue(bufferedDialogueWindow(text, 150).length > initial.length)
    }

    @Test
    fun aSpeakerLabelIsNotConsumedAsItsOwnDialogue() {
        val original = "林：林在这里。\n\n她笑了。"
        val parts = listOf(DlgPart.Speech("林", "林在这里。"), DlgPart.Narration("她笑了。"))
        val placements = placeDialogueParts(original, parts)
        assertEquals(2, placements[0].start)
        assertEquals(original.indexOf("她"), placements[1].start)
    }
}
