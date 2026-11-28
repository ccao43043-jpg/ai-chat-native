package com.aichat.app.data.convlog

import com.aichat.app.data.json.Js
import com.aichat.app.data.json.Js.arr
import com.aichat.app.data.json.Js.clone
import com.aichat.app.data.json.Js.isArr
import com.aichat.app.data.json.Js.nullish
import com.aichat.app.data.json.Js.or
import com.aichat.app.data.json.Js.prop
import com.aichat.app.data.json.Js.semanticEqual
import com.aichat.app.data.json.Js.toStr
import com.aichat.app.data.json.Js.truthy
import com.aichat.app.data.json.JsObj
import com.aichat.app.data.json.Undef
import com.aichat.app.data.json.jsArr
import com.aichat.app.data.convlog.JsConvLog.Companion.chKey
import com.aichat.app.data.convlog.JsConvLog.Companion.extractChapters
import com.aichat.app.data.convlog.JsConvLog.Companion.extractLedger
import com.aichat.app.data.convlog.JsConvLog.Companion.extractMeta
import com.aichat.app.data.convlog.JsConvLog.Companion.ledKeyDiff

/**
 * G8 Diff：diff + msgEqual 自 [JsConvLog] companion **原样搬出**的顶层 object（纯函数：无 sessionsByStore、
 * 无 @Synchronized、无 store，行为只由入参决定）。两函数体逐行搬移，不合并、不改表达式；
 * diff 内部对 chKey / ledKeyDiff / extractMeta / extractChapters / extractLedger 的既有调用原样保留
 * （chKey / ledKeyDiff 仍在 JsConvLog companion，仅 private→internal 供本文件与 applyOp / stateToOps 共用）。
 * 公共入口 [JsConvLog.Companion.diff] 保留 1 行委托，签名不变。
 */
internal object JsConvLogDiff {

    fun diff(prev0: Any?, next0: Any?): MutableList<Any?> {
        val ops = ArrayList<Any?>()
        val prev: JsObj = (prev0 as? JsObj)?.takeIf { truthy(it) } ?: JsObj("messages" to jsArr(), "id" to (if (truthy(next0)) prop(next0, "id") else next0))
        val next: JsObj = (next0 as? JsObj) ?: JsObj("messages" to jsArr())
        val pMeta = extractMeta(prev); val nMeta = extractMeta(next)
        val patch = JsObj()
        val keys = LinkedHashSet<String>().apply { addAll(pMeta.keys()); addAll(nMeta.keys()) }
        keys.forEach { k ->
            if (k == "id") return@forEach
            if (!semanticEqual(pMeta[k], nMeta[k])) patch[k] = if (nMeta[k] === Undef) null else clone(nMeta[k])
        }
        if (patch.size > 0) ops.add(JsObj("op" to "meta.set", "payload" to JsObj("patch" to patch)))

        val pList = prop(prev, "messages").let { if (truthy(it) && isArr(it)) arr(it) else ArrayList() }
        val nList = prop(next, "messages").let { if (truthy(it) && isArr(it)) arr(it) else ArrayList() }
        val pMsg = JsObj(); pList.forEach { m -> if (truthy(m) && truthy(prop(m, "id"))) pMsg[toStr(prop(m, "id"))] = m }
        val nMsg = JsObj(); nList.forEach { m -> if (truthy(m) && truthy(prop(m, "id"))) nMsg[toStr(prop(m, "id"))] = m }
        pMsg.keys().forEach { id -> if (!truthy(nMsg[id])) ops.add(JsObj("op" to "msg.remove", "payload" to JsObj("id" to id))) }
        nList.forEach { m ->
            if (!truthy(m) || !truthy(prop(m, "id"))) return@forEach
            val pm = pMsg[toStr(prop(m, "id"))]
            if (!truthy(pm)) ops.add(JsObj("op" to "msg.add", "payload" to clone(m)))
            else if (!msgEqual(pm, m)) {
                val payload = clone(m) as JsObj
                // structured-diff 阶段 C（D5 根修）：上次有非 null 值、这次缺键的消息顶层键，payload 显式写 null——
                // Object.assign 合并下 JS 回放等价（真值判断 / vi|0 ≡ 缺键），Kotlin 解码为默认值。
                // 原 nullRemovedMessageKeys 在 encode 层做同一件事，现移到 diff 层显式表达（oplog 格式不变）。
                val pmo = pm as? JsObj; val mo = m as? JsObj
                if (pmo != null && mo != null) pmo.keys().forEach { k ->
                    if (!mo.has(k) && pmo[k] != null && pmo[k] !== Undef) payload[k] = null
                }
                ops.add(JsObj("op" to "msg.edit", "payload" to payload))
            }
        }
        val pIds = pList.filter { truthy(nMsg[toStr(prop(it, "id"))]) }.mapTo(ArrayList()) { prop(it, "id") }
        val nIds = nList.mapTo(ArrayList()) { prop(it, "id") }
        if (!semanticEqual(pIds, nIds.filterTo(ArrayList()) { truthy(pMsg[toStr(it)]) || truthy(nMsg[toStr(it)]) }) && nIds.isNotEmpty()) {
            val sameSet = pIds.size == nIds.size && pIds.all { Js.includes(nIds, it) }
            if (!semanticEqual(pIds, nIds) && (nIds.size > 1 || sameSet || pIds.isNotEmpty())) {
                ops.add(JsObj("op" to "msg.reorder", "payload" to JsObj("ids" to nIds)))
            }
        }

        val pCh = extractChapters(prev); val nCh = extractChapters(next)
        val pChMap = JsObj(); pCh.forEach { c -> pChMap[chKey(c)] = c }
        val nChMap = JsObj(); nCh.forEach { c -> nChMap[chKey(c)] = c }
        pChMap.keys().forEach { k ->
            if (!truthy(nChMap[k])) { val c = pChMap[k]; ops.add(JsObj("op" to "chapter.remove", "payload" to JsObj("no" to (if (!nullish(prop(c, "no"))) prop(c, "no") else prop(c, "id"))))) }
        }
        nCh.forEach { c ->
            val k = chKey(c)
            if (!truthy(pChMap[k])) ops.add(JsObj("op" to "chapter.commit", "payload" to clone(c)))
            else if (!semanticEqual(pChMap[k], c)) ops.add(JsObj("op" to "chapter.edit", "payload" to clone(c)))
        }

        if (!semanticEqual(prev["affect"], next["affect"]) && (!nullish(next["affect"]) || !nullish(prev["affect"]))) {
            ops.add(JsObj("op" to "affect.set", "payload" to JsObj("affect" to (if (!nullish(next["affect"])) clone(next["affect"]) else null))))
        }
        val pBy = or(prev["affectBy"], JsObj()); val nBy = or(next["affectBy"], JsObj())
        if (nBy is JsObj) nBy.keys().forEach { cid ->
            if (!semanticEqual(prop(pBy, cid), nBy[cid])) ops.add(JsObj("op" to "affect.by", "payload" to JsObj("id" to cid, "state" to clone(nBy[cid]))))
        }

        val pLed = extractLedger(prev); val nLed = extractLedger(next)
        val pLedMap = JsObj(); pLed.forEach { f -> pLedMap[ledKeyDiff(f)] = f }
        nLed.forEach { f ->
            val k = ledKeyDiff(f)
            if (!semanticEqual(pLedMap[k], f)) ops.add(JsObj("op" to "ledger.append", "payload" to JsObj("fact" to clone(f))))
        }

        if (!semanticEqual(prev["worldRef"], next["worldRef"]) || !semanticEqual(prev["worldPending"], next["worldPending"])) {
            if (truthy(next["worldRef"]) || truthy(prev["worldRef"])) ops.add(JsObj("op" to "worldRef.set",
                "payload" to JsObj("worldRef" to or(clone(next["worldRef"]), null), "worldPending" to or(clone(next["worldPending"]), null))))
        }
        val pLog = or(prev["worldLog"], ArrayList<Any?>()); val nLog = or(next["worldLog"], ArrayList<Any?>())
        val pSet = HashSet<String?>(); if (isArr(pLog)) arr(pLog).forEach { pSet.add(Js.stringify(it)) }
        if (isArr(nLog)) arr(nLog).forEach { e -> val k = Js.stringify(e); if (!pSet.contains(k)) ops.add(JsObj("op" to "worldLog.append", "payload" to JsObj("entry" to clone(e)))) }
        return ops
    }

    /**
     * 消息级判等（structured-diff 阶段 C）：顶层 **null ≡ 缺键**——Object.assign 合并语义下
     * 两者都表示「无值」，否则回放物化的 null（payload 显式 null）会与下一次编码产出的缺键
     * 互相制造幻影 msg.edit。嵌套对象（versions / usage / files…）整体比较，不在放宽范围。
     * golden convlog 语料不含 null（已核实），此放宽不影响 JS 基准对照。
     */
    private fun msgEqual(a: Any?, b: Any?): Boolean {
        val ao = a as? JsObj; val bo = b as? JsObj
        if (ao == null || bo == null) return semanticEqual(a, b)
        fun liveKeys(o: JsObj) = o.keys().filter { o[it] != null && o[it] !== Undef }
        val ka = liveKeys(ao); val kb = liveKeys(bo)
        if (ka.toSet() != kb.toSet()) return false
        return ka.all { semanticEqual(ao[it], bo[it]) }
    }
}
