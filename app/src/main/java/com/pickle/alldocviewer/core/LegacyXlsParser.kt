package com.pickle.alldocviewer.core

import java.util.Locale

/** Reads legacy Excel 97-2003 (.xls, BIFF8) workbooks without external libraries. */
object LegacyXlsParser {

    private const val BOF = 0x0809
    private const val BOUNDSHEET = 0x0085
    private const val SST = 0x00FC
    private const val CONTINUE = 0x003C
    private const val LABELSST = 0x00FD
    private const val LABEL = 0x0204
    private const val NUMBER = 0x0203
    private const val RK = 0x027E
    private const val MULRK = 0x00BD
    private const val FORMULA = 0x0006
    private const val STRING = 0x0207
    private const val BOOLERR = 0x0205
    private const val MAX_SHEETS = 200
    private const val MAX_ROWS = 20_000
    private const val MAX_COLS = 256

    private class Sheet(val name: String, val position: Int) {
        val rows = LinkedHashMap<Int, LinkedHashMap<Int, String>>()
        var maxRow = -1
        var maxCol = -1
    }

    fun parse(source: ByteSource): HtmlDoc {
        val ole = Ole2File.open(source)
        val stream = ole.stream("Workbook") ?: ole.stream("Book")
            ?: throw DocumentException("Excel 통합 문서 스트림을 찾을 수 없습니다.")

        val sheets = ArrayList<Sheet>()
        val sst = ArrayList<String>()
        var pendingFormulaString: Triple<Sheet, Int, Int>? = null

        // Pass 1: sheet directory + shared string table.
        var pos = 0
        while (pos + 4 <= stream.size) {
            val type = u16(stream, pos)
            val len = u16(stream, pos + 2)
            val start = pos + 4
            if (start + len > stream.size) break
            if (type == BOUNDSHEET && sheets.size < MAX_SHEETS) {
                val streamPos = u32(stream, start).toInt()
                val name = readShortUnicode(stream, start + 6)
                sheets.add(Sheet(name.ifBlank { "시트 ${sheets.size + 1}" }, streamPos))
            } else if (type == SST) {
                val segments = ArrayList<ByteArray>()
                segments.add(stream.copyOfRange(start, start + len))
                var next = start + len
                while (next + 4 <= stream.size && u16(stream, next) == CONTINUE) {
                    val contLen = u16(stream, next + 2)
                    if (next + 4 + contLen > stream.size) break
                    segments.add(stream.copyOfRange(next + 4, next + 4 + contLen))
                    next += 4 + contLen
                }
                pos = next
                sst.addAll(readSst(segments))
                continue
            }
            pos = start + len
        }

        if (sheets.isEmpty()) {
            sheets.add(Sheet("Sheet1", 0))
        }
        val sorted = sheets.sortedBy { it.position }

        // Pass 2: cells.
        pos = 0
        var current = sorted.first()
        while (pos + 4 <= stream.size) {
            val sheetIndex = sorted.indexOfLast { it.position <= pos }
            if (sheetIndex >= 0) current = sorted[sheetIndex]
            val type = u16(stream, pos)
            val len = u16(stream, pos + 2)
            val start = pos + 4
            if (start + len > stream.size) break

            when (type) {
                LABELSST -> {
                    if (len >= 10) {
                        val row = u16(stream, start)
                        val col = u16(stream, start + 2)
                        val index = u32(stream, start + 6).toInt()
                        sst.getOrNull(index)?.let { putCell(current, row, col, it) }
                    }
                }
                LABEL -> {
                    if (len >= 8) {
                        val row = u16(stream, start)
                        val col = u16(stream, start + 2)
                        val text = readUnicodeAt(stream, start + 6, start + len)
                        putCell(current, row, col, text)
                    }
                }
                NUMBER -> {
                    if (len >= 14) {
                        val row = u16(stream, start)
                        val col = u16(stream, start + 2)
                        val value = Double.fromBits(u64(stream, start + 6))
                        putCell(current, row, col, formatNumber(value))
                    }
                }
                RK -> {
                    if (len >= 10) {
                        val row = u16(stream, start)
                        val col = u16(stream, start + 2)
                        val rk = u32(stream, start + 6).toInt()
                        putCell(current, row, col, formatNumber(rkToDouble(rk)))
                    }
                }
                MULRK -> {
                    var p = start + 2
                    val row = u16(stream, start)
                    val lastCol = u16(stream, start + len - 2)
                    var col = u16(stream, start + 2)
                    p = start + 4
                    while (col <= lastCol && p + 6 <= start + len) {
                        val rk = u32(stream, p + 2).toInt()
                        putCell(current, row, col, formatNumber(rkToDouble(rk)))
                        p += 6
                        col++
                    }
                }
                FORMULA -> {
                    if (len >= 20) {
                        val row = u16(stream, start)
                        val col = u16(stream, start + 2)
                        val marker = u16(stream, start + 12)
                        when (marker) {
                            0xFFFF -> {
                                val kind = stream[start + 14].toInt() and 0xFF
                                when (kind) {
                                    0 -> pendingFormulaString = Triple(current, row, col)
                                    1 -> putCell(current, row, col, if ((stream[start + 16].toInt() and 0xFF) != 0) "TRUE" else "FALSE")
                                    2 -> putCell(current, row, col, "#오류")
                                    3 -> Unit
                                    else -> Unit
                                }
                            }
                            else -> {
                                val value = Double.fromBits(u64(stream, start + 6))
                                putCell(current, row, col, formatNumber(value))
                            }
                        }
                    }
                }
                STRING -> {
                    val target = pendingFormulaString
                    if (target != null) {
                        val text = readUnicodeAt(stream, start, start + len)
                        putCell(target.first, target.second, target.third, text)
                        pendingFormulaString = null
                    }
                }
                BOOLERR -> {
                    if (len >= 8) {
                        val row = u16(stream, start)
                        val col = u16(stream, start + 2)
                        val value = stream[start + 6].toInt() and 0xFF
                        val isError = stream[start + 7].toInt() and 0xFF
                        putCell(current, row, col, if (isError != 0) "#오류" else if (value != 0) "TRUE" else "FALSE")
                    }
                }
            }
            pos = start + len
        }

        val sb = StringBuilder()
        val tabs = ArrayList<TocEntry>()
        val plain = StringBuilder()
        sorted.forEachIndexed { index, sheet ->
            val anchor = "sheet-${index + 1}"
            tabs.add(TocEntry(sheet.name, anchor))
            val style = if (index == 0) "" else " style=\"display:none\""
            sb.append("<section class=\"sheet\" id=\"$anchor\" data-sheet=\"$anchor\"$style>")
            sb.append("<h2 class=\"sheet-title\">").append(Html.escape(sheet.name)).append("</h2>")
            if (sheet.rows.isEmpty()) {
                sb.append("<p class=\"notice\">빈 시트입니다.</p>")
            } else {
                sb.append("<div class=\"table-wrap\"><table class=\"grid sheet-grid\">")
                sb.append("<thead><tr><th class=\"row-head\">#</th>")
                for (col in 0..minOf(sheet.maxCol, MAX_COLS - 1)) {
                    sb.append("<th>").append(columnName(col)).append("</th>")
                }
                sb.append("</tr></thead><tbody>")
                for ((rowIndex, row) in sheet.rows) {
                    sb.append("<tr><th class=\"row-head\">").append(rowIndex + 1).append("</th>")
                    for (col in 0..minOf(sheet.maxCol, MAX_COLS - 1)) {
                        val value = row[col] ?: ""
                        val cls = if (value.toDoubleOrNull() != null) " class=\"num\"" else ""
                        sb.append("<td").append(cls).append('>')
                        if (value.isEmpty()) sb.append("&nbsp;") else sb.append(Html.escape(value))
                        sb.append("</td>")
                    }
                    sb.append("</tr>")
                    plain.append(row.values.joinToString("\t")).append('\n')
                }
                sb.append("</tbody></table></div>")
            }
            sb.append("</section>")
        }

        return HtmlDoc(
            title = TextFormats.baseName(source.name),
            bodyHtml = sb.toString(),
            formatLabel = "Excel 통합 문서 (.xls)",
            plainText = plain.toString(),
            tabs = tabs,
            notices = listOf("Excel 97-2003 형식 · 시트 ${sorted.size}개")
        )
    }

    private fun putCell(sheet: Sheet, row: Int, col: Int, value: String) {
        if (row < 0 || col < 0 || col >= MAX_COLS || sheet.rows.size > MAX_ROWS) return
        if (value.isEmpty()) return
        val cells = sheet.rows.getOrPut(row) { LinkedHashMap() }
        cells[col] = value
        if (row > sheet.maxRow) sheet.maxRow = row
        if (col > sheet.maxCol) sheet.maxCol = col
    }

    /** Reads the shared string table across SST + CONTINUE segments. */
    private fun readSst(segments: List<ByteArray>): List<String> {
        val reader = SegmentReader(segments)
        reader.skip(4) // cstTotal
        val unique = reader.u32()
        val count = minOf(unique, 1_000_000).toInt()
        val out = ArrayList<String>(minOf(count, 4096))
        repeat(count) {
            val text = reader.readString() ?: return out
            out.add(text)
        }
        return out
    }

    private class SegmentReader(private val segments: List<ByteArray>) {
        private var seg = 0
        private var pos = 0

        private fun advance() {
            while (seg < segments.size && pos >= segments[seg].size) {
                seg++
                pos = 0
            }
        }

        fun eof(): Boolean {
            advance()
            return seg >= segments.size
        }

        fun u8(): Int {
            advance()
            if (eof()) return 0
            return segments[seg][pos++].toInt() and 0xFF
        }

        fun u16(): Int = u8() or (u8() shl 8)
        fun u32(): Long = u16().toLong() or (u16().toLong() shl 16)

        fun skip(n: Int) {
            var left = n
            while (left > 0 && !eof()) {
                advance()
                if (eof()) return
                val take = minOf(left, segments[seg].size - pos)
                pos += take
                left -= take
            }
        }

        fun atSegmentStart(): Boolean = pos == 0 && seg > 0

        fun readString(): String? {
            if (eof()) return null
            val cch = u16()
            if (cch < 0 || cch > 65535) return null
            val grbit = u8()
            var highByte = (grbit and 0x01) != 0
            val rich = (grbit and 0x08) != 0
            val phonetic = (grbit and 0x04) != 0
            var richRuns = 0
            var extSize = 0
            if (rich) richRuns = u16()
            if (phonetic) extSize = u32().toInt()

            val startSeg = seg
            val sb = StringBuilder(cch)
            for (i in 0 until cch) {
                advance()
                if (seg >= segments.size) break
                if (seg > startSeg && pos == 0) {
                    // Continuation header byte carries the new compression flag.
                    highByte = (segments[seg][pos++].toInt() and 0x01) != 0
                }
                if (pos >= segments[seg].size) continue
                if (highByte) {
                    if (pos + 2 > segments[seg].size) break
                    val code = (segments[seg][pos].toInt() and 0xFF) or ((segments[seg][pos + 1].toInt() and 0xFF) shl 8)
                    pos += 2
                    sb.append(code.toChar())
                } else {
                    val code = segments[seg][pos].toInt() and 0xFF
                    pos++
                    sb.append(code.toChar())
                }
            }
            if (richRuns > 0) skip(richRuns * 4)
            if (extSize > 0) skip(extSize)
            return sb.toString()
        }
    }

    private fun readShortUnicode(bytes: ByteArray, offset: Int): String {
        if (offset + 2 > bytes.size) return ""
        // ShortXLUnicodeString: 1-byte character count, 1-byte flags.
        val cch = bytes[offset].toInt() and 0xFF
        val grbit = bytes[offset + 1].toInt() and 0xFF
        val high = (grbit and 0x01) != 0
        val sb = StringBuilder(cch)
        var p = offset + 2
        for (i in 0 until cch) {
            if (high) {
                if (p + 2 > bytes.size) break
                sb.append(((bytes[p].toInt() and 0xFF) or ((bytes[p + 1].toInt() and 0xFF) shl 8)).toChar())
                p += 2
            } else {
                if (p >= bytes.size) break
                sb.append((bytes[p].toInt() and 0xFF).toChar())
                p++
            }
        }
        return sb.toString()
    }

    private fun readUnicodeAt(bytes: ByteArray, offset: Int, end: Int): String {
        if (offset + 3 > end) return ""
        val cch = u16(bytes, offset)
        val grbit = bytes[offset + 2].toInt() and 0xFF
        val high = (grbit and 0x01) != 0
        val rich = (grbit and 0x08) != 0
        val phonetic = (grbit and 0x04) != 0
        var p = offset + 3
        if (rich) p += 2
        if (phonetic) p += 4
        val sb = StringBuilder(cch)
        for (i in 0 until cch) {
            if (high) {
                if (p + 1 >= end) break
                sb.append(((bytes[p].toInt() and 0xFF) or ((bytes[p + 1].toInt() and 0xFF) shl 8)).toChar())
                p += 2
            } else {
                if (p >= end) break
                sb.append((bytes[p].toInt() and 0xFF).toChar())
                p++
            }
        }
        return sb.toString()
    }

    private fun rkToDouble(rk: Int): Double {
        val divide = (rk and 0x01) != 0
        val isInt = (rk and 0x02) != 0
        var value: Double
        if (isInt) {
            value = (rk shr 2).toDouble()
        } else {
            val bits = (rk.toLong() and 0xFFFFFFFCL) shl 32
            value = Double.fromBits(bits)
        }
        if (divide) value /= 100.0
        return value
    }

    private fun formatNumber(value: Double): String {
        if (value.isNaN() || value.isInfinite()) return ""
        return if (value == value.toLong().toDouble() && kotlin.math.abs(value) < 1e15) {
            value.toLong().toString()
        } else {
            String.format(Locale.US, "%.10f", value).trimEnd('0').trimEnd('.')
        }
    }

    private fun columnName(index: Int): String {
        var n = index + 1
        val sb = StringBuilder()
        while (n > 0) {
            val rem = (n - 1) % 26
            sb.insert(0, ('A' + rem))
            n = (n - 1) / 26
        }
        return sb.toString()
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

    private fun u64(bytes: ByteArray, offset: Int): Long {
        val low = u32(bytes, offset)
        val high = u32(bytes, offset + 4)
        return (high shl 32) or low
    }
}
