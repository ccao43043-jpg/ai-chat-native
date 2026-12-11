package com.aichat.app.plugins.rp

import com.aichat.app.plugins.js.*

/** www/autochar.js 移植：RP 模板首条消息 → 自动生成角色卡（提示词、输出容错解析、系统提示词残留变量清理）。依赖 [RpState.parseSections]。 */
object AutoChar {
    val RP_TEMPLATE_IDS = listOf("t-rp-immersive", "t-rp-narrator", "t-rp-longform")
    private val SKIP_IDS = listOf("t-rp-cardgen")
    private fun s(v: Any?) = if (Js.truthy(v)) Js.str(v) else ""
    private val RP_TAG = Js.re("角色扮演|RP", "i")

    fun isRpTemplate(conv: Any?, templates: List<Any?>?): Boolean {
        val id = conv["templateId"]
        if (!Js.truthy(id) || id in SKIP_IDS) return false
        if (id in RP_TEMPLATE_IDS) return true
        val t = (templates ?: emptyList()).firstOrNull { it["id"] == id }
        return Js.truthy(t) && !Js.truthy(t["skill"]) && ((Js.or(t["tags"], ArrayList<Any?>()) as? List<*>) ?: emptyList<Any?>()).any { Js.test(RP_TAG, Js.str(it)) }
    }
    private val H1 = Js.re("^\\s*-\\s*设定：\\s*[^\\s{]", "m")
    private val H2 = Js.re("【角色卡】\\s*\\n\\s*[^\\s【]")
    private val H3 = Js.re("【主要角色】\\s*\\n([^\\n]+)")
    private val H3b = Js.re("[：:]\\s*[^\\s{]")
    private val COLON = Js.re("[：:]")
    private val H4 = Js.re("主要角色[：:]\\s*([^\\n]+)")
    private val H4b = Js.re("——\\s*[^\\s{]")
    private val H5 = Js.re("【(?:角色设定|人物设定|人设)】\\s*\\n([^\\n【]+)")
    private val BRACES = Js.re("\\{\\{")
    fun hasCharacter(conv: Any?): Boolean {
        val st = conv["plugins"]["rpcache"]["state"]
        if (Js.truthy(st) && ((Js.or(st["blocks"], ArrayList<Any?>()) as? List<*>) ?: emptyList<Any?>()).any { b -> Js.truthy(b) && b["id"] == "character" && Js.trim(s(b["content"])).isNotEmpty() }) return true
        if (Js.truthy(conv) && Js.truthy(conv["autoChar"]) && conv["autoChar"]["status"] == "done") return true
        val sp = s(conv["systemPrompt"])
        fun filled(v: String?) = !v.isNullOrEmpty() && !Js.test(BRACES, v) && Js.trim(v).length >= 2
        if (Js.test(H1, sp)) return true
        if (Js.test(H2, sp)) return true
        Js.match(H3, sp)?.let { m -> if (Js.test(H3b, m[1]!!) && filled(Js.split(COLON, m[1]!!).drop(1).joinToString(":"))) return true }
        Js.match(H4, sp)?.let { m -> if (Js.test(H4b, m[1]!!)) return true }
        Js.match(H5, sp)?.let { m -> if (filled(m[1])) return true }
        return false
    }
    fun mode(settings: Any?): String {
        if (!Js.truthy(settings)) return "auto"
        if (settings["autoCharGen"] == false) return "off"
        val m = settings["autoCharMode"]
        return if (m == "ask" || m == "auto" || m == "off") m as String else "auto"
    }
    fun shouldOffer(conv: Any?, templates: List<Any?>?, settings: Any?): Boolean {
        if (!Js.truthy(conv) || mode(settings) == "off") return false
        if (Js.truthy(conv["autoChar"]) && Js.truthy(conv["autoChar"]["asked"])) return false
        val msgs = (Js.or(conv["messages"], ArrayList<Any?>()) as? List<*>) ?: emptyList<Any?>()
        val us = msgs.filter { it["role"] == "user" && !Js.truthy(it["error"]) && !Js.truthy(it["imageGen"]) }
        if (us.size != 1 || Js.trim(s(us[0]["content"])).isEmpty()) return false
        // 世界里开聊时开场白就是一条 assistant 消息；不能因为有开场白就永远不问。
        // 用「恰好一条用户消息」作为边界：发第二条消息后不再询问，自动生成期间由调用方先落 asked。
        // 世界里开聊用的是沉浸式 RP 模板，但用户也可能换成别的模板；
        // 只要这个对话已经绑定了世界，就该问「要不要生成一个符合这个世界的角色」。
        val rp = isRpTemplate(conv, templates) || worldOf(conv) != null
        return rp && !hasCharacter(conv)
    }
    fun fromUserText(text: Any?): JObj? { val f = parse(text); return if (f != null && Js.truthy(f["character"])) f else null }
    const val FORMAT = "【世界观】\n【角色卡】\n【RP规则】\n【输出格式】\n【示例对白】\n【禁止事项】\n【写作风格】\n【开场白】"
    fun buildPrompt(firstText: Any?, systemPrompt: Any?, skillContent: Any?): String {
        val rules = rulesOf(Scope.FULL, skillContent)
        val story = "\n6. 一次到位：【世界观】除了时代、地点、势力与规则，还要写「- 主线剧情：」（核心冲突、阶段走向、伏笔）和「- 当前局势：」（故事从哪里开始）；【角色卡】写主角之外再列出 2–4 个重要配角 / NPC（姓名、身份、与主角关系、动机）；【RP规则】写明用户扮演的身份；所有内容写成成品，不留任何 {{变量}}、「待定」或需要用户填写的空位。"
        return rules + "\n\n---\n下面是一场角色扮演的设定上下文，请据此直接输出完整 8 段设定。\n硬性要求：\n1. 每段以单独一行的【标题】开头，标题字面与下列完全一致，按顺序输出，不要加序号、不要用 Markdown 标题或代码块；\n2. 段内用「- 」列表；【角色卡】第一行写「- 姓名：xxx」；\n3. 用户首条消息里已经给出的名字、身份、关系、场景必须原样保留，只补全缺失部分，不要改写用户的设定；\n4. 【开场白】写一段符合当前 RP 模板文风、以角色口吻展开的开场；\n5. 不要寒暄、不要解释、不要提问，直接从【世界观】开始输出。" + story + "\n" + BOUNDED_RULES + "\n" + FORMAT +
            (if (Js.truthy(systemPrompt)) "\n\n【当前 RP 模板（系统提示词，供参考，保持一致）】\n" + Js.slice(Js.str(systemPrompt), 0, 6000) else "") +
            "\n\n【用户首条消息】\n" + Js.slice(s(firstText), 0, 6000)
    }
    private const val HEAD_WORDS = "世界观|世界背景|背景设定|世界设定|角色卡|角色设定|人物设定|RP ?规则|扮演规则|规则|输出格式|回复格式|示例对白|示例对话|对白示例|禁止事项|写作风格|文风|开场白|开场"
    private val PLOT_HEAD = Js.re("^\\s{0,3}(?:#{1,4}\\s*)?(?:\\*\\*)?\\s*[【\\[［]\\s*(?:主线)?(?:剧情|剧情大纲|故事大纲|主线|故事线)\\s*[】\\]］]\\s*(?:\\*\\*)?\\s*$")
    private val HEAD = Js.re("^\\s{0,3}(?:#{1,4}\\s*)?(?:(?:\\d{1,2}|[一二三四五六七八九十]{1,2})\\s*[.、)）．]\\s*)?(?:\\*\\*|__)?\\s*[【\\[［〔]?\\s*($HEAD_WORDS)\\s*[】\\]］〕]?\\s*(?:\\*\\*|__)?\\s*(?:[：:]\\s*(?:\\*\\*)?)?\\s*(.*)$", "i")
    private val MARKED = Js.re("[【\\[［〔#]|\\*\\*|__|^\\s*(?:\\d|[一二三四五六七八九十])")
    fun normalize(raw: Any?): String {
        var t = Js.replace(Js.re("<think(?:ing)?>[\\s\\S]*?<\\/think(?:ing)?>", "gi"), s(raw), true, "")
        t = Js.replace(Js.re("^[\\s\\S]*?<\\/think>", "i"), t, false, "")
        t = Js.replace(Js.re("\\r\\n?", "g"), t, true, "\n")
        t = Js.replace(Js.re("^\\s*```[a-z0-9]*\\s*$", "gim"), t, true, "")
        t = t.split("\n").joinToString("\n") { if (Js.test(PLOT_HEAD, it)) "【世界观】\n- 主线剧情：" else it }
        return Js.trim(t.split("\n").joinToString("\n") { line ->
            val m = Js.match(HEAD, line) ?: return@joinToString line
            val rest = Js.replace(Js.re("^\\*\\*\\s*"), m[2] ?: "", false, "")
            val marked = Js.test(MARKED, line.substring(0, line.indexOf(m[1]!!) + 1))
            if (!marked && rest.isNotEmpty()) return@joinToString line
            "【" + Js.replace(Js.re("\\s+", "g"), m[1]!!, true, " ") + "】" + (if (rest.isNotEmpty()) " $rest" else "")
        })
    }
    private val ONLY_CHAR = Js.re("【(?:角色卡|角色设定|人物设定)】([\\s\\S]*?)(?=\\n\\s*【|$)")
    fun parse(raw: Any?): JObj? {
        val t = normalize(raw)
        var f = RpState.parseSections(t)
        if (f == null) {
            val m = Js.match(ONLY_CHAR, t)
            if (m != null && Js.trim(m[1]!!).length >= 20) f = jobj("character" to Js.trim(m[1]!!))
        }
        if (f == null || !Js.truthy(f["character"])) {
            val plain = Js.trim(Js.replace(Js.re("^【[^】]*】.*$", "gm"), t, true, ""))
            if (!t.contains("【") && plain.length >= 40 && Js.test(Js.re("(姓名|名字)[：:]"), plain) && Js.test(Js.re("(性格|外貌|身份|背景)"), plain)) return jobj("character" to plain)
            return null
        }
        return f
    }

    /**
     * 字段级批次解析：一次请求只应该带 1–2 个标题，因此不能再依赖
     * [RpState.parseSections] 的「至少两个非开场白字段」门槛。
     *
     * 这里仍走同一套 [normalize] 容错，只接受本批明确请求的标题，避免模型顺手
     * 多写别的段落污染世界设定。`opening` 不在 [TITLES] 里，但它也是合法批次字段。
     */
    fun parseBatch(raw: Any?, ids: List<String>): JObj {
        val text = normalize(raw)
        val out = JObj()
        for (id in ids.distinct()) {
            val title = TITLES[id] ?: if (id == "opening") "开场白" else id
            val m = Regex("【" + title + "】\\s*([\\s\\S]*?)(?=\\n\\s*【|$)").find(text) ?: continue
            val value = Js.trim(m.groupValues.getOrNull(1).orEmpty())
            if (value.isNotEmpty()) out[id] = value
        }
        // 单字段「角色卡」允许模型省略标题，沿用旧版 JSON/纯文本兜底。
        if (ids == listOf("character") && !Js.truthy(out["character"])) {
            parse(text)?.let { parsed -> if (Js.truthy(parsed["character"])) out["character"] = parsed["character"] }
        }
        return out
    }
    val TITLES = linkedMapOf("world" to "世界观", "character" to "角色卡", "rules" to "RP规则", "format" to "输出格式", "fewshot" to "示例对白", "prohibit" to "禁止事项", "style" to "写作风格")
    fun toPromptAppend(fields: Any?): String =
        "\n\n=== 自动生成的角色卡 ===\n" + TITLES.keys.filter { Js.truthy(fields[it]) }.joinToString("\n\n") { "【" + TITLES[it] + "】\n" + Js.str(fields[it]) }
    private val NAME = Js.re("(?:姓名|名字|角色名|名称)\\s*[：:]\\s*([^\\n，,（(、；;/|]{1,20})")
    fun charName(fields: Any?): String {
        val c = Js.replace(Js.re("\\*\\*|__", "g"), s(if (Js.truthy(fields)) fields["character"] else fields), true, "")
        val m = Js.match(NAME, c) ?: return ""
        return Js.replace(Js.re("[。.\\s]+$"), Js.trim(m[1]!!), false, "")
    }
    private val VAR_LINE = Js.re("^\\s*(?:-\\s*)?(?:[^{}\\n：:]{1,16}[：:]\\s*)?\\{\\{[^{}]*\\}\\}\\s*$")
    private val IS_HEAD = Js.re("^【[^】]+】\\s*$")
    // ---------- 世界作用域（PLAN-AUTOCHAR-WORLD）----------
    /**
     * 已有世界设定的上下文（只读）。
     *
     * 世界里生成角色卡时，它同时是约束（角色必须属于这个世界）和禁区（不许改写世界）：
     * world/rules/style 属于世界，角色只该补「这个人是谁」。
     */
    data class WorldContext(
        val worldId: String = "",
        val worldName: String = "",
        val world: String = "",
        val lore: String = "",
    ) {
        val hasWorld: Boolean get() = world.isNotEmpty() || lore.isNotEmpty()
    }

    /** 生成范围：专场聊天全套 8 段；已经有世界的对话只生成角色卡。 */
    enum class Scope { FULL, CHARACTER_ONLY }

    /** 世界里只该输出这两段——其余段落属于世界，不是角色能决定的。 */
    const val FORMAT_CHARACTER = "【角色卡】\n【示例对白】"

    private val CHAR_ONLY_IDS = listOf("character", "fewshot")

    private const val FULL_RULES = "你是角色卡生成器。把用户的想法整理成可直接角色扮演的完整设定，信息不足时合理补全，" +
        "角色卡写具体可扮演的细节（姓名、年龄性别、外貌、身份、背景经历、性格优缺点、说话方式、喜好禁忌、秘密、人物关系、与用户的关系、目标动机）。"
    private const val CHAR_RULES = "你是角色卡生成器。世界观已经存在，你只负责为它设计一个可以立刻扮演的角色，" +
        "写具体可扮演的细节（姓名、年龄性别、外貌、身份、背景经历、性格优缺点、说话方式、喜好禁忌、秘密、人物关系、与用户的关系、目标动机）。"

    /**
     * 有界 RP 的底线（只在提示词里约束「生成出来的内容」，不涉及解析与落库）。
     *
     * 三条边界缺一不可：代理权（玩家只控制自己）、信息边界（NPC 只知道自己的经历）、
     * 关系推进要有证据。写死在硬性要求里而不是塞进 [FULL_RULES]，
     * 这样即使 Skill 模板替换了规则正文，这几条边界也照样生效。
     */
    private const val BOUNDED_RULES = "7. 【RP规则】必须写死三条边界：玩家只控制自己的角色，NPC 不得替玩家决定行动、台词、情绪或承诺；" +
        "NPC 只知道自己的经历与立场，不得凭空知道秘密、他人私下的对话或尚未发生的事；" +
        "关系（信任、亲密、敌意）的变化必须有已经发生的事件或证据支撑，不能凭好感直接跳级；\n" +
        "8. 【开场白】只把场景和在场 NPC 摆到玩家面前，给玩家留出行动空间：不替玩家行动、不替玩家说话、" +
        "不预设玩家的情绪与决定，也不把玩家提前绑到任何承诺、约定或关系上。"

    /** 世界里只生成角色卡与示例对白，所以同样的边界只能靠对白示范，不能另写规则段、也不能动世界。 */
    private const val BOUNDED_FEWSHOT = "7. 【示例对白】写 2–4 句这个角色自己的台词与动作，示范他的语气与信息边界：" +
        "NPC 只知道自己的经历与立场，不替玩家说话、不写玩家的行动与情绪，也不把尚未发生的好感、承诺或关系进展写进对白；" +
        "这些边界只用对白示范，不要另写一段规则、也不要改动世界设定。\n"

    /** 生成规则：有 Skill 模板就用模板正文，否则按作用域选内置规则。批次提示词与整本提示词共用这一处。 */
    fun rulesOf(scope: Scope, skillContent: Any?): String {
        val s = Js.str(skillContent)
        if (Js.truthy(skillContent) && Js.trim(s).isNotEmpty()) return Js.trim(s)
        return if (scope == Scope.CHARACTER_ONLY) CHAR_RULES else FULL_RULES
    }

    private fun blockText(st: Any?, id: String): String = Js.trim(s(RpState.getBlock(st, id)?.get("content")))

    /** 三条判据任一成立就算「在世界里」：会话绑了 worldId、分层设定里的 world 块有内容、或者带 worldRef。 */
    fun worldOf(conv: Any?): WorldContext? {
        // 三处世界的读法（extras.worldId / blocks.world / worldRef）统一由 WorldResolver 决定，
        // 这里只做形状转换；绑定关系优先于内容，见 WorldResolver 的注释。
        val w = WorldResolver.of(conv) ?: return null
        return WorldContext(w.id, w.name, w.text, w.lore)
    }

    fun scopeOf(conv: Any?): Scope = if (worldOf(conv) != null) Scope.CHARACTER_ONLY else Scope.FULL

    /** 世界里用的提示词：世界是只读约束，只要角色卡（可选示例对白）。 */
    fun buildCharacterPrompt(firstText: Any?, systemPrompt: Any?, world: WorldContext?, skillContent: Any?): String {
        val rules = rulesOf(Scope.CHARACTER_ONLY, skillContent)
        val w = world?.world.orEmpty()
        val lore = world?.lore.orEmpty()
        return rules + "\n\n---\n下面是一场角色扮演，世界观与规则**已经写好**，你只负责为它生成一个角色。\n" +
            (if (w.isNotEmpty()) "\n【已有世界设定（只读，不要改写，也不要复述）】\n" + Js.slice(w, 0, 6000) + "\n" else "") +
            (if (lore.isNotEmpty()) "\n【已有关键设定（只读）】\n" + Js.slice(lore, 0, 2000) + "\n" else "") +
            "硬性要求：\n1. 只输出两段，按顺序，标题字面完全一致、各占一行：\n" + FORMAT_CHARACTER + "\n" +
            "2. 段内用「- 」列表；【角色卡】第一行写「- 姓名：xxx」；\n" +
            "3. 角色必须属于这个世界（时代、地点、势力、规则一致），不要引入世界设定里没有的东西；\n" +
            "4. 绝对不要输出【世界观】【RP规则】【输出格式】【禁止事项】【写作风格】——它们已经存在，改写会打乱世界设定；\n" +
            "5. 角色卡写具体可扮演的细节，不要只写一句标签；\n" +
            "6. 不要寒暄、不要解释、不要提问，直接从【角色卡】开始输出。\n" + BOUNDED_FEWSHOT +
            (if (Js.truthy(systemPrompt)) "\n【当前 RP 模板（系统提示词，供参考，保持一致）】\n" + Js.slice(Js.str(systemPrompt), 0, 3000) else "") +
            "\n\n【用户首条消息】\n" + Js.slice(s(firstText), 0, 6000)
    }

    data class Filtered(val fields: JObj, val dropped: List<String>)

    /** 按作用域过滤 AI 的输出：世界里丢掉 world/rules/format/prohibit/style，记下被丢了什么（便于面板提示）。 */
    fun filterFields(fields: Any?, scope: Scope): Filtered {
        val out = JObj(); val dropped = ArrayList<String>()
        if (!Js.truthy(fields)) return Filtered(out, dropped)
        for (id in TITLES.keys) {
            val v = fields[id]
            if (!Js.truthy(v) || Js.trim(Js.str(v)).isEmpty()) continue
            if (scope == Scope.CHARACTER_ONLY && id !in CHAR_ONLY_IDS) { dropped += TITLES[id] ?: id; continue }
            out[id] = Js.trim(Js.str(v))
        }
        return Filtered(out, dropped)
    }

    data class Applied(val state: JObj, val applied: List<String>, val dropped: List<String>, val status: String)

    /**
     * 把（已过滤的）字段写回分层设定。
     *
     * 世界里默认**不覆盖**已有角色卡（status = "already"）——用户自己写的角色比 AI 猜的可靠；
     * 要覆盖得显式 overwrite = true（面板上的「重新生成角色卡」）。
     */
    fun applyToState(st0: Any?, fields: Any?, scope: Scope, at: Long, overwrite: Boolean = false): Applied {
        val st = RpState.normalizeState(st0)
        val f = filterFields(fields, scope)
        if (f.fields.isEmpty()) return Applied(st, emptyList(), f.dropped, "empty")
        // 只挡住「character」这一块本身；分批生成时，fewshot 不该因为角色卡已存在而被连带丢弃。
        if (scope == Scope.CHARACTER_ONLY && !overwrite && Js.truthy(f.fields["character"]) && blockText(st, "character").isNotEmpty()) {
            return Applied(st, emptyList(), f.dropped, "already")
        }
        var cur = st; val applied = ArrayList<String>()
        for (id in TITLES.keys) {
            val v = f.fields[id] ?: continue
            if (!Js.truthy(v)) continue
            val r = RpState.setBlock(cur, id, v, at)
            @Suppress("UNCHECKED_CAST") val next = r["state"] as? JObj ?: continue
            cur = next
            if (Js.truthy(r["changed"])) applied += TITLES[id] ?: id
        }
        return Applied(cur, applied, f.dropped, if (applied.isEmpty()) "empty" else "applied")
    }
    fun fillLeftovers(sp: Any?, fields: Any?): String {
        val name = charName(fields)
        var t = s(sp)
        if (name.isNotEmpty()) t = Js.replace(Js.re("\\{\\{\\s*(?:角色名|角色|char)\\s*\\}\\}", "gi"), t, true, name)
        t = Js.replace(Js.re("\\{\\{\\s*(?:用户名|用户|user)\\s*\\}\\}", "gi"), t, true, "你")
        t = t.split("\n").filter { !Js.test(VAR_LINE, it) }.joinToString("\n")
        t = Js.replace(Js.re("\\{\\{\\s*[^{}|]+\\|([^{}]+)\\}\\}", "g"), t, true, "$1")
        t = Js.replace(Js.re("\\{\\{[^{}]*\\}\\}", "g"), t, true, "")
        val lines = t.split("\n")
        t = lines.filterIndexed { i, l ->
            if (!Js.test(IS_HEAD, l)) return@filterIndexed true
            for (j in i + 1 until lines.size) { if (Js.test(IS_HEAD, lines[j])) return@filterIndexed false; if (Js.trim(lines[j]).isNotEmpty()) return@filterIndexed true }
            false
        }.joinToString("\n")
        return Js.replace(Js.re("\\n{3,}", "g"), t, true, "\n\n")
    }
}
