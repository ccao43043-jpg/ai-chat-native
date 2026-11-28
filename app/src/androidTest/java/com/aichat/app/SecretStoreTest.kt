package com.aichat.app

import android.content.Context
import android.util.Base64
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.security.KeyStore

/**
 * 真实 SecretStore（AndroidKeyStore + AES/GCM/NoPadding）回环测试，见
 * app/src/main/java/com/aichat/app/SecretStore.java。此前 JVM 与 androidTest 全走 FakeKeyVault，
 * 这里在模拟器上对真实实现做端到端验证。断言以实现真实语义为准：
 *   - put 成功返回 true，密文格式 Base64(iv):Base64(ct) 存入 prefs「s:<name>」（SecretStore.java:47-48）
 *   - get 失败（缺条目 / 密文损坏 / 格式坏 / Base64 非法）一律捕获异常返回 null（SecretStore.java:52-63）
 *   - AndroidKeyStore 密钥别名 aichat_secrets_v1，put 首次调用时生成（SecretStore.java:22,28-39）
 *
 * 不碰生产代码；只读写本测试自建条目（前缀 ss_test_），不调用 clear()、不删 Keystore 别名，
 * 避免破坏模拟器安装里应用自身的密文数据。
 */
@RunWith(AndroidJUnit4::class)
class SecretStoreTest {

    // SecretStore.java:22 的 ALIAS 与 :23 的 PREFS 是 private，测试里按字面量复制（实现改动时应同步改这里）
    private val alias = "aichat_secrets_v1"
    private val prefsName = "aichat_secrets"

    private val ctx get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val prefs get() = ctx.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
    private val created = mutableListOf<String>()

    private fun store() = SecretStore(ctx)

    private fun newName(tag: String): String =
        "ss_test_${tag}_${System.nanoTime()}".also { created.add(it) }

    /** 只清理本测试创建的条目（SecretStore.remove 同时移除 s: 与 o:，SecretStore.java:66） */
    @After
    fun cleanup() {
        val s = store()
        created.forEach { s.remove(it) }
    }

    private fun rawBlob(name: String): String? = prefs.getString("s:$name", null)

    private fun b64(bytes: ByteArray) = Base64.encodeToString(bytes, Base64.NO_WRAP)
    private fun unb64(s: String): ByteArray = Base64.decode(s, Base64.NO_WRAP)

    /** 密钥生成/存在性：put 成功后 AndroidKeyStore 必须有别名，且为 AES SecretKeyEntry */
    @Test
    fun keystoreKeyExistsAndIsAesSecretKeyAfterPut() {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existedBefore = ks.containsAlias(alias) // 应用自身可能已触发过生成（AiChatApp.kt:43）
        val s = store()
        val name = newName("key")
        assertTrue("put 应返回 true", s.put(name, "value-for-key-check"))
        assertTrue("put 成功后 AndroidKeyStore 必须包含别名 $alias（此前=$existedBefore）", ks.containsAlias(alias))
        val entry = ks.getEntry(alias, null)
        assertTrue("条目应为 SecretKeyEntry，实际 $entry", entry is KeyStore.SecretKeyEntry)
        assertEquals("密钥算法应为 AES", "AES", (entry as KeyStore.SecretKeyEntry).secretKey.algorithm)
    }

    /** 加密 → 解密往返：跨 SecretStore 实例、含中文/换行，空串也应是合法值 */
    @Test
    fun putGetRoundTripAcrossInstances() {
        val s = store()
        val name = newName("rt")
        val plain = "sk-abc123!中文🔑\nline2"
        assertTrue("put 应返回 true", s.put(name, plain))
        assertTrue("has 应为 true", s.has(name))
        assertEquals("往返必须还原明文（新实例、同一 Keystore 密钥）", plain, store().get(name))

        // 空串：doFinal 只产出 16 字节 GCM tag，get 应回空串
        val empty = newName("rt-empty")
        assertTrue(s.put(empty, ""))
        assertEquals("空串往返应得空串", "", store().get(empty))

        assertNull("不存在的条目应返回 null", store().get(newName("missing")))
    }

    /** 同明文两次加密密文不同：AndroidKeyStore GCM 每次加密生成随机 IV */
    @Test
    fun samePlaintextTwiceYieldsDifferentIvAndCiphertext() {
        val s = store()
        val name = newName("iv")
        val plain = "same-plaintext"
        assertTrue(s.put(name, plain))
        val blob1 = rawBlob(name) ?: throw AssertionError("put 后 prefs 必须有 s:$name")
        val sep = blob1.indexOf(':')
        assertTrue("blob 应为 Base64(iv):Base64(ct) 两段，实际：$blob1", sep > 0)
        assertTrue(b64(unb64(blob1.substring(0, sep))).isNotEmpty())

        assertTrue(s.put(name, plain)) // 覆盖同一条目，第二次加密
        val blob2 = rawBlob(name) ?: throw AssertionError("第二次 put 后 prefs 必须有 s:$name")
        assertNotEquals("同明文两次加密密文必须不同（IV 随机）", blob1, blob2)
        val iv1 = unb64(blob1.substring(0, blob1.indexOf(':')))
        val iv2 = unb64(blob2.substring(0, blob2.indexOf(':')))
        assertFalse("两次加密的 IV 必须不同", iv1.contentEquals(iv2))
        assertEquals("覆盖写入后 get 仍应解出原明文", plain, store().get(name))
    }

    /**
     * 错误密文解密不崩溃且与实现语义一致：get 捕获一切异常返回 null（SecretStore.java:62）。
     * 直接向 prefs 写入损坏数据（不经过 put），覆盖：
     *   篡改密文末字节 / 篡改 IV（GCM 校验失败）→ null；
     *   无冒号格式（indexOf=-1 → substring 抛异常）→ null；
     *   非法 Base64 → null；格式合法但内容是垃圾 → null。
     */
    @Test
    fun corruptCiphertextReturnsNullWithoutCrash() {
        val s = store()
        val name = newName("corrupt")
        assertTrue(s.put(name, "secret-value"))
        val blob = rawBlob(name) ?: throw AssertionError("put 后 prefs 必须有 s:$name")
        val sep = blob.indexOf(':')
        assertTrue(sep > 0)
        val iv = unb64(blob.substring(0, sep))
        val ct = unb64(blob.substring(sep + 1))
        assertTrue("GCM 密文至少含 16 字节 tag", ct.size >= 16)

        // 1) 篡改密文最后一个字节 → AEADBadTagException → null
        ct[ct.size - 1] = (ct[ct.size - 1].toInt() xor 0x01).toByte()
        prefs.edit().putString("s:$name", b64(iv) + ":" + b64(ct)).commit()
        assertNull("篡改密文必须返回 null，不得崩溃", store().get(name))

        // 2) 篡改 IV → GCM 校验失败 → null
        iv[0] = (iv[0].toInt() xor 0x01).toByte()
        prefs.edit().putString("s:$name", b64(iv) + ":" + b64(ct)).commit()
        assertNull("篡改 IV 必须返回 null，不得崩溃", store().get(name))

        // 3) 格式坏：没有冒号 → enc.indexOf(':') = -1 → substring 抛异常被捕获 → null
        prefs.edit().putString("s:$name", "no-colon-here").commit()
        assertNull("无冒号格式必须返回 null", store().get(name))

        // 4) 非法 Base64 → IllegalArgumentException 被捕获 → null
        prefs.edit().putString("s:$name", "@@@@:%%%%").commit()
        assertNull("非法 Base64 必须返回 null", store().get(name))

        // 5) 格式合法但内容是垃圾（3 字节零 IV + 3 字节假密文）→ null
        prefs.edit().putString("s:$name", "AAAA:AAAA").commit()
        assertNull("垃圾密文必须返回 null", store().get(name))

        // 6) 坏数据清掉后回到「缺条目 → null」语义
        prefs.edit().remove("s:$name").commit()
        assertFalse(s.has(name))
        assertNull(store().get(name))
    }

    /** remove 只影响目标条目，其余密文不受影响 */
    @Test
    fun removeDeletesOnlyTargetEntry() {
        val s = store()
        val a = newName("rm-a")
        val b = newName("rm-b")
        assertTrue(s.put(a, "A"))
        assertTrue(s.put(b, "B"))
        s.remove(a)
        assertFalse("remove 后 has 必须为 false", s.has(a))
        assertNull("remove 后 get 必须为 null", s.get(a))
        assertTrue("remove 不应波及其它条目", s.has(b))
        assertEquals("B", s.get(b))
    }
}
