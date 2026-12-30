package com.iannox.kibo.settings

import com.iannox.kibo.ui.orNull
import java.io.FilterOutputStream
import java.io.OutputStream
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
    fun open(password: String): String? = orNull { Key.of(password, salt, rounds) }?.let(::open)

    /** Null too if it was locked with another [key]. */
    fun open(key: Key): String? = if (!key.salt.contentEquals(salt) || key.rounds != rounds) null else orNull {
        Cipher.getInstance(CIPHER).run {
            init(Cipher.DECRYPT_MODE, key.secret, GCMParameterSpec(TAG_BITS, nonce))
            doFinal(sealed).toString(Charsets.UTF_8)
        }
    }

    /** The data goes straight to [output]: as a text it would take the memory of the whole backup twice more. */
    fun writeTo(output: OutputStream) {
        val head = JSONObject()
            .put("format", FORMAT).put("version", 1)
            .put("rounds", rounds).put("salt", text(salt)).put("nonce", text(nonce))
            .toString(2).removeSuffix("\n}")
        output.write("$head,\n  \"data\": \"".toByteArray())
        // Closed only to have it write the last characters.
        Base64.getEncoder().wrap(object : FilterOutputStream(output) {
            override fun write(from: ByteArray, at: Int, length: Int) = out.write(from, at, length)
            override fun close() = Unit
        }).use { it.write(sealed) }
        output.write("\"\n}".toByteArray())
    }

    /** What a password comes to. Backups made with nobody there to write it need this, which does not tell it. */
    class Key private constructor(val salt: ByteArray, val rounds: Int, val secret: SecretKeySpec) {

        fun stored(): String = listOf(rounds.toString(), text(salt), text(secret.encoded)).joinToString(SEP)

        companion object {
            private const val SEP = ":"

            /** Slow on purpose: not for the main thread. */
            fun of(password: String, salt: ByteArray = ByteArray(16).also(SecureRandom()::nextBytes), rounds: Int = ROUNDS): Key {
                // Another keyboard may write an accent as a sign of its own.
                val written = Normalizer.normalize(password, Normalizer.Form.NFC).toCharArray()
                val key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(PBEKeySpec(written, salt, rounds, 256))
                return Key(salt, rounds, SecretKeySpec(key.encoded, "AES"))
            }

            /** One that was [stored]. */
            fun from(stored: String): Key? = orNull {
                val (rounds, salt, secret) = stored.split(SEP)
                Key(bytes(salt), rounds.toInt(), SecretKeySpec(bytes(secret), "AES"))
            }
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

        private fun text(bytes: ByteArray) = Base64.getEncoder().encodeToString(bytes)
        private fun bytes(text: String) = Base64.getDecoder().decode(text)

        /** Not for the main thread. */
        fun lock(backup: String, key: Key): BackupLock {
            val cipher = Cipher.getInstance(CIPHER).apply { init(Cipher.ENCRYPT_MODE, key.secret) }
            val sealed = cipher.doFinal(backup.toByteArray())
            return BackupLock(key.salt, cipher.iv, key.rounds, sealed)
        }

        /** Null if [file] is not one from [writeTo]. */
        fun of(file: String): BackupLock? {
            val root = try {
                JSONObject(file)
            } catch (_: JSONException) {
                return null
            }
            val rounds = root.optInt("rounds")
            if (root.optString("format") != FORMAT || rounds !in 1..MAX_ROUNDS) return null
            fun field(key: String) = bytes(root.optString(key))
            return try {
                BackupLock(field("salt"), field("nonce"), rounds, field("data"))
            } catch (_: IllegalArgumentException) {
                null
            }
        }
    }
}
