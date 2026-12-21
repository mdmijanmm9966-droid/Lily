package com.lily.assistant.data

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Android KeyStore AES-GCM এনক্রিপ্টেড ভল্ট।
 * অ্যাপের সব API Key এবং টোকেন নিরাপদ এনক্রিপ্টেড ফরম্যাটে সংরক্ষণ করে এবং
 * পুরোনো প্লেইনটেক্সট কী থাকলে অটো মাইগ্রেট করে মুছে দেয়।
 */
object SecureKeyVault {
    private const val VAULT_PREFS = "lily_secure_vault"
    private const val KEY_ALIAS = "lily_boss_master_aes_v1"
    private const val PREFIX_KS = "ENC_KS1:"
    private const val PREFIX_FB = "ENC_FB1:"

    @Volatile
    private var appFallbackSecret: SecretKey? = null

    private fun vaultPrefs(ctx: Context): SharedPreferences =
        ctx.applicationContext.getSharedPreferences(VAULT_PREFS, Context.MODE_PRIVATE)

    private fun getOrCreateKeyStoreKey(): SecretKey? {
        return try {
            val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            val existing = ks.getKey(KEY_ALIAS, null) as? SecretKey
            if (existing != null) return existing
            val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            val spec = KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
            gen.init(spec)
            gen.generateKey()
        } catch (_: Exception) {
            null
        }
    }

    private fun getFallbackKey(ctx: Context): SecretKey {
        appFallbackSecret?.let { return it }
        val seed = "${ctx.applicationContext.packageName}|lily_boss_vault_2026"
        val digest = MessageDigest.getInstance("SHA-256").digest(seed.toByteArray(StandardCharsets.UTF_8))
        val key = SecretKeySpec(digest, "AES")
        appFallbackSecret = key
        return key
    }

    private fun encrypt(ctx: Context, plainText: String): String {
        val clean = plainText.trim()
        if (clean.isEmpty()) return ""
        val ksKey = getOrCreateKeyStoreKey()
        if (ksKey != null) {
            try {
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.ENCRYPT_MODE, ksKey)
                val iv = cipher.iv
                val enc = cipher.doFinal(clean.toByteArray(StandardCharsets.UTF_8))
                val combined = ByteArray(1 + iv.size + enc.size)
                combined[0] = iv.size.toByte()
                System.arraycopy(iv, 0, combined, 1, iv.size)
                System.arraycopy(enc, 0, combined, 1 + iv.size, enc.size)
                return PREFIX_KS + Base64.encodeToString(combined, Base64.NO_WRAP)
            } catch (_: Exception) {}
        }
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, getFallbackKey(ctx))
            val iv = cipher.iv
            val enc = cipher.doFinal(clean.toByteArray(StandardCharsets.UTF_8))
            val combined = ByteArray(1 + iv.size + enc.size)
            combined[0] = iv.size.toByte()
            System.arraycopy(iv, 0, combined, 1, iv.size)
            System.arraycopy(enc, 0, combined, 1 + iv.size, enc.size)
            PREFIX_FB + Base64.encodeToString(combined, Base64.NO_WRAP)
        } catch (_: Exception) {
            clean
        }
    }

    private fun decrypt(ctx: Context, stored: String): String {
        if (stored.isBlank()) return ""
        return when {
            stored.startsWith(PREFIX_KS) -> {
                try {
                    val ksKey = getOrCreateKeyStoreKey() ?: return ""
                    val combined = Base64.decode(stored.removePrefix(PREFIX_KS), Base64.NO_WRAP)
                    val ivLen = combined[0].toInt() and 0xFF
                    val iv = combined.copyOfRange(1, 1 + ivLen)
                    val enc = combined.copyOfRange(1 + ivLen, combined.size)
                    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                    cipher.init(Cipher.DECRYPT_MODE, ksKey, GCMParameterSpec(128, iv))
                    String(cipher.doFinal(enc), StandardCharsets.UTF_8)
                } catch (_: Exception) {
                    ""
                }
            }
            stored.startsWith(PREFIX_FB) -> {
                try {
                    val combined = Base64.decode(stored.removePrefix(PREFIX_FB), Base64.NO_WRAP)
                    val ivLen = combined[0].toInt() and 0xFF
                    val iv = combined.copyOfRange(1, 1 + ivLen)
                    val enc = combined.copyOfRange(1 + ivLen, combined.size)
                    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                    cipher.init(Cipher.DECRYPT_MODE, getFallbackKey(ctx), GCMParameterSpec(128, iv))
                    String(cipher.doFinal(enc), StandardCharsets.UTF_8)
                } catch (_: Exception) {
                    ""
                }
            }
            else -> stored.trim()
        }
    }

    fun getSecret(ctx: Context, keyName: String, legacyPrefs: SharedPreferences? = null, legacyKey: String = keyName): String {
        val vp = vaultPrefs(ctx)
        val raw = vp.getString(keyName, "") ?: ""
        if (raw.isNotBlank()) {
            return decrypt(ctx, raw)
        }
        // এককালীন মাইগ্রেশন: পুরোনো আনএনক্রিপ্টেড Prefs থেকে নিরাপদ ভল্টে নিয়ে আসি
        val legacyVal = legacyPrefs?.getString(legacyKey, "")?.trim().orEmpty()
        if (legacyVal.isNotBlank()) {
            putSecret(ctx, keyName, legacyVal)
            legacyPrefs?.edit()?.remove(legacyKey)?.apply()
            return legacyVal
        }
        return ""
    }

    fun putSecret(ctx: Context, keyName: String, value: String, legacyPrefs: SharedPreferences? = null, legacyKey: String = keyName) {
        val clean = value.trim()
        val vp = vaultPrefs(ctx)
        if (clean.isEmpty()) {
            vp.edit().remove(keyName).apply()
        } else {
            vp.edit().putString(keyName, encrypt(ctx, clean)).apply()
        }
        legacyPrefs?.edit()?.remove(legacyKey)?.apply()
    }

    fun isHardwareBacked(): Boolean = getOrCreateKeyStoreKey() != null
}
