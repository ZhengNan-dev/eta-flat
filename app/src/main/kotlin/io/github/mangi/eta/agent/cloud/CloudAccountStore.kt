package io.github.mangi.eta.agent.cloud

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** 云盘登录 Cookie 存储：Keystore AES-GCM 加密后落私有 SharedPreferences。 */
internal object CloudAccountStore {
    private const val PREFS = "eta_cloud_accounts"
    private const val KEY_ALIAS = "eta_cloud_cookie_key"

    fun cookie(context: Context, platform: String): String? =
        prefs(context).getString(platform, null)?.let { decrypt(it) }
            ?.takeIf { isValidCredential(platform, it) }

    /**
     * 登录凭证形状校验：访客 Cookie 不算登录（旧版误存的也会在这里被判未登录）。
     * 夸克须含非空 __pus/__puus；123 存的是经 user/info 校验过的 Bearer token；
     * 百度须含非空 BDUSS（YunGet 同款判据）。
     */
    fun isValidCredential(platform: String, credential: String): Boolean = when (platform) {
        "quark" -> {
            val pairs = credential.split(';').map { it.trim() }
                .filter { it.contains('=') }
                .associate { it.substringBefore('=') to it.substringAfter('=') }
            !pairs["__pus"].isNullOrBlank() && !pairs["__puus"].isNullOrBlank()
        }
        "pan123" -> credential.startsWith("Bearer ") && credential.length > 20
        "baidu" -> credential.split(';').map { it.trim() }
            .any { it.startsWith("BDUSS=") && it.length > "BDUSS=".length }
        else -> credential.isNotBlank()
    }

    fun saveCookie(context: Context, platform: String, cookie: String) {
        prefs(context).edit().putString(platform, encrypt(cookie)).apply()
    }

    fun clear(context: Context, platform: String) {
        prefs(context).edit().remove(platform).apply()
    }

    fun isLoggedIn(context: Context, platform: String): Boolean = cookie(context, platform) != null

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun secretKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build(),
        )
        return generator.generateKey()
    }

    private fun encrypt(plain: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val iv = cipher.iv
        val encrypted = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(iv + encrypted, Base64.NO_WRAP)
    }

    private fun decrypt(encoded: String): String? = runCatching {
        val raw = Base64.decode(encoded, Base64.NO_WRAP)
        val iv = raw.copyOfRange(0, 12)
        val data = raw.copyOfRange(12, raw.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, iv))
        String(cipher.doFinal(data), Charsets.UTF_8)
    }.getOrNull()
}
