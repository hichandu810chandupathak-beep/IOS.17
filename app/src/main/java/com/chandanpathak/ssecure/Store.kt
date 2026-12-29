package com.chandanpathak.ssecure

import android.content.Context
import android.os.SystemClock
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

enum class SecretType { PIN, PATTERN, PASSWORD }

/** Saved settings. The secret itself is never stored, only a salted Keystore-bound hash. */
class Store(context: Context) {
    private val prefs = context.getSharedPreferences("s_secure", Context.MODE_PRIVATE)

    val isSetUp: Boolean get() = prefs.contains("hash")

    val type: SecretType
        get() = SecretType.valueOf(prefs.getString("type", SecretType.PIN.name)!!)

    /** true: secret and biometric are both needed. false: either one opens. */
    var needBoth: Boolean
        get() = prefs.getBoolean("need_both", false)
        set(value) = prefs.edit().putBoolean("need_both", value).apply()

    /** "ask", "bio" or "secret": what the lock popup starts with. */
    var startWith: String
        get() = prefs.getString("start_with", "ask")!!
        set(value) = prefs.edit().putString("start_with", value).apply()

    var hideFully: Boolean
        get() = prefs.getBoolean("hide_fully", false)
        set(value) = prefs.edit().putBoolean("hide_fully", value).apply()

    var siren: Boolean
        get() = prefs.getBoolean("siren", true)
        set(value) = prefs.edit().putBoolean("siren", value).apply()

    var capture: Boolean
        get() = prefs.getBoolean("capture", false)
        set(value) = prefs.edit().putBoolean("capture", value).apply()

    /** How often the PIN is asked as a memory check, in days. 0 means never. */
    var remindDays: Int
        get() = prefs.getInt("remind_days", 0)
        set(value) = prefs.edit().putInt("remind_days", value).apply()

    val reminderDue: Boolean
        get() = remindDays > 0 &&
            System.currentTimeMillis() - prefs.getLong("secret_used", 0) > remindDays * 86_400_000L

    fun markSecretUsed() = prefs.edit().putLong("secret_used", System.currentTimeMillis()).apply()

    var pauseForUpi: Boolean
        get() = prefs.getBoolean("pause_upi", true)
        set(value) = prefs.edit().putBoolean("pause_upi", value).apply()

    var upiAdded: Set<String>
        get() = prefs.getStringSet("upi_added", emptySet())!!.toSet()
        set(value) = prefs.edit().putStringSet("upi_added", value).apply()

    var upiRemoved: Set<String>
        get() = prefs.getStringSet("upi_removed", emptySet())!!.toSet()
        set(value) = prefs.edit().putStringSet("upi_removed", value).apply()

    var lockedApps: Set<String>
        get() = prefs.getStringSet("locked", emptySet())!!.toSet()
        set(value) = prefs.edit().putStringSet("locked", value).apply()

    fun saveSecret(type: SecretType, secret: String) {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        prefs.edit()
            .putString("type", type.name)
            .putString("salt", encode(salt))
            .putString("hash", encode(hash(secret, salt)))
            .apply()
    }

    fun matches(secret: String): Boolean {
        val salt = decode(prefs.getString("salt", null) ?: return false)
        val saved = decode(prefs.getString("hash", null) ?: return false)
        return MessageDigest.isEqual(saved, hash(secret, salt))
    }

    /** Creates a new recovery code, shown once. Only its hash is kept. */
    fun newRecoveryCode(): String {
        val letters = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        val random = SecureRandom()
        val code = String(CharArray(12) { letters[random.nextInt(letters.length)] })
        val salt = ByteArray(16).also { random.nextBytes(it) }
        prefs.edit()
            .putString("recovery_salt", encode(salt))
            .putString("recovery_hash", encode(hash(code, salt)))
            .apply()
        return code.chunked(4).joinToString("-")
    }

    fun matchesRecovery(input: String): Boolean {
        val salt = decode(prefs.getString("recovery_salt", null) ?: return false)
        val saved = decode(prefs.getString("recovery_hash", null) ?: return false)
        val code = input.uppercase().filter { it.isLetterOrDigit() }
        return code.isNotEmpty() && MessageDigest.isEqual(saved, hash(code, salt))
    }

    /** Milliseconds left in the cooldown. Data is never wiped, the user only waits. */
    fun waitMillis(): Long {
        val until = prefs.getLong("until", 0)
        val length = prefs.getLong("length", 0)
        var left = until - SystemClock.elapsedRealtime()
        // elapsedRealtime restarts after a reboot: restart the cooldown, never extend it.
        if (left > length) {
            left = length
            prefs.edit().putLong("until", SystemClock.elapsedRealtime() + length).apply()
        }
        return left.coerceAtLeast(0)
    }

    /** Returns the number of wrong tries in a row. */
    fun recordFailure(): Int {
        val count = prefs.getInt("fails", 0) + 1
        val edit = prefs.edit().putInt("fails", count)
        if (count % 5 == 0) {
            val length = (30_000L * (count / 5)).coerceAtMost(300_000L)
            edit.putLong("length", length).putLong("until", SystemClock.elapsedRealtime() + length)
        }
        edit.apply()
        return count
    }

    fun recordSuccess() {
        prefs.edit().remove("fails").remove("until").remove("length").apply()
    }

    private fun hash(secret: String, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(secret.toCharArray(), salt, 60_000, 256)
        val slow = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        return Mac.getInstance("HmacSHA256").run {
            init(deviceKey())
            doFinal(slow)
        }
    }

    private fun deviceKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getKey("s_secure_hmac", null) as SecretKey?)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_HMAC_SHA256, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder("s_secure_hmac", KeyProperties.PURPOSE_SIGN).build())
            generateKey()
        }
    }

    private fun encode(bytes: ByteArray) = Base64.encodeToString(bytes, Base64.NO_WRAP)
    private fun decode(text: String) = Base64.decode(text, Base64.NO_WRAP)
}
