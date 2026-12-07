package com.roc.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.io.InputStream
import java.io.OutputStream
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.CipherInputStream
import javax.crypto.CipherOutputStream
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

object Crypto {
    private const val ALIAS = "konum_db_key"
    private const val PREF = "dbkey"

    /**
     * Veritabanı parolası: 32 rastgele bayt (hex). Kendisi, telefondan dışarı
     * çıkarılamayan bir Android Keystore anahtarıyla şifrelenip saklanır.
     */
    fun dbPassphrase(ctx: Context): String {
        val sp = ctx.getSharedPreferences("secure", Context.MODE_PRIVATE)
        val stored = sp.getString(PREF, null)
        if (stored != null) {
            val raw = Base64.decode(stored, Base64.NO_WRAP)
            val iv = raw.copyOfRange(0, 12)
            val ct = raw.copyOfRange(12, raw.size)
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, keystoreKey(), GCMParameterSpec(128, iv))
            return String(c.doFinal(ct), Charsets.US_ASCII)
        }
        val bytes = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val pass = bytes.joinToString("") { "%02x".format(it) }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, keystoreKey())
        val blob = c.iv + c.doFinal(pass.toByteArray(Charsets.US_ASCII))
        sp.edit().putString(PREF, Base64.encodeToString(blob, Base64.NO_WRAP)).commit()
        return pass
    }

    /** Keystore bozuksa: anahtar uygulamanın özel alanında saklanır (veritabanı yine şifreli). */
    fun fallbackPassphrase(ctx: Context): String {
        val sp = ctx.getSharedPreferences("secure", Context.MODE_PRIVATE)
        sp.getString("dbkey_plain", null)?.let { return it }
        val bytes = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val pass = bytes.joinToString("") { "%02x".format(it) }
        sp.edit().putString("dbkey_plain", pass).commit()
        return pass
    }

    private fun keystoreKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }

    // ---------- Parolalı yedek dosyası ----------
    // Biçim: "KGENC1" + tuz(16) + iv(12) + AES-256-GCM( gzip(CSV) ), anahtar PBKDF2-SHA256

    val MAGIC = "KGENC1".toByteArray(Charsets.US_ASCII)
    private const val ITER = 150_000

    private fun derive(password: String, salt: ByteArray): SecretKeySpec {
        val f = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val k = f.generateSecret(PBEKeySpec(password.toCharArray(), salt, ITER, 256)).encoded
        return SecretKeySpec(k, "AES")
    }

    fun encryptingStream(out: OutputStream, password: String): OutputStream {
        val rnd = SecureRandom()
        val salt = ByteArray(16).also { rnd.nextBytes(it) }
        val iv = ByteArray(12).also { rnd.nextBytes(it) }
        out.write(MAGIC); out.write(salt); out.write(iv)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, derive(password, salt), GCMParameterSpec(128, iv))
        return CipherOutputStream(out, c)
    }

    /** MAGIC okunduktan sonra çağrılır. */
    fun decryptingStream(input: InputStream, password: String): InputStream {
        val salt = ByteArray(16); val iv = ByteArray(12)
        readFully(input, salt); readFully(input, iv)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, derive(password, salt), GCMParameterSpec(128, iv))
        return CipherInputStream(input, c)
    }

    fun readFully(input: InputStream, buf: ByteArray) {
        var off = 0
        while (off < buf.size) {
            val n = input.read(buf, off, buf.size - off)
            if (n < 0) throw java.io.EOFException()
            off += n
        }
    }
}
