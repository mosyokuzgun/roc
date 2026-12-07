package com.roc.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

class CryptoTest {
    private val csv = "time,lat,lon\n" + (0 until 2000).joinToString("\n") { "2026-11-30T10:00:${it % 60}Z,41.0,29.0" }

    private fun encrypt(pw: String): ByteArray {
        val bos = ByteArrayOutputStream()
        GZIPOutputStream(Crypto.encryptingStream(bos, pw)).bufferedWriter().use { it.write(csv) }
        return bos.toByteArray()
    }

    private fun decrypt(data: ByteArray, pw: String): String {
        val ins = ByteArrayInputStream(data)
        val magic = ByteArray(Crypto.MAGIC.size); Crypto.readFully(ins, magic)
        assertTrue(magic.contentEquals(Crypto.MAGIC))
        return GZIPInputStream(Crypto.decryptingStream(ins, pw)).bufferedReader().readText()
    }

    @Test fun roundTrip() {
        val enc = encrypt("gizli-parola")
        assertFalse(String(enc, Charsets.ISO_8859_1).contains("41.0"))
        assertEquals(csv, decrypt(enc, "gizli-parola"))
    }

    @Test fun wrongPasswordFails() {
        val enc = encrypt("dogru")
        val failed = try { decrypt(enc, "yanlis"); false } catch (e: Exception) { true }
        assertTrue(failed)
    }

    @Test fun noteMatchesStop() {
        val stop = Stop(41.0, 29.0, 1000, 5000)
        assertTrue(Note(1, 1000, 5000, 41.0005, 29.0, null, "x").belongsTo(stop))
        assertFalse(Note(1, 6000, 9000, 41.0, 29.0, null, "x").belongsTo(stop))
        assertFalse(Note(1, 1000, 5000, 41.01, 29.0, null, "x").belongsTo(stop))
    }
}
