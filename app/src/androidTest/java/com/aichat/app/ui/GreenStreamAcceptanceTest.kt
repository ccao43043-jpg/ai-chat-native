package com.aichat.app.ui

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.graphics.asAndroidBitmap
import com.aichat.app.domain.ChatEngine
import com.aichat.app.domain.StreamEvent
import com.aichat.app.domain.model.FileAttachment
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.flow.flow
import com.aichat.app.data.DataGraph
import com.aichat.app.domain.model.Message
import com.aichat.app.domain.model.Role
import com.aichat.app.ui.common.fake.FakeDeps
import com.aichat.app.ui.theme.AiChatTheme
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test

class GreenStreamAcceptanceTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun originalGreenRoleplayAndComposer() {
        val data = DataGraph.inMemory()
        val deps = FakeDeps.create(data)
        runBlocking {
            val provider = data.settings.settings.value.providers.first()
            val chat = data.chats.create(provider.id, "DeepSeek V3", "雨夜书店")
            val now = System.currentTimeMillis()
            data.chats.save(chat.copy(personaName = "林栀", messages = listOf(
                Message("rain-u1", Role.USER, "雨这么大，店还开着吗？", now),
                Message("rain-a1", Role.ASSISTANT,
                    "她把门推开一些，往里让了半步。\n\n「开着。进来吧，窗边的位置还空着。」\n\n收银台旁多了一把湿伞。她把一杯热茶推到你面前。",
                    now + 1),
                Message("rain-u2", Role.USER, "那我就再坐一会儿。", now + 2),
            )))
        }
        rule.setContent { AiChatTheme { AppRoot(deps.copy(isFake = false)) } }
        rule.waitUntil(15_000) { rule.onAllNodesWithText("那我就再坐一会儿。").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("input").assertIsDisplayed()
        rule.onNodeWithTag("model-switch").assertIsDisplayed()
        val screenshot = rule.onRoot().captureToImage().asAndroidBitmap()
        check(screenshot.getPixel(2, screenshot.height / 2) == 0xFF101B18.toInt()) { "Expected the original ink-green background" }
        File(rule.activity.filesDir, "green-acceptance.png").outputStream().use {
            check(screenshot.compress(Bitmap.CompressFormat.PNG, 100, it))
        }
        screenshot.recycle()
    }

    @Test
    fun singleBurstSurvivesLiveToSavedTransition() {
        val data = DataGraph.inMemory()
        val original = FakeDeps.create(data)
        val fullReply = "今晚窗边的灯还亮着" + "请坐片刻听听雨声".repeat(9) + "。"
        val engineReturned = AtomicBoolean(false)
        val engine = object : ChatEngine by original.engine {
            override fun send(
                convId: String,
                userText: String,
                images: List<String>,
                files: List<FileAttachment>,
            ) = flow {
                val chat = checkNotNull(data.chats.load(convId))
                val user = Message("burst-user", Role.USER, userText, 1L)
                val reply = Message("burst-reply", Role.ASSISTANT, fullReply, 2L)
                data.chats.save(chat.copy(messages = chat.messages + user + reply.copy(content = "")))
                emit(StreamEvent.Started(user.id, reply.id))
                emit(StreamEvent.Delta(fullReply))
                data.chats.save(chat.copy(messages = chat.messages + user + reply))
                emit(StreamEvent.Finish("stop"))
                engineReturned.set(true)
            }
        }

        rule.setContent { AiChatTheme { AppRoot(original.copy(engine = engine)) } }
        rule.onNodeWithTag("input").performTextInput("想听雨")
        rule.mainClock.autoAdvance = false
        rule.onNodeWithTag("send").performClick()
        rule.waitUntil(10_000) { engineReturned.get() }
        rule.waitUntil(10_000) {
            rule.mainClock.advanceTimeBy(32)
            rule.onAllNodesWithText("今", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        check(rule.onAllNodesWithText("今", substring = true).fetchSemanticsNodes().isNotEmpty()) {
            "None of the reply became visible"
        }
        check(rule.onAllNodesWithText(fullReply).fetchSemanticsNodes().isEmpty()) {
            "The whole burst appeared when the stream finished"
        }
        rule.mainClock.advanceTimeBy(6000)
        check(rule.onAllNodesWithText(fullReply).fetchSemanticsNodes().isNotEmpty()) {
            "The saved reply did not finish revealing"
        }
    }
}
