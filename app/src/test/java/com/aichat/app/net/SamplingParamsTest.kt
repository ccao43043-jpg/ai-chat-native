package com.aichat.app.net

import com.aichat.app.data.codec.SettingsCodec
import com.aichat.app.data.json.Js
import com.aichat.app.domain.ChatOptions
import com.aichat.app.domain.WireMessage
import com.aichat.app.domain.model.AppSettings
import com.aichat.app.domain.model.ProviderConfig
import com.aichat.app.domain.model.ProviderType
import com.aichat.app.domain.model.Role
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 采样参数（top_p / frequency_penalty）：默认不下发，设了才进请求体；设置文件往返不丢。 */
class SamplingParamsTest {

    private fun provider() = ProviderConfig(
        "or", "openrouter", "OR", ProviderType.OPENAI, "https://openrouter.ai/api/v1", listOf("google/gemini-3.8-flash"))

    private fun body(opts: ChatOptions): JsonObject =
        OpenAiCompat.buildBody(provider(), "google/gemini-3.8-flash", listOf(WireMessage(Role.USER, "hi")), "", opts)

    @Test
    fun unsetMeansAbsent() {
        val b = body(ChatOptions(stream = false))
        assertFalse("默认请求体不能出现 top_p", b.containsKey("top_p"))
        assertFalse("默认请求体不能出现 frequency_penalty", b.containsKey("frequency_penalty"))
    }

    @Test
    fun setMeansSent() {
        val b = body(ChatOptions(stream = false, topP = 0.92, frequencyPenalty = 0.4))
        assertEquals(0.92, b["top_p"]!!.jsonPrimitive.content.toDouble(), 1e-12)
        assertEquals(0.4, b["frequency_penalty"]!!.jsonPrimitive.content.toDouble(), 1e-12)
    }

    @Test
    fun settingsCodecRoundTrip() {
        val s = SettingsCodec.default().copy(topP = 0.92, frequencyPenalty = 0.35)
        val back = SettingsCodec.decode(SettingsCodec.encode(s))
        assertEquals(0.92, back.topP!!, 1e-12)
        assertEquals(0.35, back.frequencyPenalty!!, 1e-12)
        // 未设 → 按仓库既有约定写 JS 风格空串；但「原文件缺键」必须原样缺（老文件逐字节兼容）
        val plain = SettingsCodec.encode(AppSettings(providers = emptyList()))
        assertEquals(kotlinx.serialization.json.JsonPrimitive(""), plain["topP"])
        assertEquals(kotlinx.serialization.json.JsonPrimitive(""), plain["frequencyPenalty"])
        val legacy = SettingsCodec.decode(Js.parseJson("""{"providers":[]}""").jsonObject)
        val legacyOut = SettingsCodec.encode(legacy)
        assertTrue("原文件缺 topP 键时不应凭空写出", !legacyOut.containsKey("topP"))
        assertTrue("原文件缺 frequencyPenalty 键时不应凭空写出", !legacyOut.containsKey("frequencyPenalty"))
    }
}
