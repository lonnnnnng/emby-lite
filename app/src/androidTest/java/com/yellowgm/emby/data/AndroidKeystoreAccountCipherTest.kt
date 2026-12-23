package com.yellowgm.emby.data

import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class AndroidKeystoreAccountCipherTest {

    @Test
    fun accountCredentialsRoundTripThroughDeviceKeystore() = runBlocking(Dispatchers.Default) {
        // long：测试 APK 使用自己的私有存储，验证设备 Keystore 时不读取或覆盖主应用账号。
        val testContext = InstrumentationRegistry.getInstrumentation().context
        val store = SessionStore(testContext)
        val account = StoredAccount(
            id = "keystore-smoke-account",
            serverUrl = "https://keystore-smoke.invalid",
            userId = "keystore-smoke-user",
            userName = "keystore-smoke-user",
            password = "keystore-smoke-password",
            token = "keystore-smoke-token",
            deviceId = "keystore-smoke-device",
        )

        try {
            store.saveAccounts(listOf(account), account.id)
            assertEquals(account, store.read().accounts.single())
        } finally {
            store.saveAccounts(emptyList(), null)
        }
    }
}
