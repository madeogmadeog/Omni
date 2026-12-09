package com.pickle.alldocviewer.core

/** Reads legacy Word 97-2003 (.doc) binary documents via the OLE2 piece table. */
object LegacyDocParser {

    fun parse(source: ByteSource): HtmlDoc {
        val ole = Ole2File.open(source)
        val wordDoc = ole.stream("WordDocument")
            ?: throw DocumentException("Word 문서 스트림(WordDocument)을 찾을 수 없습니다.")
        if (wordDoc.size < 0x200) throw DocumentException("Word 문서가 손상되었습니다.")

        val magic = u16(wordDoc, 0)
        if (magic != 0xA5EC) {
            return heuristic(wordDoc, source.name)
        }
        val nFib = u16(wordDoc, 2)
        if (nFib < 0x00C1) {
            // Word 6.0/95: no piece table; extract readable text only.
            return heuristic(wordDoc, source.name)
        }

        val flags = u16(wordDoc, 0x0A)
        val tableName = if ((flags and 0x0200) != 0) "1Table" else "0Table"
        val table = ole.stream(tableName) ?: ole.stream("1Table") ?: ole.stream("0Table")
            ?: throw DocumentException("Word 문서의 표 스트림을 찾을 수 없습니다.")

        val ccpText = u32(wordDoc, 0x4C).toInt()
        val fcClx = u32(wordDoc, 0x01A2).toInt()
        val lcbClx = u32(wordDoc, 0x01A6).toInt()
        if (fcClx <= 0 || lcbClx <= 0 || fcClx + lcbClx > table.size) {
            return heuristic(wordDoc, source.name)
        }
        val clx = table.copyOfRange(fcClx, fcClx + lcbClx)
        val pieces = readPieceTable(clx)
        if (pieces.isEmpty()) return heuristic(wordDoc, source.name)

        val text = StringBuilder()
        for (piece in pieces) {
            if (piece.cpEnd <= piece.cpStart) continue
            val chars = piece.cpEnd - piece.cpStart
            if (piece.offset + (if (piece.compressed) chars else chars * 2) > wordDoc.size) continue
            if (piece.compressed) {
                for (i in 0 until chars) {
                    val b = wordDoc[piece.offset + i].toInt() and 0xFF
                    text.append(cp1252(b))
                }
            } else {
                var p = piece.offset
                for (i in 0 until chars) {
                    if (p + 1 >= wordDoc.size) break
                    val code = ((wordDoc[p].toInt() and 0xFF) or ((wordDoc[p + 1].toInt() and 0xFF) shl 8))
                    text.append(code.toChar())
                    p += 2
                }
            }
        }

        val limit = if (ccpText in 1 until text.length) ccpText else text.length
        val raw = text.substring(0, minOf(limit, text.length))
        val cleaned = cleanWordText(raw)
        val html = paragraphsToHtml(cleaned)

        val firstLine = cleaned.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() }?.take(60)
        return HtmlDoc(
            title = firstLine ?: TextFormats.baseName(source.name),
            bodyHtml = if (html.isBlank()) "<p class=\"notice\">본문에서 텍스트를 찾지 못했습니다.</p>" else html,
            formatLabel = "Word 문서 (.doc)",
            plainText = cleaned,
            notices = listOf("Word 97-2003 형식 · ${pieces.size}개 텍스트 조각")
        )
    }

    private class Piece(val cpStart: Int, val cpEnd: Int, val offset: Int, val compressed: Boolean)

    private fun readPieceTable(clx: ByteArray): List<Piece> {
        var p = 0
        var pcdtStart = -1
        var plcSize = 0
        while (p < clx.size) {
            val kind = clx[p].toInt() and 0xFF
            if (kind == 1) {
                if (p + 3 > clx.size) break
                val cb = u16(clx, p + 1)
                p += 3 + cb
            } else if (kind == 2) {
                if (p + 5 > clx.size) break
                plcSize = u32(clx, p + 1).toInt()
                pcdtStart = p + 5
                break
            } else {
                break
            }
        }
        if (pcdtStart < 0 || plcSize < 4 || pcdtStart + plcSize > clx.size) return emptyList()

        // PlcPcd: (n+1) CPs (4 bytes each) then n PCDs (8 bytes each).
        val n = (plcSize - 4) / 12
        if (n <= 0) return emptyList()
        val cps = IntArray(n + 1)
        for (i in 0..n) {
            cps[i] = u32(clx, pcdtStart + i * 4).toInt()
        }
        val pcdBase = pcdtStart + (n + 1) * 4
        val pieces = ArrayList<Piece>(n)
        for (i in 0 until n) {
            val off = pcdBase + i * 8
            if (off + 8 > clx.size) break
            val fcRaw = u32(clx, off + 2).toInt()
            val compressed = (fcRaw and 0x40000000) != 0
            val fc = fcRaw and 0x3FFFFFFF
            val offset = if (compressed) fc / 2 else fc
            pieces.add(Piece(cps[i], cps[i + 1], offset, compressed))
        }
        return pieces
    }

    private fun cleanWordText(raw: String): String {
        val sb = StringBuilder(raw.length)
        var i = 0
        while (i < raw.length) {
            val ch = raw[i]
            when (ch) {
                '\r' -> sb.append('\n')
                '\u000B', '\u000C' -> sb.append('\n')
                '\u0007' -> sb.append(" | ")
                '\u001E' -> sb.append('-')
                '\u0013' -> { // field begin: skip instruction text up to separator
                    var depth = 1
                    i++
                    while (i < raw.length && depth > 0) {
                        if (raw[i] == '\u0013') depth++
                        if (raw[i] == '\u0014') depth--
                        if (raw[i] == '\u0015') depth--
                        i++
                    }
                    continue
                }
                '\u0014', '\u0015', '\u0001', '\u0008', '\u0000', '\u001F' -> Unit
                '\t' -> sb.append('\t')
                else -> sb.append(ch)
            }
            i++
        }
        return sb.toString()
            .replace(Regex("[ \\t]+\\n"), "\n")
            .replace(Regex("\\n{3,}"), "\n\n")
            .trim()
    }

    private fun paragraphsToHtml(text: String): String {
        val sb = StringBuilder()
        text.split('\n').forEach { line ->
            val trimmed = line.trim()
            if (trimmed.isEmpty()) {
                sb.append("<p class=\"blank\">&nbsp;</p>")
            } else {
                sb.append("<p>").append(Html.escape(trimmed)).append("</p>")
            }
        }
        return sb.toString()
    }

    private fun heuristic(bytes: ByteArray, name: String): HtmlDoc {
        val sb = StringBuilder()
        val run = StringBuilder()
        for (b in bytes) {
            val v = b.toInt() and 0xFF
            if (v == 9 || v == 10 || v == 13 || (v in 32..126) || v in 0x80..0xFF) {
                run.append(v.toChar())
            } else {
                if (run.length >= 6) sb.append(run).append('\n')
                run.setLength(0)
            }
        }
        if (run.length >= 6) sb.append(run)
        val text = sb.toString().trim()
        return HtmlDoc(
            title = TextFormats.baseName(name),
            bodyHtml = if (text.isBlank()) "<p class=\"notice\">본문을 추출하지 못했습니다.</p>" else Html.textToParagraphs(text),
            formatLabel = "Word 문서 (.doc)",
            plainText = text,
            notices = listOf("구형 Word 형식이라 텍스트만 추출했습니다.")
        )
    }

    private fun cp1252(byte: Int): Char {
        return when (byte) {
            in 0x80..0x9F -> {
                val table = charArrayOf(
                    '\u20AC', '\u0000', '\u201A', '\u0192', '\u201E', '\u2026', '\u2020', '\u2021',
                    '\u02C6', '\u2030', '\u0160', '\u2039', '\u0152', '\u0000', '\u017D', '\u0000',
                    '\u0000', '\u2018', '\u2019', '\u201C', '\u201D', '\u2022', '\u2013', '\u2014',
                    '\u02DC', '\u2122', '\u0161', '\u203A', '\u0153', '\u0000', '\u017E', '\u0178'
                )
                table[byte - 0x80]
            }
            else -> byte.toChar()
        }
    }

    private fun u16(bytes: ByteArray, offset: Int): Int {
        if (offset + 2 > bytes.size) return 0
        return (bytes[offset].toInt() and 0xFF) or ((bytes[offset + 1].toInt() and 0xFF) shl 8)
    }

    private fun u32(bytes: ByteArray, offset: Int): Long {
        if (offset + 4 > bytes.size) return 0
        return ((bytes[offset].toLong() and 0xFF) or
            ((bytes[offset + 1].toLong() and 0xFF) shl 8) or
            ((bytes[offset + 2].toLong() and 0xFF) shl 16) or
            ((bytes[offset + 3].toLong() and 0xFF) shl 24))
    }
}
