package com.iannox.kibo.settings

import com.iannox.kibo.ui.orNull
import java.text.Normalizer
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import java.security.SecureRandom
import org.json.JSONException
import org.json.JSONObject

/** A backup that only its password opens: AES-256 in GCM, which also tells a wrong password and a file that was changed. */
internal class BackupLock private constructor(private val salt: ByteArray, private val nonce: ByteArray, private val rounds: Int, private val sealed: ByteArray) {

    /** What was locked, or null if the [password] is another. Slow on purpose: not for the main thread. */
    fun open(password: String): String? = orNull {
        Cipher.getInstance(CIPHER).run {
            init(Cipher.DECRYPT_MODE, keyOf(password, salt, rounds), GCMParameterSpec(TAG_BITS, nonce))
            doFinal(sealed).toString(Charsets.UTF_8)
        }
    }

    companion object {
        const val MIN_LENGTH = 8
        private const val FORMAT = "kibo-settings-locked"
        private const val CIPHER = "AES/GCM/NoPadding"
        private const val TAG_BITS = 128
        // Each guess costs as many: a password is far easier to guess than a key.
        private const val ROUNDS = 600_000
        // A file made to hang the phone may ask for more.
        private const val MAX_ROUNDS = 5_000_000

        /** Not for the main thread. */
        fun lock(backup: String, password: String): String {
            val salt = ByteArray(16).also(SecureRandom()::nextBytes)
            val cipher = Cipher.getInstance(CIPHER).apply { init(Cipher.ENCRYPT_MODE, keyOf(password, salt, ROUNDS)) }
            val sealed = cipher.doFinal(backup.toByteArray())
            fun text(bytes: ByteArray) = Base64.getEncoder().encodeToString(bytes)
            return JSONObject()
                .put("format", FORMAT).put("version", 1)
                .put("rounds", ROUNDS).put("salt", text(salt)).put("nonce", text(cipher.iv)).put("data", text(sealed))
                .toString(2)
        }

        /** Null if [file] is not one from [lock]. */
        fun of(file: String): BackupLock? {
            val root = try {
                JSONObject(file)
            } catch (_: JSONException) {
                return null
            }
            val rounds = root.optInt("rounds")
            if (root.optString("format") != FORMAT || rounds !in 1..MAX_ROUNDS) return null
            fun bytes(key: String) = Base64.getDecoder().decode(root.optString(key))
            return try {
                BackupLock(bytes("salt"), bytes("nonce"), rounds, bytes("data"))
            } catch (_: IllegalArgumentException) {
                null
            }
        }

        private fun keyOf(password: String, salt: ByteArray, rounds: Int): SecretKeySpec {
            // Another keyboard may write an accent as a sign of its own.
            val written = Normalizer.normalize(password, Normalizer.Form.NFC).toCharArray()
            val key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(PBEKeySpec(written, salt, rounds, 256))
            return SecretKeySpec(key.encoded, "AES")
        }
    }
}
