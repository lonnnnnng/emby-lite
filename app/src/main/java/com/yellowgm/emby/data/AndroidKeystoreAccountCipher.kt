package com.yellowgm.emby.data

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/** long：密钥只在 Keystore 中生成；解密找不到原密钥时不创建新密钥覆盖旧账号。 */
internal class AndroidKeystoreAccountCipher : AccountCipher by AesGcmAccountCipher(AndroidAccountKeySource())

private class AndroidAccountKeySource : SecretKeySource {
    @Synchronized
    override fun encryptionKey(): SecretKey {
        val store = loadStore()
        (store.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE).run {
            init(
                KeyGenParameterSpec.Builder(
                    KEY_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .setRandomizedEncryptionRequired(true)
                    .build(),
            )
            generateKey()
        }
    }

    @Synchronized
    override fun decryptionKey(): SecretKey =
        (loadStore().getKey(KEY_ALIAS, null) as? SecretKey)
            ?: throw AccountCipherException("本地账号加密密钥不存在；原数据已保留")

    private fun loadStore(): KeyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "emby_lite_accounts_aes_gcm_v1"
    }
}
