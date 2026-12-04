package com.aichat.app.domain.cost

import com.aichat.app.plugins.js.Js
import com.aichat.app.plugins.js.jobj
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** Gemini 3.8 Flash 的价目与费用对账：缺条目时 costOf 返回 null，加条目后必须按官方三价算准。 */
class Gemini38FlashPriceTest {

    @Test
    fun priceEntryIsPresentForBothModelNames() {
        val p = CostCoreJs.priceFor("google/gemini-3.8-flash", null)
        assertNotNull("OpenRouter 全名应命中内置价目", p)
        assertEquals(0.75, CostCoreJs.fin0(p!!.jsonObject["miss"]), 1e-12)
        assertEquals(0.075, CostCoreJs.fin0(p.jsonObject["hit"]), 1e-12)
        assertEquals(3.75, CostCoreJs.fin0(p.jsonObject["out"]), 1e-12)
        // 原生 Gemini 通道的裸名同样命中
        assertNotNull(CostCoreJs.priceFor("gemini-3.8-flash", null))
        // 未知模型不能靠兜底价蒙混
        assertNull(CostCoreJs.priceFor("totally-unknown-xyz", null))
    }

    @Test
    fun costOfMatchesHandComputedBill() {
        // 1M prompt：900k 命中 + 100k 未命中，输出 100k
        // actual = 0.9M*0.075 + 0.1M*0.75 + 0.1M*3.75 = 0.0675 + 0.075 + 0.375 = 0.5175 美元
        // noCache = 1M*0.75 + 0.1M*3.75 = 0.75 + 0.375 = 1.125 美元，净省 0.6075
        val usage = Js.toJson(jobj(
            "model" to "google/gemini-3.8-flash",
            "supported" to true,
            "prompt_tokens" to 1_000_000,
            "cache_hit_tokens" to 900_000,
            "cache_miss_tokens" to 100_000,
            "cache_write_tokens" to 0,
            "completion_tokens" to 100_000,
            "cache_mode" to "implicit",
            "timestamp" to 1_700_000_000_000L,
        )) as JsonObject
        val c = CostCoreJs.costOf(usage, null, null, null, null)
        assertNotNull("有价目后 costOf 不应再是 null", c)
        assertEquals(0.5175, c!!.actual, 1e-9)
        assertEquals(1.125, c.noCache, 1e-9)
        assertEquals(0.6075, c.saved, 1e-9)
    }

    @Test
    fun cacheWriteIsChargedOnlyAboveMissPrice() {
        // 无 write 价时按 miss 价，写缓存不额外加价：0.1M 写入 + 0.1M 输出
        val usage = Js.toJson(jobj(
            "model" to "gemini-3.8-flash",
            "supported" to true,
            "prompt_tokens" to 100_000,
            "cache_hit_tokens" to 0,
            "cache_miss_tokens" to 100_000,
            "cache_write_tokens" to 100_000,
            "completion_tokens" to 100_000,
            "cache_mode" to "implicit",
            "timestamp" to 1_700_000_000_000L,
        )) as JsonObject
        val c = CostCoreJs.costOf(usage, null, null, null, null)!!
        // 0.1M*0.75 + 0.1M*3.75 = 0.075 + 0.375 = 0.45（write 不重复计费）
        assertEquals(0.45, c.actual, 1e-9)
    }
}
