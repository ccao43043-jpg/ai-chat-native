package com.aichat.app.ui.common

/*
 * RP 正文分层：把一条助手消息切成「台词 / 动作 / 内心 / 旁白」四类，并识别说话人。
 *
 * 记号约定不是我自己发明的 —— 仓库里的 RP 提示词早就这么要求模型了：
 *   plugins/rp/Worlds.kt:22   「动作放 *星号*；对白用中文引号」
 *   plugins/rp/Worlds.kt:23   fewshot 例：「角色：*把热茶推过去* 「先喝一口。我听着。」」
 *   plugins/rp/AutoCharService.kt:310 「用「角色名：台词」格式」
 *   plugins/rp/RpChapterCore.kt:44    「玩家用【玩家】，角色用【角色】」
 * 主流 RP 客户端（SillyTavern 的 Dialogue Colorizer、MiniTavern 的气泡设置）也是同一套：
 * 引号 = 说话、星号 = 动作、（…）= 内心戏、其余 = 旁白。所以这里按同构规则解析。
 *
 * 三个设计约束：
 *  1) 纯 Kotlin，不碰 Compose —— 好写纯 JVM 单测（app/src/test/.../DialogueTest.kt）；
 *  2) 流式安全：引号/星号还没闭合时必须把已经到达的部分照常切开并渲染，
 *     否则打字过程中台词会一卡一卡地闪成旁白；
 *  3) 不误伤普通聊天：普通聊天（没有显式 RP 上下文）继续用保守的 isDialogue() 闸门，
 *     代码块/表格/列表/中文占比低的回复一律走原来的 MarkdownText，观感一点不变。
 *
 * v1.9.6 之后新增「显式 RP 上下文」：
 *   旧版闸门只看整条消息的中文占比和「有没有 ``` / 标题 / 列表」，一条正常的 RP 短句
 *   （`「嗯。」`、`"Hi."`）或带一个代码块的 RP 消息会被整条挡在分层之外，流式时还会
 *   因为字数增长在中途突然从 Markdown 翻成分层。现在由调用方显式传入 [DialogueContext]：
 *     - [DialogueContext.rpMode] 明确「这是一个 RP 会话」（persona / 消息快照 / 世界书），
 *       闸门据此放宽（不再要求中文占比、不因结构化块整条否决）；
 *     - [DialogueContext.defaultSpeaker] 只是「台上唯一角色」，用来给裸台词认领说话人，
 *       它和 rpMode 是两回事 —— 普通助手也可能有名字，不能仅凭名字就放宽闸门。
 */

/** 一段被识别过角色的正文。 */
sealed interface DlgPart {
    /** 「…」/“…”/"…" 里的台词；speaker 是识别出的说话人，可能为空 */
    data class Speech(val speaker: String?, val text: String) : DlgPart

    /** *…* 包起来的动作、神态、语气 */
    data class Action(val text: String) : DlgPart

    /** （…）/(…) 包起来的内心独白；括号已在解析时剥掉，渲染时补回 */
    data class Inner(val text: String, val speaker: String? = null) : DlgPart

    /** 其余叙述性文字：场景、旁白、过渡句 */
    data class Narration(val text: String) : DlgPart

    /** 代码块 / 表格 / 列表 / 标题等结构化块：仍交给 Markdown 渲染，不参与分层 */
    data class Block(val block: MdBlock) : DlgPart
}

/**
 * 对话渲染的显式上下文。
 *
 * @param rpMode 是否处于「明确的 RP 会话」。为 true 时放宽闸门：支持短句、英文引号台词、
 *        行内「说/问/答」引导的台词，并且只按段落分层、结构化块原样交给 Markdown。
 *        为 false 时完全沿用旧的保守分类器，普通聊天观感不变。
 * @param defaultSpeaker 台上唯一角色的名字（会话 persona / 消息快照）。它只负责给裸台词
 *        认领说话人，**不**代表 RP 模式 —— 普通助手也可能有名字，是否放宽闸门由 [rpMode] 决定。
 */
data class DialogueContext(
    val rpMode: Boolean = false,
    val defaultSpeaker: String? = null,
)

object Dialogue {

    /**
     * 名字字段允许的字符（不含空白、标点与 Markdown 记号，避免把整句话吞成"名字"）。
     *
     * 反引号、井号、竖线这类记号必须排除：行首恰好在行内代码里的
     * `` `林墨：「早。」` `` 不能因为反引号被吞进名字就认出一个说话人。
     */
    private const val NAME_CHARS = """[^\s：:，。、！？；…"'「」『』“”*（）()\[\]`#>|\\~=+<]"""

    private val PLAIN_NAME = Regex("""^($NAME_CHARS{1,16})\s*[：:]""")
    private val BRACKET_NAME = Regex("""^【([^】\n]{1,16})】\s*[：:]""")

    /**
     * 长得像"标签"而不像人名的词。
     *
     * 没有这道闸门，`注意：本回答……`、`结论：……`、`时间：2024 年` 全会被判成
     * 某人在说话，进而套上一个带颜色的气泡 —— 正文里突然冒出彩色块，比不分层还难看。
     */
    private val NOT_NAMES = setOf(
        "我", "你", "他", "她", "它", "我们", "你们", "他们", "她们", "咱", "自己", "大家",
        "注", "备注", "注意", "提示", "例", "例如", "示例", "示例对白", "说明", "总结", "结论",
        "回答", "问题", "答案", "原因", "结果", "背景", "时间", "地点", "人物", "场景",
        "系统", "旁白", "作者", "译者", "格式", "要点", "小结", "正文", "对话", "动作", "内心",
        // 普通回复里最常见的「标签行」：后面跟的是说明文字，不该变成气泡
        "步骤", "方法", "建议", "警告", "重点", "补充", "附注", "摘要", "版本", "参数",
        "输出", "输入", "用法", "命令", "注意点",
        "ooc", "ps", "note", "system", "assistant", "user", "narrator", "tip", "example",
        "hint", "warning", "todo", "step", "steps", "output", "input", "usage", "result",
        "summary", "answer", "question",
    )

    /**
     * 形如「他/她/我 + 说/问/答…」的短语：这是叙述里的「引导语」，不是人名。
     *
     * 若不拦，「她低声说：「别走。」」会被行首的 `名字：` 规则吃成说话人「她低声说」，
     * 台词归属就凭空多了一个不存在的人。拦掉后交给「引号前的说/问/答」规则识别。
     */
    private val SPEECH_LEAD = Regex(
        """^(?:他|她|它|我|你|他们|她们|我们|你们|大家|众人|有人|两人|一个人)?(?:说道|问道|答道|笑道|喊道|叫道|低声说|轻声说|说|问|答|道|喊|叫)$"""
    )

    /** 引号前紧邻的「说/问/答」等引导语（中英），只允许夹标点/空格 */
    private val SPEECH_VERB_BEFORE = Regex(
        """(?:说道|问道|答道|笑道|喊道|叫道|低声说|轻声说|回答|说|问|答|喊|叫|said|asked|replied|answered|whispered|murmured|shouted)\s*[：:，,、]?[ \t]*$""",
        RegexOption.IGNORE_CASE,
    )

    /** 出现在括号里就该当旁白处理的前缀（OOC 场外音，不是角色内心） */
    private val OOC = Regex("""^\s*(ooc|OOC|系统|注|例|提示|player|玩家|说明|旁白)""")

    /** 台词标记：引号后至少两个字 */
    private val HAS_QUOTED = Regex("""[「『“"][^」』”"\n]{2,}""")

    /** 行首就是引号（剧本式排版；正文里顺手引个词不会落在行首） */
    private val QUOTE_AT_LINE_START = Regex("""(?m)^[ \t]*[「『“"]""")

    /** 动作标记：星号夹住非空白内容 */
    private val HAS_ACTION = Regex("""\*[^*\s][^*\n]*\*""")

    /** 说话人前缀 + 紧随其后的台词/动作标记 */
    private val SPEAKER_AT = Regex(
        """(?m)^\s*(?:【([^】\n]{1,16})】|($NAME_CHARS{1,16}))\s*[：:][ \t]*([「『“"*（(])""",
    )

    private val HEADING = Regex("""(?m)^\s*#{1,6}\s""")
    private val BULLET = Regex("""(?m)^\s*[-*+]\s+\S""")
    private val TABLE_SEP = Regex("""\|\s*:?-{2,}""")

    /**
     * 这条消息该不该用对话式渲染。
     *
     * 普通聊天（[DialogueContext.rpMode] = false）：完全沿用旧的保守闸门 ——
     *   - 没有围栏代码块 / 标题 / 列表 / 表格（结构化内容本来就有 Markdown 排版）；
     *   - 中文占比 30% 以上、至少 10 个汉字（英文/混排回复不碰）；
     *   - 并且出现下面任意一种"确实在写对话"的组合：
     *       · 动作 + 引号台词（`*推门进来*「早。」`）
     *       · 「名字：」前缀 + 引号台词或动作（`林墨：「早。」`）
     *       · 行首就是引号的剧本式排版（`「你终于来了。」她转过身。`）
     * 只看"有没有引号"是不行的 —— 技术回复里 `以「幂等」为例`、`所谓“事务”`
     * 到处都是引号，那样会让整篇解释被渲染成小说体。
     *
     * 明确 RP 上下文（[DialogueContext.rpMode] = true）：不再用整条消息的中文占比 /
     * 长度 / 结构化块做闸门。结构化块由 [parts] 原样交给 Markdown，正文按段落分层；
     * 短句/英文台词也因此能在流式的第一个字符就进入分层渲染。
     */
    fun isDialogue(text: String): Boolean = isDialogue(text, DialogueContext())

    fun isDialogue(text: String, context: DialogueContext): Boolean {
        if (!context.rpMode) return conservativeGate(text)
        return text.isNotBlank()
    }

    private fun conservativeGate(text: String): Boolean {
        if (text.length < 12) return false
        if (text.contains("```") || text.contains("~~~")) return false
        if (HEADING.containsMatchIn(text)) return false
        if (BULLET.findAll(text).count() >= 2) return false
        if (TABLE_SEP.containsMatchIn(text)) return false

        val cjk = text.count { it in '\u4e00'..'\u9fff' || it in '\u3400'..'\u4dbf' }
        if (cjk < 10 || cjk * 10 < text.length * 3) return false

        val quoted = HAS_QUOTED.containsMatchIn(text)
        val action = HAS_ACTION.containsMatchIn(text)
        val speaker = hasRealSpeaker(text)
        return when {
            action && quoted -> true
            speaker && (quoted || action) -> true
            QUOTE_AT_LINE_START.containsMatchIn(text) -> true
            else -> false
        }
    }

    /**
     * 切分正文（兼容旧调用）。
     *
     * @param defaultSpeaker 台上唯一角色的名字（会话 persona）。裸台词（没有「名字：」
     *        前缀的引号句）归给它 —— 单角色 RP 是最常见的形态，没有它台词就都是"无名"。
     *
     * 名字**不**代表 RP 模式：普通助手也可能有 persona 名字，仅凭名字就放宽规则会把
     * 正常 Markdown 回复（`注意：「配置」……`、`他喜欢「苹果」`）切成台词气泡。
     * 要 RP 规则请走 [DialogueContext] 重载；这里等价于 `rpMode = false`，即旧解析器行为。
     */
    fun parts(text: String, defaultSpeaker: String? = null): List<DlgPart> =
        parts(text, DialogueContext(defaultSpeaker = defaultSpeaker))

    /**
     * 按显式上下文切分正文。
     *
     * Markdown 保留策略：先按真实的 Markdown 段落切块（[Markdown.segments] +
     * [Markdown.parseSegment]），只对「普通段落」做台词分层；代码块 / 表格 / 列表 / 标题等
     * 结构化块原样包成 [DlgPart.Block] 交给 Markdown 渲染。同一段里段落与结构化块相邻时
     * （`# 标题` 紧跟 `「台词」`），逐块处理而不是整段退化成 Markdown。
     *
     * 围栏代码块既不产出 [DlgPart.Speech]，也不参与说话人收集 —— 代码里的
     * `林墨：「早。」` 只是字符串，不该让本篇凭空多出一个说话人。
     */
    fun parts(text: String, context: DialogueContext): List<DlgPart> {
        if (text.isBlank()) return emptyList()
        val blocks = Markdown.segments(text).flatMap { Markdown.parseSegment(it) }
        // 只在「普通段落」里收集说话人：代码块/列表/表格里的「名字：」不算数。
        val prose = blocks.filterIsInstance<MdBlock.Paragraph>().joinToString("\n") { it.text }
        val known = collectSpeakers(prose, context.defaultSpeaker)
        val out = ArrayList<DlgPart>()
        // 说话人要跨段沿用：Markdown.segments 按空行切段（每次换行分段在小说排版里
        // 极常见），如果每段都从 null 重新开始，「苏晚：（…他倒是会做人。）」
        // 后面紧跟的裸台词就会掉回会话默认角色 —— 同一个人上下两句被染成两种颜色。
        val carry = SpeakerCarry()
        val default = context.defaultSpeaker?.trim()?.takeIf { it.isNotEmpty() }
        for (block in blocks) {
            if (block is MdBlock.Paragraph) {
                // 跨段沿用只在「台上就一个人」时成立。明确 RP 且本篇出现多个具名角色
                // （或当前角色压根不是会话默认角色）时，新段落里的裸台词归属是歧义的 ——
                // 空行之后很可能是另一个人开口，硬接上一段的名字会染色染错人。
                // 这里只清空 carry，不动段内的 cur：同段续写照旧，单角色 RP 也照旧。
                if (context.rpMode && (known.size > 1 || (carry.name != null && carry.name != default))) {
                    carry.name = null
                }
                out += scan(block.text, known, context, carry)
            } else out += DlgPart.Block(block)
        }
        return out
    }

    /** 跨段携带的「当前说话人」（parts 内部用，不对外暴露） */
    private class SpeakerCarry { var name: String? = null }

    /** 扫描过程中的「上一枚 token」，用来判断中句引号是不是台词。 */
    private enum class Tok { NONE, SPEAKER, ACTION, INNER, SPEECH, NARRATION }

    /**
     * 先扫一遍全篇（只看普通段落），收集「确定是说话人」的名字。
     *
     * 为什么要两遍：`林墨：早啊。`（无引号）要不要算台词，取决于林墨在本篇里
     * 有没有真的带引号说过话。一次扫描做不到这个判断，先收集再判定即可。
     *
     * 这份集合同时是「行首前缀能不能当真」的唯一凭据：名字必须在别处带着引号/动作
     * 亮过相（[SPEAKER_AT]），或者是会话默认角色。`注意：`、`步骤：` 这类标签没人作证，
     * 于是既不会被认成说话人，也不会被从正文里吞掉。
     */
    private fun collectSpeakers(prose: String, default: String?): Set<String> {
        val out = LinkedHashSet<String>()
        default?.trim()?.takeIf { it.isNotEmpty() }?.let { out += it }
        for (m in SPEAKER_AT.findAll(prose)) {
            val n = (m.groupValues[1].ifEmpty { m.groupValues[2] }).trim()
            if (isName(n)) out += n
        }
        return out
    }

    /** 有没有「真的是人名」的说话人前缀（闸门用；`注意：` 这类标签不算） */
    private fun hasRealSpeaker(text: String): Boolean = SPEAKER_AT.findAll(text).any {
        isName((it.groupValues[1].ifEmpty { it.groupValues[2] }).trim())
    }

    private fun isName(n: String): Boolean {
        if (n.isEmpty() || n.length > 16) return false
        if (n.lowercase() in NOT_NAMES) return false
        if (SPEECH_LEAD.matches(n)) return false        // 他低声说 / 她问：不是名字
        if (n.all { it.isDigit() }) return false          // 10:30
        if (Regex("""^\d{1,2}$""").matches(n)) return false
        return true
    }

    /**
     * 行首「名字：」前缀的形态识别结果。
     *
     * @param name 形态上像人名的 token（**未**经过 [collectSpeakers] 证实）
     * @param end 冒号之后的位置（吃掉前缀后的扫描起点）
     * @param lineEnd 本行行尾（不含换行符）
     * @param rest 冒号之后到行尾的正文
     * @param hasMarker 正文里带引号/星号/括号标记 —— 说明这句确实在「说什么」
     */
    private class SpeakerHit(
        val name: String,
        val end: Int,
        val lineEnd: Int,
        val rest: String,
        val hasMarker: Boolean,
    )

    /** 在 line start 处识别「名字：」前缀的**形态**；能不能当真由调用方看 known。 */
    private fun speakerAt(text: String, i: Int): SpeakerHit? {
        val head = text.substring(i, minOf(text.length, i + 24))
        val m = BRACKET_NAME.find(head) ?: PLAIN_NAME.find(head) ?: return null
        val name = (m.groups[1]?.value ?: return null).trim()
        if (!isName(name)) return null
        val end = i + m.range.last + 1
        val lineEnd = text.indexOf('\n', end).let { if (it < 0) text.length else it }
        val rest = text.substring(end, lineEnd)
        // 无引号也没有星号时，只有确认过的说话人才能把整句当台词：
        // 否则 `注意：……` 这类标签会被误判（NOT_NAMES 之外还有漏网的可能）。
        return SpeakerHit(name, end, lineEnd, rest, hasMarker(rest))
    }

    private fun hasMarker(s: String) = s.any { it in "「『“\"*（(" }

    private fun isQuoteOpen(c: Char) = c == '「' || c == '『' || c == '“' || c == '"'

    private fun closeQuoteOf(c: Char) = when (c) { '「' -> '」'; '『' -> '』'; '“' -> '”'; else -> '"' }

    /**
     * 动作星号里的「台词」提炼（仅 RP 模式）。
     *
     * `*「等等。」*` 这种把整句台词包进强调星号的写法很常见 —— 星号只是强调，
     * 内容其实是一句对白。这里只认两种形态：
     *   1) 引号出现在 body 开头：`*「等等。」*` / 流式半截 `*「等`；
     *   2) 引号前带「说 / 问 / 答」等引导语：`*她轻声说：「你先走。」*`。
     * 其余一律返回 null（交回原有动作处理），这样 `*他喜欢「苹果」*` 这类被引用的
     * 名词、以及引号前是无关叙述或行内代码的情况，都不会被误当成台词。
     *
     * 返回 null 表示「整段按动作处理」。闭引号之后的尾随文字并入 [DlgPart.Action]。
     */
    private fun starredSpeech(body: String, speaker: String?): List<DlgPart>? {
        if (body.isEmpty()) return null
        if (isQuoteOpen(body[0])) return splitStarQuote(body, 0, speaker)
        // 中段引号：只有紧跟在「说/问/答」引导语后面才算台词，避免把被引用的对象当对白。
        val chars = charArrayOf('「', '『', '“', '"')
        var q = body.indexOfAny(chars)
        while (q >= 0) {
            // 必须带显式的「说：」引导冒号，才能把中段引号当台词；
            // 这样 `*他问「苹果」多少钱*` 这类被引用对象不会被当成对白。
            val cue = body.substring(0, q).trimEnd()
            if ((cue.endsWith('：') || cue.endsWith(':')) && speechVerbBefore(body, q)) {
                val head = cue.trim()
                val tail = splitStarQuote(body, q, speaker) ?: return null
                return (if (head.isNotEmpty()) listOf(DlgPart.Action(head)) else emptyList()) + tail
            }
            q = body.indexOfAny(chars, q + 1)
        }
        return null
    }

    /** 从 [at] 处的开引号切出「台词（+ 尾随动作）」；内容为空时返回 null 以免吞掉原文。 */
    private fun splitStarQuote(body: String, at: Int, speaker: String?): List<DlgPart>? {
        val open = body[at]
        val close = closeQuoteOf(open)
        val end = body.indexOf(close, at + 1)
        // 流式：右引号还没到时，已到的部分照样当台词
        val content = (if (end < 0) body.substring(at + 1) else body.substring(at + 1, end)).trim()
        if (content.isEmpty()) return null
        val out = arrayListOf<DlgPart>(DlgPart.Speech(speaker, content))
        val trailing = if (end < 0) "" else body.substring(end + 1).trim()
        if (trailing.isNotEmpty()) out += DlgPart.Action(trailing)
        return out
    }

    /** 引号前是否紧跟「说/问/答」等引导语（只看当前行） */
    private fun speechVerbBefore(text: String, i: Int): Boolean {
        val start = text.lastIndexOf('\n', i - 1).let { if (it < 0) 0 else it + 1 }
        return SPEECH_VERB_BEFORE.containsMatchIn(text.substring(start, i))
    }

    /** 引号前是否已是句子边界（`她转过身。「…」`）——句号之后的引号通常是台词 */
    private fun sentencePunctBefore(text: String, i: Int): Boolean {
        val start = text.lastIndexOf('\n', i - 1).let { if (it < 0) 0 else it + 1 }
        val before = text.substring(start, i).trimEnd()
        return before.isNotEmpty() && before.last() in "。！？…!?；;"
    }

    private fun scan(text: String, known: Set<String>, ctx: DialogueContext, carry: SpeakerCarry): List<DlgPart> {
        val out = ArrayList<DlgPart>()
        val buf = StringBuilder()
        var i = 0
        // lineLead = 本行还没有出现过非空白 token（用来识别「行首引号」的剧本式排版）
        var lineLead = true
        var innerOk = true
        // 当前的说话人：一旦出现过「名字：」就沿用下去（含跨段）
        // （小说里同一段对话的后续行通常不再重复写名字），没出现过则用 default
        var cur: String? = carry.name
        var prev = Tok.NONE
        val rp = ctx.rpMode
        val default = ctx.defaultSpeaker?.trim()?.takeIf { it.isNotEmpty() }
        // 本篇除默认角色外还有别的具名说话人吗？有的话，来源不明的裸台词就不该硬塞给默认角色。
        val namedOthers: Set<String> = if (default != null) known - default else known

        fun setCur(n: String?) { cur = n; carry.name = n }

        /**
         * 没有局部归属（cur）时的兜底说话人。
         *
         * 台上只有一个角色时归给它（单角色 RP 的常态）；本篇出现过多个具名角色时宁可留空，
         * 让渲染层走中性样式 —— 凭空发明一个说话人，比"没有颜色"更误导读者。
         */
        fun fallbackSpeaker(): String? = cur ?: default?.takeIf { namedOthers.isEmpty() }

        fun flush() {
            val s = buf.toString().trim()
            buf.setLength(0)
            if (s.isNotEmpty()) out += DlgPart.Narration(s)
        }

        while (i < text.length) {
            val c = text[i]

            if (c == '\n') {
                buf.append(c); i++; lineLead = true; innerOk = true; prev = Tok.NONE
                continue
            }

            if (lineLead) {
                if (c == ' ' || c == '\t') { buf.append(c); i++; continue }
                val hit = speakerAt(text, i)
                // 只有本篇证实过的名字（会话默认角色，或在别处带着引号/动作亮过相的名字）
                // 才吃掉行首前缀。`注意：`、`步骤：` 这类标签没人作证，就原样留在旁白里：
                // 既不认成说话人，也不把前缀字符从正文里吞掉。
                if (hit != null && hit.name in known) {
                    flush()
                    setCur(hit.name)
                    lineLead = false
                    if (!hit.hasMarker) {
                        // 「林墨：早啊。」——整行没有引号/动作：名字可信，整行就是它的台词
                        val body = hit.rest.trim()
                        if (body.isNotEmpty()) out += DlgPart.Speech(hit.name, body)
                        i = hit.lineEnd
                        prev = Tok.SPEECH
                    } else {
                        // 有台词/动作标记：前缀只当标签，正文交给下面的扫描器
                        i = hit.end
                        prev = Tok.SPEAKER
                    }
                    continue
                }
                // 行首没有可信的名字前缀：继续按普通字符处理；lineLead 在第一个 token 分支里清零
            }

            when {
                // 反斜杠转义：\* 不当动作记号
                c == '\\' && i + 1 < text.length -> {
                    buf.append(text[i + 1]); i += 2; lineLead = false; prev = Tok.NARRATION
                }

                // 行内代码原样保留：代码里的引号/星号不是台词或动作
                c == '`' -> {
                    var n = 1
                    while (i + n < text.length && text[i + n] == '`') n++
                    val ticks = "`".repeat(n)
                    val end = text.indexOf(ticks, i + n)
                    if (end > 0) { buf.append(text, i, end + n); i = end + n }
                    else { buf.append(ticks); i += n }
                    lineLead = false; prev = Tok.NARRATION
                }

                c == '「' || c == '『' || c == '“' || c == '"' -> {
                    val close = when (c) { '「' -> '」'; '『' -> '』'; '“' -> '”'; else -> '"' }
                    val end = text.indexOf(close, i + 1)
                    // 流式：还没等到右引号时把已到的部分照样当台词渲染
                    val rawEnd = if (end < 0) text.length else end + 1
                    val body = (if (end < 0) text.substring(i + 1) else text.substring(i + 1, end)).trim()
                    val speechPos = !rp || lineLead || prev == Tok.SPEAKER || prev == Tok.ACTION ||
                        prev == Tok.INNER || prev == Tok.SPEECH ||
                        speechVerbBefore(text, i) || sentencePunctBefore(text, i)
                    // 空引号（流式刚打出一个 `「`）也必须原样留下，不能连字符一起吞掉
                    if (!speechPos || body.isEmpty()) {
                        // RP 里中句引号可能只是被引用的名词/对象（`他喜欢「苹果」`）。
                        // 这类保持为旁白，连引号一起原样留下，绝不套台词样式。
                        buf.append(text, i, rawEnd)
                        i = rawEnd
                        lineLead = false; prev = Tok.NARRATION; innerOk = true
                        continue
                    }
                    flush()
                    // 来源不明的多人台词不硬塞给默认角色：由 fallbackSpeaker 统一决定
                    out += DlgPart.Speech(fallbackSpeaker(), body)
                    i = rawEnd
                    lineLead = false; innerOk = true; prev = Tok.SPEECH
                }

                // **粗体**：标记留给行内解析，不要当成一对动作星号
                c == '*' && i + 1 < text.length && text[i + 1] == '*' -> {
                    val end = text.indexOf("**", i + 2)
                    if (end < 0) { buf.append(c); i++ } else { buf.append(text, i, end + 2); i = end + 2 }
                    lineLead = false; prev = Tok.NARRATION
                }

                c == '*' -> {
                    val nx = text.getOrNull(i + 1)
                    // `* 列表项`、孤立的星号、`**` 已在上一条处理：都当普通字符
                    if (nx == null || nx.isWhitespace() || nx == '*') {
                        buf.append(c); i++; lineLead = false; prev = Tok.NARRATION
                    } else {
                        val end = text.indexOf('*', i + 1)
                        val body = (if (end < 0) text.substring(i + 1) else text.substring(i + 1, end)).trim()
                        flush()
                        // 仅 RP 模式：星号里包着的整句台词（`*「等等。」*`）其实是对白，
                        // 不能一律当动作；普通聊天保持原有「整段动作」行为不变。
                        val starred = if (rp) starredSpeech(body, fallbackSpeaker()) else null
                        if (starred != null) {
                            out += starred
                            prev = if (starred.last() is DlgPart.Speech) Tok.SPEECH else Tok.ACTION
                        } else if (body.isNotEmpty()) {
                            out += DlgPart.Action(body)
                            prev = Tok.ACTION
                        } else {
                            prev = Tok.ACTION
                        }
                        i = if (end < 0) text.length else end + 1
                        lineLead = false; innerOk = false
                    }
                }

                (c == '（' || c == '(') && innerOk -> {
                    val close = if (c == '（') '）' else ')'
                    val end = text.indexOf(close, i + 1)
                    val body = if (end < 0) "" else text.substring(i + 1, end).trim()
                    if (end > 0 && body.isNotEmpty() && !OOC.containsMatchIn(body)) {
                        flush()
                        // 内心独白也归当前说话人：`苏晚：（他今天……）「我不冷。」`
                        // 这两句必须同色，否则读者会以为是两个人在想
                        out += DlgPart.Inner(body, fallbackSpeaker())
                        i = end + 1
                        lineLead = false; innerOk = false; prev = Tok.INNER
                    } else { buf.append(c); i++; lineLead = false; prev = Tok.NARRATION }
                }

                else -> {
                    buf.append(c); i++
                    if (!c.isWhitespace()) { lineLead = false; prev = Tok.NARRATION }
                }
            }
        }
        flush()
        return out
    }
}
