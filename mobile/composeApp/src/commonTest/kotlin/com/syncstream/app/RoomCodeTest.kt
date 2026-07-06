package com.syncstream.app

import com.syncstream.app.util.RoomCode
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RoomCodeTest {

    @Test
    fun generatedCodesAreValid() {
        repeat(100) {
            val code = RoomCode.generate()
            assertTrue(RoomCode.isValid(code), "Üretilen kod geçersiz: $code")
            assertEquals(RoomCode.LENGTH, code.length)
        }
    }

    @Test
    fun generateIsDeterministicWithSeed() {
        val a = RoomCode.generate(Random(42))
        val b = RoomCode.generate(Random(42))
        assertEquals(a, b)
    }

    @Test
    fun normalizeTrimsAndUppercases() {
        assertEquals("A7K2MP", RoomCode.normalize("  a7k2mp "))
    }

    @Test
    fun ambiguousCharactersAreRejected() {
        // 0, O, 1, I, L alfabede yok — yanlış okunmayı önler.
        assertFalse(RoomCode.isValid("A7K2M0"))
        assertFalse(RoomCode.isValid("A7K2MO"))
        assertFalse(RoomCode.isValid("A7K2M1"))
        assertFalse(RoomCode.isValid("A7K2MI"))
        assertFalse(RoomCode.isValid("A7K2ML"))
    }

    @Test
    fun wrongLengthOrCharsetIsInvalid() {
        assertFalse(RoomCode.isValid(""))
        assertFalse(RoomCode.isValid("A7K2M"))      // kısa
        assertFalse(RoomCode.isValid("A7K2MPX"))    // uzun
        assertFalse(RoomCode.isValid("A7K2M!"))     // geçersiz karakter
        assertTrue(RoomCode.isValid("a7k2mp".uppercase()))
    }
}
