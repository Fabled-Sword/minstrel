package com.fabledsword.minstrel.auth

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.util.Base64
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals

/**
 * The sealing half of the session vault, with an ordinary JVM AES key in
 * place of the Keystore one (the Keystore has no JVM implementation).
 */
class SealedBoxTest {
    private fun newKey(): SecretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()

    @Test
    fun `round-trips a cookie`() {
        val key = newKey()
        assertEquals("session=abc", SealedBox.open(key, SealedBox.seal(key, "session=abc")))
    }

    @Test
    fun `the stored form does not contain the cookie, and differs every time`() {
        val key = newKey()
        val first = SealedBox.seal(key, "session=abc")
        val second = SealedBox.seal(key, "session=abc")
        assertNotEquals(first, second, "a fresh IV per seal")
        val decoded = String(Base64.getDecoder().decode(first), Charsets.ISO_8859_1)
        assertFalse(decoded.contains("session=abc"), "plaintext visible in the sealed value")
    }

    @Test
    fun `a tampered value does not open`() {
        val key = newKey()
        val bytes = Base64.getDecoder().decode(SealedBox.seal(key, "session=abc"))
        bytes[bytes.size - 1] = (bytes[bytes.size - 1].toInt() xor 1).toByte()
        assertThrows<Exception> { SealedBox.open(key, Base64.getEncoder().encodeToString(bytes)) }
    }

    @Test
    fun `a value sealed under another key does not open`() {
        val sealed = SealedBox.seal(newKey(), "session=abc")
        assertThrows<Exception> { SealedBox.open(newKey(), sealed) }
    }
}
