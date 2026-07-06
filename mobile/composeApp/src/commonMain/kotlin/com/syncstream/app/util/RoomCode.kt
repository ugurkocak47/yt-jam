package com.syncstream.app.util

import kotlin.random.Random

/** Oda katılım kodu üretimi ve doğrulaması. */
object RoomCode {
    /** Karıştırılması kolay karakterler (0/O, 1/I/L) alfabeye alınmaz. */
    const val ALPHABET = "23456789ABCDEFGHJKMNPQRSTUVWXYZ"
    const val LENGTH = 6

    fun generate(random: Random = Random.Default): String =
        buildString(LENGTH) { repeat(LENGTH) { append(ALPHABET[random.nextInt(ALPHABET.length)]) } }

    /** Kullanıcı girişini normalize eder: kırpar ve büyük harfe çevirir. */
    fun normalize(input: String): String = input.trim().uppercase()

    fun isValid(input: String): Boolean {
        val code = input.trim().uppercase()
        return code.length == LENGTH && code.all { it in ALPHABET }
    }
}
