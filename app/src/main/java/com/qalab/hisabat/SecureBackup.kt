package com.qalab.hisabat

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONObject
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Password-based backup encryption.
 * The backup password is never stored; only a Keystore-wrapped derived key is cached locally.
 */
object SecureBackup {
    private const val PREFS = "backup_security"
    private const val ALIAS = "qalab_backup_wrapping_key_v1"
    private const val ITERATIONS = 310_000
    private const val KEY_BYTES = 32
    private const val TAG_BITS = 128
    private const val FORMAT = "qalab-encrypted-backup"
    private const val VERSION = 1

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private fun b64(bytes: ByteArray) = Base64.encodeToString(bytes, Base64.NO_WRAP)
    private fun unb64(value: String) = Base64.decode(value, Base64.NO_WRAP)

    fun isConfigured(ctx: Context): Boolean =
        prefs(ctx).contains("salt") && prefs(ctx).contains("wrapped_key") && prefs(ctx).contains("wrap_iv")

    fun hasCachedKey(ctx: Context): Boolean = isConfigured(ctx) && cachedKey(ctx) != null

    fun setPassword(ctx: Context, password: String) {
        require(password.length >= 10) { "كلمة المرور لازم تكون 10 أحرف على الأقل" }
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val key = derive(password, salt, ITERATIONS)
        cacheKey(ctx, salt, key)
    }

    /** Initializes encryption once, or restores the existing key without changing its salt. */
    fun ensurePassword(ctx: Context, password: String) {
        require(password.length >= 10) { "كلمة المرور لازم تكون 10 أحرف على الأقل" }
        val p = prefs(ctx)
        if (!isConfigured(ctx)) {
            setPassword(ctx, password)
            return
        }
        val salt = unb64(p.getString("salt", null) ?: throw IllegalStateException("إعداد كلمة المرور غير مكتمل"))
        val iterations = p.getInt("iterations", ITERATIONS).coerceIn(100_000, 1_000_000)
        val derived = derive(password, salt, iterations)
        val current = cachedKey(ctx)
        if (current != null && !java.security.MessageDigest.isEqual(current, derived)) {
            throw IllegalArgumentException("كلمة المرور مختلفة عن كلمة مرور النسخ الاحتياطي الحالية")
        }
        if (current == null) cacheKey(ctx, salt, derived)
    }

    /** Initializes encryption once, or restores the existing key without changing its salt. */
    fun ensurePassword(ctx: Context, password: String) {
        require(password.length >= 10) { "كلمة المرور لازم تكون 10 أحرف على الأقل" }
        val p = prefs(ctx)
        if (!isConfigured(ctx)) {
            setPassword(ctx, password)
            return
        }
        val salt = unb64(p.getString("salt", null) ?: throw IllegalStateException("إعداد كلمة المرور غير مكتمل"))
        val iterations = p.getInt("iterations", ITERATIONS).coerceIn(100_000, 1_000_000)
        val derived = derive(password, salt, iterations)
        val current = cachedKey(ctx)
        if (current != null && !java.security.MessageDigest.isEqual(current, derived)) {
            throw IllegalArgumentException("كلمة المرور مختلفة عن كلمة مرور النسخ الاحتياطي الحالية")
        }
        if (current == null) cacheKey(ctx, salt, derived)
    }

    private fun derive(password: String, salt: ByteArray, iterations: Int): ByteArray {
        val spec = PBEKeySpec(password.toCharArray(), salt, iterations, KEY_BYTES * 8)
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    private fun wrappingKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            ).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }

    private fun cacheKey(ctx: Context, salt: ByteArray, rawKey: ByteArray) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, wrappingKey())
        val wrapped = cipher.doFinal(rawKey)
        prefs(ctx).edit()
            .putString("salt", b64(salt))
            .putString("wrap_iv", b64(cipher.iv))
            .putString("wrapped_key", b64(wrapped))
            .putInt("iterations", ITERATIONS)
            .apply()
    }

    private fun cachedKey(ctx: Context): ByteArray? {
        return try {
            val p = prefs(ctx)
            val iv = p.getString("wrap_iv", null) ?: return null
            val wrapped = p.getString("wrapped_key", null) ?: return null
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, wrappingKey(), GCMParameterSpec(TAG_BITS, unb64(iv)))
            cipher.doFinal(unb64(wrapped))
        } catch (_: Exception) { null }
    }

    fun encrypt(ctx: Context, compressedBytes: ByteArray): ByteArray {
        val p = prefs(ctx)
        val salt = unb64(p.getString("salt", null) ?: throw IllegalStateException("فعّل كلمة مرور النسخ الاحتياطي أولاً"))
        val key = cachedKey(ctx) ?: throw IllegalStateException("تعذّر فتح مفتاح النسخ على هذا الجهاز")
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"))
        val encrypted = cipher.doFinal(compressedBytes)
        return JSONObject()
            .put("format", FORMAT)
            .put("version", VERSION)
            .put("kdf", "PBKDF2-HMAC-SHA256")
            .put("iterations", ITERATIONS)
            .put("salt", b64(salt))
            .put("nonce", b64(cipher.iv))
            .put("ciphertext", b64(encrypted))
            .toString().toByteArray(Charsets.UTF_8)
    }

    fun isEncrypted(bytes: ByteArray): Boolean = try {
        JSONObject(bytes.toString(Charsets.UTF_8)).optString("format") == FORMAT
    } catch (_: Exception) { false }

    fun canDecryptWithCachedKey(ctx: Context, envelopeBytes: ByteArray): Boolean = try {
        val envelope = JSONObject(envelopeBytes.toString(Charsets.UTF_8))
        if (envelope.optString("format") != FORMAT) false
        else {
            val backupSalt = unb64(envelope.getString("salt"))
            val localSalt = unb64(prefs(ctx).getString("salt", null) ?: "")
            backupSalt.contentEquals(localSalt) && cachedKey(ctx) != null
        }
    } catch (_: Exception) { false }

    fun decrypt(ctx: Context, envelopeBytes: ByteArray, password: String? = null): ByteArray {
        val envelope = JSONObject(envelopeBytes.toString(Charsets.UTF_8))
        require(envelope.optString("format") == FORMAT) { "صيغة النسخة المشفّرة غير معروفة" }
        require(envelope.optInt("version") == VERSION) { "إصدار التشفير غير مدعوم" }
        require(envelope.optString("kdf") == "PBKDF2-HMAC-SHA256") { "طريقة اشتقاق المفتاح غير مدعومة" }
        val iterations = envelope.getInt("iterations")
        require(iterations in 100_000..1_000_000) { "إعدادات اشتقاق المفتاح غير صالحة" }
        val salt = unb64(envelope.getString("salt"))
        val nonce = unb64(envelope.getString("nonce"))
        val ciphertext = unb64(envelope.getString("ciphertext"))
        val cachedSalt = try { unb64(prefs(ctx).getString("salt", null) ?: "") } catch (_: Exception) { ByteArray(0) }
        val usingPassword = !password.isNullOrEmpty()
        val key = if (!usingPassword && cachedSalt.contentEquals(salt)) {
            cachedKey(ctx) ?: throw IllegalStateException("مفتاح هذا الجهاز غير متاح؛ أدخل كلمة مرور النسخ")
        } else {
            require(usingPassword) { "أدخل كلمة مرور النسخ الاحتياطي" }
            derive(password!!, salt, iterations)
        }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, nonce))
        val plaintext = cipher.doFinal(ciphertext)
        if (usingPassword) cacheKey(ctx, salt, key)
        return plaintext
    }
    fun deriveTelegramAuthToken(email: String, password: String): String {
        require(password.length >= 10) { "كلمة مرور النسخ غير صالحة" }
        val normalized = email.trim().lowercase()
        val salt = java.security.MessageDigest.getInstance("SHA-256")
            .digest(("qalab-telegram-auth-v1|" + normalized).toByteArray(Charsets.UTF_8))
            .copyOf(16)
        return b64(derive(password, salt, ITERATIONS))
    }

    fun cacheTelegramAuthToken(ctx: Context, email: String, password: String) {
        val token = deriveTelegramAuthToken(email, password).toByteArray(Charsets.UTF_8)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, wrappingKey())
        val wrapped = cipher.doFinal(token)
        prefs(ctx).edit()
            .putString("telegram_email", email.trim().lowercase())
            .putString("telegram_wrap_iv", b64(cipher.iv))
            .putString("telegram_wrapped_token", b64(wrapped))
            .apply()
    }

    fun cachedTelegramAuthToken(ctx: Context, email: String): String? {
        return try {
            val p = prefs(ctx)
            if (p.getString("telegram_email", "") != email.trim().lowercase()) return null
            val iv = p.getString("telegram_wrap_iv", null) ?: return null
            val wrapped = p.getString("telegram_wrapped_token", null) ?: return null
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, wrappingKey(), GCMParameterSpec(TAG_BITS, unb64(iv)))
            cipher.doFinal(unb64(wrapped)).toString(Charsets.UTF_8)
        } catch (_: Exception) { null }
    }

}
