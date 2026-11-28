package com.aichat.app.ui.chat

import com.aichat.app.plugins.js.JObj
import com.aichat.app.plugins.js.Js
import com.aichat.app.plugins.rp.RpState
import kotlinx.serialization.json.JsonObject

/**
 * RpOps 第一步：两个「块写入循环」各自原样搬出的同包 internal 纯函数（load/save/开场白插入仍留在
 * [ChatController]，公共 API 签名不变；整组内部类+委托留作第二步，PENDING_USER_ID / FLUSH_MS /
 * VER_RP_WARN / RP_WARN 四常量仍留 ChatController companion）。
 *
 * 刻意**不合并**成一个共享变换——两条循环语义分叉，必须各自原样保留：
 *  - [applyWorldRpState]（ChatController.applyWorld 侧）对空白世界块 `if (text.isNotBlank())` **整块跳过**；
 *  - [setRpBlocksRpState]（ChatController.setRpBlocks 侧）把空串原样传 [RpState.setBlock]：块已有非空内容时
 *    = 清块 + version+1 + 旧内容进 history（RpState.updateBlock 只挡「清空已空块」），
 *    且该路径真实可达（RpPanel 允许把非空块清成空串保存）。
 */

/** applyWorld 的 rpState JSON 变换：归一化后写世界块；空白块整块跳过（语义分叉点，勿与 [setRpBlocksRpState] 合并）。 */
internal fun applyWorldRpState(rpState: JsonObject, blocks: Map<String, JsonObject>, at: Double): JsonObject? {
    var st = RpState.normalizeState(Js.fromJson(rpState) as? JObj ?: JObj())
    blocks.forEach { (blockId, obj) ->
        val text = (obj["content"] as? kotlinx.serialization.json.JsonPrimitive)?.takeIf { it.isString }?.content.orEmpty()
        if (text.isNotBlank()) {
            val res = RpState.setBlock(st, blockId, text, at, null)
            st = res["state"] as? JObj ?: st
        }
    }
    return Js.toJson(st) as? JsonObject
}

/** setRpBlocks 的 rpState JSON 变换：归一化后逐块原样写入——空串即清块（version+1、旧内容进 history），与 applyWorld 有意不同。 */
internal fun setRpBlocksRpState(rpState: JsonObject, blocks: Map<String, String>, at: Double): JsonObject? {
    val raw = Js.fromJson(rpState) as? JObj ?: JObj()
    // 必须过一遍 normalizeState：新对话的 rpState 是 {}，blocks 得先建出来，否则 setBlock 里 `as List<*>` 直接 NPE
    var st = RpState.normalizeState(raw)
    blocks.forEach { (blockId, content) ->
        val res = RpState.setBlock(st, blockId, content, at, null)
        st = res["state"] as? JObj ?: st
    }
    return Js.toJson(st) as? JsonObject
}
