package com.pickle.alldocviewer.core

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/**
 * Decodes plain text choosing an encoding that fits Korean documents:
 * BOM first, then strict UTF-8, then EUC-KR / CP949, then Latin-1.
 */
object TextDecoder {

    private val UTF8: Charset = Charsets.UTF_8
    private val UTF16LE: Charset = Charsets.UTF_16LE
    private val UTF16BE: Charset = Charsets.UTF_16BE

    private val EUC_KR: Charset? = runCatching { Charset.forName("EUC-KR") }.getOrNull()
    private val CP949: Charset? = listOf("x-windows-949", "MS949", "windows-949")
        .firstNotNullOfOrNull { name -> runCatching { Charset.forName(name) }.getOrNull() }

    fun decode(bytes: ByteArray): DecodedText {
        if (bytes.isEmpty()) return DecodedText("", "UTF-8")

        // Byte order marks
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
            return DecodedText(String(bytes, 3, bytes.size - 3, UTF8), "UTF-8 (BOM)")
        }
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
            return DecodedText(String(bytes, 2, bytes.size - 2, UTF16LE), "UTF-16 LE")
        }
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
            return DecodedText(String(bytes, 2, bytes.size - 2, UTF16BE), "UTF-16 BE")
        }

        // Heuristic UTF-16 without BOM: many zero bytes on one side.
        if (bytes.size >= 16) {
            var zeroEven = 0
            var zeroOdd = 0
            val sample = minOf(bytes.size, 2048)
            for (i in 0 until sample) {
                if (bytes[i] == 0.toByte()) {
                    if (i % 2 == 0) zeroEven++ else zeroOdd++
                }
            }
            val half = sample / 2
            if (zeroOdd > half * 0.4 && zeroEven < half * 0.1) {
                return DecodedText(String(bytes, UTF16LE), "UTF-16 LE (추정)")
            }
            if (zeroEven > half * 0.4 && zeroOdd < half * 0.1) {
                return DecodedText(String(bytes, UTF16BE), "UTF-16 BE (추정)")
            }
        }

        strictDecode(bytes, UTF8)?.let { return DecodedText(it, "UTF-8") }

        // Only fall back to Korean encodings when high bytes actually appear.
        val hasHighBytes = bytes.any { it.toInt() and 0xFF >= 0x80 }
        if (hasHighBytes) {
            CP949?.let { cs -> strictDecode(bytes, cs)?.let { return DecodedText(it, "CP949") } }
            EUC_KR?.let { cs -> strictDecode(bytes, cs)?.let { return DecodedText(it, "EUC-KR") } }
            strictDecode(bytes, Charset.forName("ISO-8859-1"))?.let { return DecodedText(it, "ISO-8859-1") }
        }

        return DecodedText(String(bytes, UTF8), "UTF-8 (대체 문자 포함)")
    }

    private fun strictDecode(bytes: ByteArray, charset: Charset): String? {
        return try {
            val decoder = charset.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
            decoder.decode(ByteBuffer.wrap(bytes)).toString()
        } catch (e: CharacterCodingException) {
            null
        } catch (e: Exception) {
            null
        }
    }
}
