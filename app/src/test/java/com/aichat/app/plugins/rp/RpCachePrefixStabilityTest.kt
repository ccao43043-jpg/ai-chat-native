package com.aichat.app.plugins.rp

import com.aichat.app.plugins.js.JObj
import com.aichat.app.plugins.js.Js
import com.aichat.app.plugins.js.jobj
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 缓存前缀稳定性回归：10 轮「好感度/动态状态每轮变化 + 不同关键词触发不同世界书条目」。
 *
 * 断言的是**请求字节的前缀关系**：下一轮的稳定前缀必须以上一轮的稳定前缀开头（只追加、不回改）。
 * 只要有人在 L1/L3/L2 里塞了每轮都会变的东西（时间戳、随机数、把 delta 塞进 system），
 * 或者世界书改成「每轮重触发而不是冻结到锚点」，这个测试就会红。
 */
class RpCachePrefixStabilityTest {

    private fun setBlock(st: JObj, id: String, content: String, at: Long): JObj =
        RpState.setBlock(st, id, content, at)["state"] as JObj

    private fun serialize(system: String, items: List<JObj>, upto: Int = items.size): String =
        (listOf(system) + items.take(upto).map { Js.str(it["content"]) }).joinToString("\u0000")

    @Test
    fun tenRoundsAppendOnly() {
        var st = RpState.newState()
        st = setBlock(st, "world", "蒸汽朋克港城，永夜，齿轮与锅炉。", 1L)
        st = setBlock(st, "character", "薇拉，机械师，19 岁，说话简短。", 2L)
        st = RpLoreCore.setLore(
            st,
            """
            ## Harbor | harbor, 港口 | priority=7
            船必须在涨潮前回港。
            ## Market | market, 市场 | priority=5
            市场只在午夜开市。
            ## Tower | tower, 塔 | priority=4
            塔顶的钟永远停在三点。
            """.trimIndent(),
            3L,
        )

        val base = "你是一位角色扮演助手。"
        val history = ArrayList<JObj>()          // {id, role, content}
        val systems = ArrayList<String>()
        val hashes = ArrayList<String>()
        var prev = ""

        for (round in 1..10) {
            // 好感度 / 当前状态每轮都变：只允许落到最后一轮 user 消息的尾部（finalUserContent）
            st = setBlock(st, "delta", "好感度：" + (30 + round * 7) + "/100", 1_000L + round)
            st = setBlock(st, "state", "时间：第 " + round + " 夜；地点：码头", 1_000L + round)

            // 每轮用不同关键词触发世界书（三条轮换）
            val key = when (round % 3) { 1 -> "harbor"; 2 -> "market"; else -> "tower" }
            history.add(jobj("id" to "u$round", "role" to "user", "content" to "第" + round + "轮：我们去" + key + "看看"))
            val (stFired, _) = RpLoreCore.fireLore(st, history, 1_700_000_000_000L + round, jobj("convId" to "c1"))
            st = stFired
            val items = RpLoreCore.applyFrozenLore(st, history)

            val system = RpCacheCore.buildSystem(st, base, facts = null, affect = true)
            // 稳定前缀 = system + 所有历史消息（最后一条 user 的 delta/state 尾巴不算前缀，下一轮会变回原文）
            val stable = serialize(system, items)
            if (round > 1) {
                assertTrue(
                    "第 $round 轮的稳定前缀必须以上一轮为前缀（只追加）；首个差异：" + firstDiff(prev, stable),
                    stable.startsWith(prev),
                )
            }
            prev = stable
            systems.add(system)
            hashes.add(Js.sha256(stable))

            // 助手回复进入历史，下一轮继续追加
            history.add(jobj("id" to "a$round", "role" to "assistant", "content" to "（第" + round + "轮回复）"))
        }

        // system 在 10 轮里逐字不变：好感度/状态没有毒化任何静态层
        assertEquals("system 应在 10 轮内保持逐字不变", 1, systems.toSet().size)
        // 前缀每轮都在增长（sha 各不相同），说明不是「原地打转」
        assertEquals(10, hashes.toSet().size)
        // 不同关键词确实触发过（至少两条不同的世界书片段）
        val finalText = prev
        val firedKinds = listOf("Harbor", "Market", "Tower").count { finalText.contains("[LORE_TRIGGERED " + it + "]") }
        assertTrue("至少应有两个不同关键词触发过，实际 " + firedKinds, firedKinds >= 2)
    }

    /** 分段顺序：所有 L1 都在 L3 之前，L3 在 L2 之前（防止有人把 memory 挪回 summary 前面）。 */
    @Test
    fun segmentOrderIsL1ThenL3ThenL2() {
        var st = RpState.newState()
        st = setBlock(st, "world", "北境。", 1L)
        st = setBlock(st, "memory", "长期记忆：她欠你一条命。", 2L)
        st = setBlock(st, "delta", "好感度：80/100", 3L)
        st = setBlock(st, "state", "当前状态：在酒馆", 4L)
        st = RpChapterCore.addChapter(
            st,
            jobj("no" to 1, "content" to "第一章：雪原同行。", "coveredIds" to emptyList<Any?>(), "at" to 5, "atRound" to 1),
            1,
        )

        val segs = RpCacheCore.buildSystemSegments(st, "你是助手。", facts = null, affect = true)
        val layers = segs.map { it.layer }
        // 不写死段数（AFFECT_RULE / FACTS 是否出现取决于状态），只断言层序单调：L1 → L3 → L2
        val rank = mapOf("L1" to 0, "L3" to 1, "L2" to 2)
        assertEquals("L1", layers.first())
        assertTrue("层序必须单调 L1→L3→L2，实际 $layers", layers.map { rank[it] ?: 99 }.zipWithNext().all { (a, b) -> a <= b })
        assertTrue("L3 必须在 L2 之前", layers.indexOf("L3") in 0 until layers.indexOf("L2"))
        // 分段拼接必须与 buildSystem 完全一致（插件按分段算前缀，不能各说各话）
        assertEquals(RpCacheCore.buildSystem(st, "你是助手。", facts = null, affect = true), segs.joinToString("\n\n") { it.text })
    }

    private fun firstDiff(a: String, b: String): String {
        val n = minOf(a.length, b.length)
        var i = 0
        while (i < n && a[i] == b[i]) i++
        return "位置 $i，前：" + a.substring(maxOf(0, i - 30), minOf(a.length, i + 30)).replace("\n", "\\n") +
            " / 后：" + b.substring(maxOf(0, i - 30), minOf(b.length, i + 30)).replace("\n", "\\n")
    }
}
