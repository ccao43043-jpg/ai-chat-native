package com.aichat.app.plugins.rp

import com.aichat.app.domain.model.Conversation
import com.aichat.app.domain.model.Message
import com.aichat.app.domain.model.Role
import org.junit.Assert.*
import org.junit.Test

class RpEvidenceTest {
    private fun message(id: String, role: Role, content: String, vi: Int = 0): Message =
        Message(id = id, role = role, content = content, vi = vi)

    private fun baseMessages(): List<Message> = listOf(
        message("u", Role.USER, "我把信留给了青禾"),
        message("a", Role.ASSISTANT, "青禾收信。"),
    )

    private fun conversation(
        id: String = "c",
        updatedAt: Long = 1L,
        messages: List<Message> = baseMessages(),
    ): Conversation = Conversation(id, "rp", "p", "m", 1L, updatedAt, messages)

    @Test
    fun stampThenMatchesSameConversation() {
        val conv = conversation()
        val stamp = RpEvidence.stamp(conv)
        assertNotNull("stamp 不应为 null", stamp)
        assertTrue("同一会话的当前证据应匹配", RpEvidence.matches(conv, stamp))
    }

    @Test
    fun appendedMessageKeepsOldStampValid() {
        val conv = conversation()
        val stamp = RpEvidence.stamp(conv)
        val grown = conv.copy(messages = conv.messages + message("u2", Role.USER, "又是一封信。"))
        assertTrue("仅在尾部追加消息时，旧前缀证据应仍有效", RpEvidence.matches(grown, stamp))
        // 追加后的新证据也应匹配其自身
        assertTrue(RpEvidence.matches(grown, RpEvidence.stamp(grown)))
    }

    @Test
    fun editingContentOfSameIdInvalidates() {
        val conv = conversation()
        val stamp = RpEvidence.stamp(conv)
        val edited = conv.copy(
            messages = listOf(conv.messages[0], conv.messages[1].copy(content = "青禾没有收到信。"))
        )
        assertFalse("同一 id 但正文被编辑后，旧证据应失效", RpEvidence.matches(edited, stamp))
    }

    @Test
    fun deletingMessageInvalidates() {
        val conv = conversation()
        val stamp = RpEvidence.stamp(conv)
        val deletedLast = conv.copy(messages = conv.messages.dropLast(1))
        assertFalse("删除尾部消息后，覆盖更长历史的旧证据应失效", RpEvidence.matches(deletedLast, stamp))

        val deletedFirst = conv.copy(messages = conv.messages.drop(1))
        assertFalse("删除头部消息后旧证据应失效", RpEvidence.matches(deletedFirst, stamp))
    }

    @Test
    fun reorderingMessagesInvalidates() {
        val conv = conversation()
        val stamp = RpEvidence.stamp(conv)
        val reordered = conv.copy(messages = conv.messages.reversed())
        assertFalse("消息顺序改变后旧证据应失效", RpEvidence.matches(reordered, stamp))
    }

    @Test
    fun changingConversationIdIsolatesIdenticalMessages() {
        val conv = conversation(id = "c")
        val stamp = RpEvidence.stamp(conv)
        val renamed = conv.copy(id = "different-conv-id")
        assertNotEquals("隔离不同会话", stamp, RpEvidence.stamp(renamed))
        assertFalse("其他会话不能复用相同路径", RpEvidence.matches(renamed, stamp))
    }

    @Test
    fun switchingViWithSameContentInvalidates() {
        val conv = conversation()
        val stamp = RpEvidence.stamp(conv)
        val switched = conv.copy(
            messages = listOf(conv.messages[0], conv.messages[1].copy(vi = 1))
        )
        assertNotEquals("vi 属于消息身份，切换后 stamp 应变化", stamp, RpEvidence.stamp(switched))
        assertFalse("相同正文切换 vi（不同分支）后旧证据应失效", RpEvidence.matches(switched, stamp))
    }

    @Test
    fun changingUpdatedAtMetadataDoesNotInvalidate() {
        val conv = conversation()
        val stamp = RpEvidence.stamp(conv)
        val touched = conv.copy(updatedAt = 9_999_999L)
        assertEquals("updatedAt 等元数据不参与消息路径证据", stamp, RpEvidence.stamp(touched))
        assertTrue("仅 updatedAt 变化时证据仍应有效", RpEvidence.matches(touched, stamp))
    }

    @Test
    fun legacyNullStampIsAccepted() {
        assertTrue("stamp == null 表示旧无证据数据，应保留为 true", RpEvidence.matches(conversation(), null))
    }

    @Test
    fun emptyStampIsRejected() {
        assertFalse("空串证据应被拒绝", RpEvidence.matches(conversation(), ""))
    }

    @Test
    fun unknownStampIsRejected() {
        val conv = conversation()
        assertFalse("无法识别的证据应被拒绝", RpEvidence.matches(conv, "not-a-real-stamp"))
        val tampered = RpEvidence.stamp(conv) + "|extra"
        assertFalse("被篡改/追加垃圾的证据应被拒绝", RpEvidence.matches(conv, tampered))
    }

    @Test
    fun divergingBranchDoesNotReuseFullEvidence() {
        val conv = conversation()
        val branchA = conv.copy(
            messages = conv.messages + message("a2", Role.ASSISTANT, "结局甲。")
        )
        val branchB = conv.copy(
            messages = conv.messages + message("a2", Role.ASSISTANT, "结局乙。")
        )
        val stampA = RpEvidence.stamp(branchA)
        assertTrue(RpEvidence.matches(branchA, stampA))
        assertFalse("共享前缀但后续分支不同，不应复用完整证据", RpEvidence.matches(branchB, stampA))
    }
}
