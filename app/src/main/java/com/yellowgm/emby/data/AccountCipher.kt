package com.yellowgm.emby.data

import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import java.security.GeneralSecurityException
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal interface SecretKeySource {
    fun encryptionKey(): SecretKey
    fun decryptionKey(): SecretKey
}

internal interface AccountCipher {
    fun encrypt(plaintext: String): String
    fun decrypt(ciphertext: String): String
}

internal class AccountCipherException(message: String, cause: Throwable? = null) :
    IllegalStateException(message, cause)

/** long：密文带格式版本与认证标签，遇到未知格式或篡改时必须拒绝回退到明文。 */
internal class AesGcmAccountCipher(private val keys: SecretKeySource) : AccountCipher {

    override fun encrypt(plaintext: String): String = try {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, keys.encryptionKey())
        // long：IV 与密文一同持久化，AAD 固定账号用途以拒绝跨用途替换密文。
        cipher.updateAAD(ASSOCIATED_DATA)
        val encrypted = cipher.doFinal(plaintext.toByteArray(StandardCharsets.UTF_8))
        val payload = ByteBuffer.allocate(cipher.iv.size + encrypted.size)
            .put(cipher.iv)
            .put(encrypted)
            .array()
        "$VERSION${Base64.getEncoder().encodeToString(payload)}"
    } catch (error: GeneralSecurityException) {
        throw AccountCipherException("账号信息加密失败", error)
    } catch (error: IllegalStateException) {
        throw AccountCipherException("账号信息加密失败", error)
    }

    override fun decrypt(ciphertext: String): String = try {
        if (!ciphertext.startsWith(VERSION)) {
            throw AccountCipherException("账号数据加密格式不受支持；原数据已保留")
        }
        val payload = Base64.getDecoder().decode(ciphertext.removePrefix(VERSION))
        if (payload.size <= IV_LENGTH + TAG_LENGTH_BYTES) {
            throw AccountCipherException("账号数据格式无效；原数据已保留")
        }
        val buffer = ByteBuffer.wrap(payload)
        val iv = ByteArray(IV_LENGTH).also(buffer::get)
        val encrypted = ByteArray(buffer.remaining()).also(buffer::get)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, keys.decryptionKey(), GCMParameterSpec(TAG_LENGTH_BITS, iv))
        cipher.updateAAD(ASSOCIATED_DATA)
        String(cipher.doFinal(encrypted), StandardCharsets.UTF_8)
    } catch (error: AccountCipherException) {
        throw error
    } catch (error: Exception) {
        // long：认证标签、密钥或格式不匹配时拒绝回退到空账号，避免后续保存覆盖原数据。
        throw AccountCipherException("本地账号数据无法解密；原数据已保留，请重试或联系维护者", error)
    }

    private companion object {
        const val VERSION = "v1:"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_LENGTH = 12
        const val TAG_LENGTH_BITS = 128
        const val TAG_LENGTH_BYTES = TAG_LENGTH_BITS / 8
        val ASSOCIATED_DATA = "com.yellowgm.emby/accounts/v1".toByteArray(StandardCharsets.UTF_8)
    }
}
