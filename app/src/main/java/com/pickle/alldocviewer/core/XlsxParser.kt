package com.pickle.alldocviewer.core

import org.w3c.dom.Element
import java.util.Locale

/** Reads .xlsx workbooks: sheets, shared strings, basic number/date formatting. */
object XlsxParser {

    private data class SheetRef(val name: String, val relId: String?, val target: String?)

    fun parse(source: ByteSource): HtmlDoc {
        val zip = ZipArchive.read(source)
        val workbook = zip.findFirst("xl/workbook.xml")
            ?: throw DocumentException("Excel 통합 문서(xl/workbook.xml)를 찾을 수 없습니다.")

        val sharedStrings = readSharedStrings(zip)
        val styleFormats = readStyles(zip)
        val rels = readRels(zip, "xl/_rels/workbook.xml.rels")

        val wbDom = Dom.parse(workbook.bytes)
        val sheetElements = Dom.descendants(wbDom.documentElement, "sheet")
        val sheets = ArrayList<SheetRef>()
        for ((index, sheet) in sheetElements.withIndex()) {
            val name = Dom.attr(sheet, "name") ?: "시트 ${index + 1}"
            val relId = listOf("id", "r:id", "relationshipId")
                .mapNotNull { attr -> Dom.attr(sheet, attr) }
                .firstOrNull()
            val target = relId?.let { rels[it] }
            sheets.add(SheetRef(name, relId, target))
        }
        if (sheets.isEmpty()) {
            sheets.add(SheetRef("Sheet1", null, "worksheets/sheet1.xml"))
        }

        val sb = StringBuilder()
        val tabs = ArrayList<TocEntry>()
        val plain = StringBuilder()

        sheets.forEachIndexed { index, sheet ->
            val path = resolveSheetPath(sheet.target, index)
            val entry = zip.findFirst(path, "xl/$path") ?: return@forEachIndexed
            val anchor = "sheet-${index + 1}"
            val containerStyle = if (index == 0) "" else " style=\"display:none\""
            tabs.add(TocEntry(sheet.name, anchor))
            sb.append("<section class=\"sheet\" id=\"$anchor\" data-sheet=\"$anchor\"$containerStyle>")
            sb.append("<h2 class=\"sheet-title\">").append(Html.escape(sheet.name)).append("</h2>")

            val result = renderSheet(entry, sharedStrings, styleFormats)
            sb.append(result.first)
            plain.append(sheet.name).append('\n').append(result.second).append('\n')
            sb.append("</section>")
            if (result.third > 0) {
                sb.append("<p class=\"notice\" id=\"$anchor-more\"$containerStyle>")
                    .append("${result.third}개 셀은 너무 많아 생략했습니다.</p>")
            }
        }

        if (tabs.isEmpty()) sb.append("<p class=\"notice\">표시할 시트가 없습니다.</p>")

        return HtmlDoc(
            title = TextFormats.baseName(source.name),
            bodyHtml = sb.toString(),
            toc = emptyList(),
            formatLabel = "Excel 통합 문서 (.xlsx)",
            plainText = plain.toString(),
            tabs = tabs
        )
    }

    private fun resolveSheetPath(target: String?, index: Int): String {
        if (target == null) return "xl/worksheets/sheet${index + 1}.xml"
        val clean = target.removePrefix("/")
        return if (clean.startsWith("xl/")) clean else "xl/$clean"
    }

    private fun readSharedStrings(zip: ZipArchive): List<String> {
        val entry = zip.findFirst("xl/sharedStrings.xml") ?: return emptyList()
        val dom = Dom.parse(entry.bytes)
        val out = ArrayList<String>()
        for (si in Dom.descendants(dom.documentElement, "si")) {
            val texts = Dom.descendants(si, "t").joinToString("") { it.textContent ?: "" }
            out.add(texts)
        }
        return out
    }

    private class StyleFormats(val dateStyles: BooleanArray)

    private fun readStyles(zip: ZipArchive): StyleFormats {
        val entry = zip.findFirst("xl/styles.xml") ?: return StyleFormats(BooleanArray(0))
        val dom = Dom.parse(entry.bytes)
        val dateFmtIds = HashSet<Int>()
        // Custom formats that include date/time tokens.
        for (numFmt in Dom.descendants(dom.documentElement, "numFmt")) {
            val id = Dom.attr(numFmt, "numFmtId")?.toIntOrNull() ?: continue
            val code = (Dom.attr(numFmt, "formatCode") ?: "").lowercase(Locale.US)
            if (Regex("[ymdhs]").containsMatchIn(code) && !code.contains("general")) dateFmtIds.add(id)
        }
        val builtinDates = setOf(14, 15, 16, 17, 18, 19, 20, 21, 22, 45, 46, 47)
        val cellXfs = Dom.descendants(dom.documentElement, "cellXfs").firstOrNull()
        val flags = ArrayList<Boolean>()
        if (cellXfs != null) {
            for (xf in Dom.children(cellXfs)) {
                if (Dom.name(xf) != "xf") continue
                val id = Dom.attr(xf, "numFmtId")?.toIntOrNull() ?: 0
                flags.add(id in builtinDates || id in dateFmtIds)
            }
        }
        return StyleFormats(flags.toBooleanArray())
    }

    private fun readRels(zip: ZipArchive, path: String): Map<String, String> {
        val entry = zip.findFirst(path) ?: return emptyMap()
        return runCatching {
            val dom = Dom.parse(entry.bytes)
            val map = HashMap<String, String>()
            for (rel in Dom.descendants(dom.documentElement, "Relationship")) {
                val id = Dom.attr(rel, "Id") ?: continue
                val target = Dom.attr(rel, "Target") ?: continue
                map[id] = target
            }
            map
        }.getOrElse { emptyMap() }
    }

    /** Returns html, plain text and the number of skipped cells. */
    private fun renderSheet(entry: ZipItem, sharedStrings: List<String>, styles: StyleFormats): Triple<String, String, Int> {
        val dom = Dom.parse(entry.bytes)
        val rows = LinkedHashMap<Int, LinkedHashMap<Int, String>>()
        var maxRow = -1
        var maxCol = -1
        var skipped = 0

        for (c in Dom.descendants(dom.documentElement, "c")) {
            val ref = Dom.attr(c, "r") ?: continue
            val (rowIndex, colIndex) = parseRef(ref) ?: continue
            val type = Dom.attr(c, "t") ?: "n"
            val styleIndex = Dom.attr(c, "s")?.toIntOrNull() ?: -1
            val rawValue = Dom.firstChild(c, "v")?.textContent ?: ""
            val inline = Dom.firstChild(c, "is")?.let { isEl ->
                Dom.descendants(isEl, "t").joinToString("") { it.textContent ?: "" }
            }

            val value: String = when (type) {
                "s" -> rawValue.toIntOrNull()?.let { sharedStrings.getOrNull(it) } ?: ""
                "inlineStr" -> inline ?: ""
                "str" -> rawValue
                "b" -> if (rawValue == "1") "TRUE" else "FALSE"
                "e" -> rawValue
                "d" -> rawValue
                else -> formatNumber(rawValue, styleIndex, styles)
            }
            if (value.isEmpty()) continue
            val numeric = type == "n" || type == "b"
            val display = if (numeric) value else value
            if (rows.size > 20_000) {
                skipped++
                continue
            }
            val row = rows.getOrPut(rowIndex) { LinkedHashMap() }
            row[colIndex] = display
            if (rowIndex > maxRow) maxRow = rowIndex
            if (colIndex > maxCol) maxCol = colIndex
        }

        if (rows.isEmpty()) return Triple("<p class=\"notice\">빈 시트입니다.</p>", "", skipped)

        val header = rows.keys.minOrNull() ?: 0
        val plain = StringBuilder()
        val sb = StringBuilder()
        sb.append("<div class=\"table-wrap\"><table class=\"grid sheet-grid\">")
        sb.append("<thead><tr><th class=\"row-head\">#</th>")
        for (col in 0..minOf(maxCol, 199)) {
            sb.append("<th>").append(columnName(col)).append("</th>")
        }
        sb.append("</tr></thead><tbody>")
        for ((rowIndex, row) in rows) {
            sb.append("<tr><th class=\"row-head\">").append(rowIndex + 1).append("</th>")
            for (col in 0..minOf(maxCol, 199)) {
                val value = row[col] ?: ""
                val cls = if (value.isNotEmpty() && value.toDoubleOrNull() != null) " class=\"num\"" else ""
                sb.append("<td").append(cls).append('>')
                if (value.isEmpty()) sb.append("&nbsp;") else sb.append(Html.escape(value))
                sb.append("</td>")
            }
            sb.append("</tr>")
            plain.append(row.values.joinToString("\t")).append('\n')
        }
        sb.append("</tbody></table></div>")
        if (maxCol > 199) sb.append("<p class=\"notice\">${maxCol - 199}개 열은 생략했습니다.</p>")
        return Triple(sb.toString(), plain.toString(), skipped)
    }

    private fun formatNumber(raw: String, styleIndex: Int, styles: StyleFormats): String {
        val number = raw.toDoubleOrNull() ?: return raw
        val isDate = styleIndex >= 0 && styleIndex < styles.dateStyles.size && styles.dateStyles[styleIndex]
        if (isDate && number > 0 && number < 2_958_466) {
            return excelDate(number)
        }
        return if (number == number.toLong().toDouble() && kotlin.math.abs(number) < 1e15) {
            number.toLong().toString()
        } else {
            String.format(Locale.US, "%.6f", number).trimEnd('0').trimEnd('.')
        }
    }

    private fun excelDate(serial: Double): String {
        // Excel's 1900 date system with its leap-year quirk.
        val whole = serial.toLong()
        var days = whole
        if (days > 59) days -= 1
        val base = java.time.LocalDate.of(1899, 12, 31)
        return runCatching {
            val date = base.plusDays(days)
            val fraction = serial - whole
            if (fraction > 0.00001) {
                val totalSeconds = (fraction * 86400).toLong()
                val hour = totalSeconds / 3600
                val minute = (totalSeconds % 3600) / 60
                String.format(Locale.US, "%04d-%02d-%02d %02d:%02d", date.year, date.monthValue, date.dayOfMonth, hour, minute)
            } else {
                String.format(Locale.US, "%04d-%02d-%02d", date.year, date.monthValue, date.dayOfMonth)
            }
        }.getOrElse { serial.toString() }
    }

    private fun parseRef(ref: String): Pair<Int, Int>? {
        var col = 0
        var i = 0
        while (i < ref.length && ref[i].isLetter()) {
            col = col * 26 + (ref[i].uppercaseChar() - 'A' + 1)
            i++
        }
        if (i == 0) return null
        val rowPart = ref.substring(i)
        val row = rowPart.toIntOrNull() ?: return null
        return (row - 1) to (col - 1)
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
}
