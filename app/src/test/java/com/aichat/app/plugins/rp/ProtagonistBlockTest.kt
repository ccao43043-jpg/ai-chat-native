package com.aichat.app.plugins.rp

import com.aichat.app.plugins.js.JObj
import com.aichat.app.plugins.js.jobj
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 主角形象块（protagonist）接入 RP 状态块清单后的锁定事实：
 *
 * 1. 块序：BLOCK_IDS / BLOCK_DEFS / STATIC_DEFS 都在 character 之后插 protagonist（L1 静态层）；
 * 2. 旧数据兼容：旧世界 / 旧会话没有 protagonist 键 → normalizeBlocks / normalizeState 补 ""，
 *    不报错、既有块的键序与数值不破坏；
 * 3. 分节文本：【主角形象】 标题可解析，formatWorldSections / parseWorldSections 闭环；
 * 4. 世界模板 → 状态：applyWorldToState 走 BLOCK_IDS 自动携带该块（空白块不触发 version 变化）。
 */
class ProtagonistBlockTest {

    @Test
    fun protagonistSitsRightAfterCharacterInAllThreeDefLists() {
        assertEquals(listOf("world", "character", "protagonist"), Worlds.BLOCK_IDS.take(3))
        assertEquals(8, Worlds.BLOCK_IDS.size)
        assertEquals(listOf("world", "character", "protagonist"), RpState.BLOCK_DEFS.map { it["id"] }.take(3))
        val def = RpState.defOf("protagonist")!!
        assertEquals("PROTAGONIST", def["tag"])
        assertEquals("主角形象", def["title"])
        assertEquals("L1", def["layer"])
        assertEquals("static", def["type"])
        assertEquals(listOf("world", "character", "protagonist"), RpCacheCore.STATIC_DEFS.map { it.first }.take(3))
        val (id, tag, gl) = RpCacheCore.STATIC_DEFS.first { it.first == "protagonist" }
        assertEquals("protagonist", id)
        assertEquals("PROTAGONIST", tag)
        assertEquals("D", gl)
        // 编辑器的标题/提示清单（BLOCK_META）也要有这一栏，否则漂移提示里会露出裸 id
        assertEquals("主角形象", Worlds.BLOCK_META["protagonist"]!!["title"])
    }

    @Test
    fun oldWorldWithoutProtagonistKeyNormalizesWithEmptyBlock() {
        val w = jobj("id" to "w1", "blocks" to jobj("world" to "雪港，禁航季", "character" to "阿岚"))
        val n = Worlds.normalizeWorld(w)
        val blocks = n["blocks"] as JObj
        assertEquals("雪港，禁航季", blocks["world"])
        assertEquals("阿岚", blocks["character"])
        assertEquals("", blocks["protagonist"])
        // 键序 = BLOCK_IDS 序，缺键补在 character 之后（不把 protagonist 挤到末尾）
        assertEquals(Worlds.BLOCK_IDS, ArrayList(blocks.keys))
        val hash = n["blockHash"] as JObj
        assertEquals(Worlds.BLOCK_IDS, ArrayList(hash.keys))
        assertEquals(Worlds.hashBlock(""), hash["protagonist"])
    }

    @Test
    fun oldStateWithoutProtagonistBlockFillsEmptyBlockAfterCharacter() {
        // 旧会话落盘的 blocks 数组里只有 world / character；normalizeState 按 BLOCK_DEFS 补齐
        val old = jobj(
            "blocks" to listOf(
                jobj("id" to "world", "version" to 2, "content" to "雪港，禁航季", "history" to ArrayList<Any?>(), "updatedAt" to 5.0),
                jobj("id" to "character", "version" to 1, "content" to "阿岚", "history" to ArrayList<Any?>(), "updatedAt" to 5.0),
            ),
            "staticVersion" to 3, "seq" to 9)
        val st = RpState.normalizeState(old)
        val ids = (st["blocks"] as List<*>).mapNotNull { (it as JObj)["id"] as? String }
        assertEquals(listOf("world", "character", "protagonist", "rules", "format", "fewshot", "prohibit", "style", "memory", "delta", "state"), ids)
        val p = RpState.getBlock(st, "protagonist")!!
        assertEquals("", p["content"])
        assertEquals(0.0, (p["version"] as Number).toDouble(), 0.0)
        // 既有块的数值不受影响
        assertEquals(2.0, (RpState.getBlock(st, "world")!!["version"] as Number).toDouble(), 0.0)
        assertEquals("雪港，禁航季", RpState.getBlock(st, "world")!!["content"])
        assertEquals(3.0, (st["staticVersion"] as Number).toDouble(), 0.0)
    }

    @Test
    fun protagonistIsAnL1StaticBlockSoSetBlockBumpsStaticVersion() {
        val st0 = RpState.newState()
        val v0 = (st0["staticVersion"] as Number).toDouble()
        val st = RpState.setBlock(st0, "protagonist", "沈知秋，26 岁，法医。", 10L)["state"] as JObj
        assertEquals(v0 + 1.0, (st["staticVersion"] as Number).toDouble(), 0.0)
        assertEquals("沈知秋，26 岁，法医。", RpState.getBlock(st, "protagonist")!!["content"])
    }

    @Test
    fun worldSectionsRoundTripCarriesProtagonist() {
        val world = Worlds.normalizeWorld(jobj(
            "name" to "雪港",
            "blocks" to jobj("world" to "雪港，禁航季", "character" to "阿岚，渔会记录员", "protagonist" to "沈知秋，法医"),
        ))
        val text = Worlds.formatWorldSections(world)
        assertTrue(text.contains("【主角形象】\n沈知秋，法医"))
        // 粘贴回去要能拆出同一块（【主角形象】 是已识别的标题，不再被 KEEP_MARK 吞进上一节）
        val parsed = Worlds.parseWorldSections(text)!!
        val blocks = parsed["blocks"] as JObj
        assertEquals("雪港，禁航季", blocks["world"])
        assertEquals("阿岚，渔会记录员", blocks["character"])
        assertEquals("沈知秋，法医", blocks["protagonist"])
    }

    @Test
    fun applyWorldToStateFillsProtagonistAndBlankBlockDoesNotBumpAnything() {
        val world = Worlds.normalizeWorld(jobj(
            "blocks" to jobj("world" to "雪港", "protagonist" to "沈知秋，法医"),
        ))
        var st = RpState.newState()
        st = Worlds.applyWorldToState(st, world, 10L) { s, id, c, a -> RpState.setBlock(s, id, c, a) }["state"] as JObj
        assertEquals("沈知秋，法医", RpState.getBlock(st, "protagonist")!!["content"])
        assertEquals(1.0, (RpState.getBlock(st, "protagonist")!!["version"] as Number).toDouble(), 0.0)
        // character 从 "" 到 "" 不变化：既有块 version 保持 0
        assertEquals(0.0, (RpState.getBlock(st, "character")!!["version"] as Number).toDouble(), 0.0)
    }
}
