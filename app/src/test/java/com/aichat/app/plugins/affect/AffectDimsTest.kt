package com.aichat.app.plugins.affect

import com.aichat.app.plugins.js.Js
import com.aichat.app.plugins.js.jobj
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 角色数值扩展（欲望 d / 堕落值 f）专项：
 * - 协议解析（0-100 绝对值、缺省=不动、越界钳制）
 * - 四条状态路径全部携带维度（正常 / 漏标 / 漏标+护栏 / 卡尔曼正常）
 * - 档位标签与 0-100 显示换算
 * - 协议文本与漏标补偿示范行包含 d/f
 */
class AffectDimsTest {

    private fun parse(s: String) = Affect.parseState(s)

    @Test
    fun parseStateReadsDesireAndCorrupt() {
        val p = parse("好的呀。<state>{\"a\":1,\"d\":80,\"f\":20,\"m\":\"害羞\"}</state>")
        assertEquals(1.0, p?.get("a"))
        assertEquals(80.0, p?.get("d"))
        assertEquals(20.0, p?.get("f"))
        assertEquals("害羞", p?.get("m"))
    }

    @Test
    fun parseStateClampsToZeroHundred() {
        val p = parse("<state>{\"a\":0,\"d\":150,\"f\":-5,\"m\":\"平静\"}</state>")
        assertEquals(100.0, p?.get("d"))
        assertEquals(0.0, p?.get("f"))
    }

    @Test
    fun parseStateWithoutDimsKeepsThemAbsent() {
        val p = parse("<state>{\"a\":0,\"m\":\"平静\"}</state>")
        assertNull(p?.get("d"))
        assertNull(p?.get("f"))
    }

    @Test
    fun stepUpdatesDimsAndCarriesWhenAbsent() {
        val now = 1_000_000.0
        val s0 = Affect.baseState(now, null)
        val s1 = Affect.step(s0, parse("<state>{\"a\":1,\"d\":70,\"f\":10,\"m\":\"开心\"}</state>"), "谢谢你陪我", now + 60_000.0, jobj("clock" to "wall"))
        assertEquals(0.70, s1["desire"])
        assertEquals(0.10, s1["corrupt"])
        // 下一轮没报 d/f → 沿用上一轮
        val s2 = Affect.step(s1, parse("<state>{\"a\":0,\"m\":\"平静\"}</state>"), "嗯。", now + 120_000.0, jobj("clock" to "wall"))
        assertEquals(0.70, s2["desire"])
        assertEquals(0.10, s2["corrupt"])
    }

    @Test
    fun missingStatePathStillCarriesDims() {
        val now = 1_000_000.0
        val s0 = Affect.baseState(now, null)
        val s1 = Affect.step(s0, parse("<state>{\"a\":1,\"d\":60,\"f\":30,\"m\":\"开心\"}</state>"), "谢谢你", now + 60_000.0, jobj("clock" to "wall"))
        // 漏标且无护栏强推 → missing_state 分支同样要沿用维度
        val s2 = Affect.stepLight(s1, "今天天气不错", now + 120_000.0, jobj("clock" to "wall"))
        assertEquals(0.60, s2["desire"])
        assertEquals(0.30, s2["corrupt"])
        assertTrue(Js.str(s2["p"]).contains("missing_state"))
    }

    @Test
    fun dimsSurviveLegacyEstimatorToo() {
        val now = 1_000_000.0
        val s0 = Affect.baseState(now, null)
        val s1 = Affect.step(s0, parse("<state>{\"a\":1,\"d\":45,\"f\":55,\"m\":\"开心\"}</state>"), "谢谢", now + 60_000.0, jobj("clock" to "wall", "estimator" to "legacy"))
        assertEquals(0.45, s1["desire"])
        assertEquals(0.55, s1["corrupt"])
    }

    @Test
    fun tierLabelsAndPctBoundaries() {
        assertEquals(1, Affect.desireTier(null))
        assertEquals("微澜", Affect.desireLabel(null))
        assertEquals(5, Affect.desireTier(0.85))
        assertEquals("炽烈", Affect.desireLabel(0.85))
        assertEquals(3, Affect.desireTier(0.40))
        assertEquals(70, Affect.desirePct(0.704))
        assertEquals(100, Affect.desirePct(1.2))
        assertEquals(0, Affect.desirePct(-0.5))
        assertEquals(1, Affect.corruptTier(0.1))
        assertEquals("清醒", Affect.corruptLabel(0.1))
        assertEquals(5, Affect.corruptTier(0.95))
        assertEquals("深渊", Affect.corruptLabel(0.95))
    }

    @Test
    fun protocolMentionsAllFourDimensions() {
        val t = Affect.protocolText()
        assertTrue(t.contains("\"d\""))
        assertTrue(t.contains("\"f\""))
        assertTrue(t.contains("欲望"))
        assertTrue(t.contains("堕落值"))
        assertTrue(t.contains("好感"))
        assertTrue(t.contains("心情"))
        assertTrue(Affect.STRONG_REMIND.contains("\"d\""))
        assertTrue(Affect.STRONG_REMIND.contains("\"f\""))
    }

    @Test
    fun rebuildStateTagCarriesDims() {
        val tag = Affect.rebuildStateTag(jobj("a" to 1, "m" to "开心", "desire" to 0.42, "corrupt" to 0.07))
        assertTrue(tag.contains("\"d\":42"))
        assertTrue(tag.contains("\"f\":7"))
    }
}