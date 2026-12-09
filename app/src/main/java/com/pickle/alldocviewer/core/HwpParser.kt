package com.pickle.alldocviewer.core

import java.util.Locale

/**
 * Reads HWP 5.0 (.hwp) documents: OLE2 container -> FileHeader -> BodyText/Section*
 * -> zlib-inflated binary records -> paragraph text.
 */
object HwpParser {

    private const val TAG_PARA_HEADER = 66
    private const val TAG_PARA_TEXT = 67
    private const val TAG_TABLE = 72

    fun parse(source: ByteSource): HtmlDoc {
        val ole = Ole2File.open(source)
        val header = ole.stream("FileHeader")
        val version = header?.let { readVersion(it) }

        val compressed = header?.let { h ->
            val properties = u32(h, 36)
            (properties and 1L) != 0L
        } ?: true

        val sections = ole.streamsUnder("BodyText/").sortedBy { sectionIndex(it.name) }
        if (sections.isEmpty()) {
            val preview = ole.stream("PrvText") ?: ole.stream("PrvImage")
            if (preview != null) {
                val decoded = TextDecoder.decode(preview).text
                return HtmlDoc(
                    title = TextFormats.baseName(source.name),
                    bodyHtml = Html.textToParagraphs(decoded),
                    formatLabel = "한글 문서 (.hwp)",
                    plainText = decoded,
                    notices = listOf("본문 스트림이 없어 미리보기 텍스트를 표시합니다.")
                )
            }
            throw DocumentException("한글 문서의 본문(BodyText)을 찾을 수 없습니다.")
        }

        val sb = StringBuilder()
        val plain = StringBuilder()
        var tables = 0
        var paragraphs = 0
        var inflatedOk = true

        sections.forEachIndexed { index, entry ->
            var raw = ole.read(entry)
            if (compressed) {
                raw = try {
                    Ole2File.inflate(raw)
                } catch (e: Exception) {
                    inflatedOk = false
                    raw
                }
            }
            if (sections.size > 1) sb.append("<div class=\"section-sep\" data-section=\"${index + 1}\"></div>")
            val result = parseRecords(raw)
            tables += result.tableCount
            paragraphs += result.paragraphs.size
            for (paragraph in result.paragraphs) {
                if (paragraph.isBlank()) {
                    sb.append("<p class=\"blank\">&nbsp;</p>")
                } else {
                    sb.append("<p>").append(Html.escape(paragraph.trim())).append("</p>")
                }
                plain.append(paragraph).append('\n')
            }
        }

        if (sb.isEmpty()) sb.append("<p class=\"notice\">본문에서 텍스트를 찾지 못했습니다. (이미지 전용 문서일 수 있습니다.)</p>")

        val notices = ArrayList<String>()
        version?.let { notices.add("HWP ${it.first}.${it.second}") }
        notices.add(if (compressed) "압축 스트림 해제" else "비압축 문서")
        notices.add("문단 ${paragraphs}개")
        if (tables > 0) notices.add("표 ${tables}개(텍스트로 펼쳐 표시)")
        if (!inflatedOk) notices.add("일부 구역을 해제하지 못했습니다")

        return HtmlDoc(
            title = TextFormats.baseName(source.name),
            bodyHtml = sb.toString(),
            formatLabel = "한글 문서 (.hwp)",
            plainText = plain.toString(),
            notices = notices
        )
    }

    private class ParsedSection(val paragraphs: List<String>, val tableCount: Int)

    private fun parseRecords(data: ByteArray): ParsedSection {
        val paragraphs = ArrayList<String>()
        val current = StringBuilder()
        var tables = 0
        var pos = 4 // skip HWPTAG_BEGIN area if present; records start at 0 in most files
        // Find the first plausible record header instead of trusting offset 0.
        if (data.size > 4) {
            val first = u32(data, 0)
            val firstSize = ((first shr 20) and 0xFFF).toInt()
            val firstTag = (first and 0x3FF).toInt()
            if (firstTag in 16..200 && firstSize <= data.size) pos = 0
        }

        while (pos + 4 <= data.size) {
            val header = u32(data, pos)
            val tagId = (header and 0x3FF).toInt()
            val size = ((header shr 20) and 0xFFF).toInt()
            pos += 4
            var length = size
            if (size == 0xFFF) {
                if (pos + 4 > data.size) break
                length = u32(data, pos).toInt()
                pos += 4
            }
            if (length < 0 || pos + length > data.size) break
            when (tagId) {
                TAG_PARA_TEXT -> {
                    val text = readParaText(data, pos, length)
                    current.append(text)
                    if (text.contains('\n')) {
                        paragraphs.add(current.toString())
                        current.setLength(0)
                    }
                }
                TAG_PARA_HEADER -> {
                    if (current.isNotEmpty()) {
                        paragraphs.add(current.toString())
                        current.setLength(0)
                    }
                }
                TAG_TABLE -> tables++
                else -> Unit
            }
            pos += length
        }
        if (current.isNotEmpty()) paragraphs.add(current.toString())
        return ParsedSection(paragraphs, tables)
    }

    private fun readParaText(data: ByteArray, offset: Int, length: Int): String {
        val sb = StringBuilder(length / 2 + 8)
        var i = offset
        val end = offset + length
        while (i + 1 < end) {
            val code = ((data[i].toInt() and 0xFF) or ((data[i + 1].toInt() and 0xFF) shl 8))
            i += 2
            when {
                code == 9 -> sb.append('\t')
                code == 10 -> sb.append('\n')
                code == 13 -> sb.append('\n')
                code < 32 -> {
                    // Inline control character: it occupies 8 UTF-16 units in total.
                    repeat(7) {
                        if (i + 1 < end) i += 2
                    }
                }
                code in 0xD800..0xDBFF -> {
                    // Surrogate pair (emoji, rare Hanja outside BMP).
                    if (i + 1 < end) {
                        val low = ((data[i].toInt() and 0xFF) or ((data[i + 1].toInt() and 0xFF) shl 8))
                        if (low in 0xDC00..0xDFFF) {
                            sb.append(code.toChar()).append(low.toChar())
                            i += 2
                        } else {
                            sb.append('\uFFFD')
                        }
                    }
                }
                else -> sb.append(code.toChar())
            }
        }
        return sb.toString()
    }

    private fun readVersion(header: ByteArray): Pair<Int, Int>? {
        if (header.size < 40) return null
        val value = u32(header, 32)
        // Stored as 0xMMmmPPbb: major.minor.build.revision in BCD-ish nibbles.
        val major = ((value shr 24) and 0xFF).toInt()
        val minor = ((value shr 16) and 0xFF).toInt()
        return major to minor
    }

    private fun sectionIndex(name: String): Int =
        Regex("(\\d+)$").find(name)?.groupValues?.get(1)?.toIntOrNull() ?: 0

    private fun u32(bytes: ByteArray, offset: Int): Long {
        if (offset + 4 > bytes.size) return 0
        return ((bytes[offset].toLong() and 0xFF) or
            ((bytes[offset + 1].toLong() and 0xFF) shl 8) or
            ((bytes[offset + 2].toLong() and 0xFF) shl 16) or
            ((bytes[offset + 3].toLong() and 0xFF) shl 24))
    }

    @Suppress("unused")
    private fun unusedLocale() = Locale.US
}
