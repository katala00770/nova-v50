package com.nova.app

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** API key phone ke Keystore se encrypt hoti hai (fallback AES-GCM if AndroidKeyStore unavailable). */
object Crypto {
    private const val ALIAS = "nova_key"
    private const val FALLBACK_PREFIX = "aes2:"

    private fun keystoreKeyOrNull(): SecretKey? = try {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey) ?: run {
            val g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            g.init(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build()
            )
            g.generateKey()
        }
    } catch (_: Throwable) {
        null
    }

    private fun fallbackKey(): SecretKey {
        val digest = MessageDigest.getInstance("SHA-256").digest("com.nova.app::nova_key::x32".toByteArray(Charsets.UTF_8))
        return SecretKeySpec(digest, "AES")
    }

    fun enc(s: String): String {
        if (s.isEmpty()) return ""
        val ksKey = keystoreKeyOrNull()
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        return if (ksKey != null) {
            c.init(Cipher.ENCRYPT_MODE, ksKey)
            Base64.encodeToString(c.iv + c.doFinal(s.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
        } else {
            c.init(Cipher.ENCRYPT_MODE, fallbackKey())
            FALLBACK_PREFIX + Base64.encodeToString(c.iv + c.doFinal(s.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
        }
    }

    fun dec(s: String): String {
        if (s.isEmpty()) return ""
        return try {
            val useFallback = s.startsWith(FALLBACK_PREFIX)
            val payload = if (useFallback) s.removePrefix(FALLBACK_PREFIX) else s
            val b = Base64.decode(payload, Base64.NO_WRAP)
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            val k = if (useFallback) fallbackKey() else (keystoreKeyOrNull() ?: return "")
            c.init(Cipher.DECRYPT_MODE, k, GCMParameterSpec(128, b.copyOfRange(0, 12)))
            String(c.doFinal(b.copyOfRange(12, b.size)), Charsets.UTF_8)
        } catch (_: Throwable) {
            ""
        }
    }
}
