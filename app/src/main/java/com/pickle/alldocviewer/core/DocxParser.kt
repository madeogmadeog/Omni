package com.pickle.alldocviewer.core

import org.w3c.dom.Element
import org.w3c.dom.Node

/** Reads a .docx (Office Open XML) package without any external library. */
object DocxParser {

    fun parse(source: ByteSource): HtmlDoc {
        val zip = ZipArchive.read(source)
        val main = zip.findFirst("word/document.xml")
            ?: throw DocumentException("Word 문서의 본문(word/document.xml)을 찾을 수 없습니다.")
        val doc = Dom.parse(main.bytes)
        val body = Dom.descendants(doc.documentElement, "body").firstOrNull() ?: doc.documentElement

        val sb = StringBuilder()
        val toc = ArrayList<TocEntry>()
        var headingCount = 0
        val textOut = StringBuilder()

        for (child in Dom.children(body)) {
            when (Dom.name(child)) {
                "p" -> {
                    val p = paragraph(child, toc) { headingCount++; "doc-h-$headingCount" }
                    sb.append(p)
                    textOut.append(Dom.text(child)).append('\n')
                }
                "tbl" -> {
                    sb.append(table(child))
                    textOut.append(Dom.text(child)).append('\n')
                }
                "sectPr" -> Unit
                else -> {
                    // sdt, ins, smartTag, customXml ... recurse into content
                    val inner = walkBlocks(child, toc) { headingCount++; "doc-h-$headingCount" }
                    sb.append(inner)
                }
            }
        }

        if (sb.isEmpty()) sb.append("<p class=\"notice\">문서에 표시할 내용이 없습니다.</p>")

        val title = textOut.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() }
            ?.take(60) ?: TextFormats.baseName(source.name)

        return HtmlDoc(
            title = title,
            bodyHtml = sb.toString(),
            toc = toc,
            formatLabel = "Word 문서 (.docx)",
            plainText = textOut.toString()
        )
    }

    private fun walkBlocks(element: Element, toc: MutableList<TocEntry>, nextId: () -> String): String {
        val sb = StringBuilder()
        for (child in Dom.children(element)) {
            when (Dom.name(child)) {
                "p" -> sb.append(paragraph(child, toc, nextId))
                "tbl" -> sb.append(table(child))
                "sectPr" -> Unit
                else -> sb.append(walkBlocks(child, toc, nextId))
            }
        }
        return sb.toString()
    }

    private fun paragraph(p: Element, toc: MutableList<TocEntry>, nextId: () -> String): String {
        val styleId = Dom.descendants(p, "pStyle").firstOrNull()?.let { Dom.attr(it, "val") } ?: ""
        val outline = Dom.descendants(p, "outlineLvl").firstOrNull()?.let { Dom.attr(it, "val")?.toIntOrNull() }
        var level = 0
        val headingMatch = Regex("(?i)(?:heading|제목)\\s*([1-9])").find(styleId)
        if (headingMatch != null) level = headingMatch.groupValues[1].toInt()
        else if (styleId in listOf("1", "2", "3", "4", "5", "6")) level = styleId.toInt()
        else if (styleId.equals("Title", true)) level = 1
        if (level == 0 && outline != null) level = (outline + 1).coerceAtMost(6)

        val align = Dom.descendants(p, "jc").firstOrNull()?.let { Dom.attr(it, "val") }
        val isList = Dom.descendants(p, "numPr").isNotEmpty()
        val text = runText(p)

        if (text.isBlank() && !hasDrawing(p)) return ""

        val style = when (align) {
            "center" -> " style=\"text-align:center\""
            "right", "end" -> " style=\"text-align:right\""
            "both" -> " style=\"text-align:justify\""
            else -> ""
        }

        if (level > 0 && text.isNotBlank()) {
            val id = nextId()
            toc.add(TocEntry(text.trim(), id, level))
            return "<h$level id=\"$id\">$text</h$level>"
        }

        val prefix = if (isList) "<span class=\"bullet\">•</span> " else ""
        return "<p$style>$prefix$text</p>"
    }

    private fun hasDrawing(p: Element): Boolean =
        Dom.descendants(p, "drawing").isNotEmpty() || Dom.descendants(p, "pict").isNotEmpty()

    private fun runText(node: Node): String {
        val sb = StringBuilder()
        appendRuns(node, sb)
        return sb.toString().trim()
    }

    private fun appendRuns(node: Node, sb: StringBuilder) {
        var child = node.firstChild
        while (child != null) {
            if (child.nodeType == Node.ELEMENT_NODE) {
                val e = child as Element
                when (Dom.name(e)) {
                    "t" -> sb.append(e.textContent ?: "")
                    "tab" -> sb.append("\u00A0\u00A0\u00A0\u00A0")
                    "br", "cr" -> sb.append("<br/>")
                    "noBreakHyphen" -> sb.append('-')
                    "softHyphen" -> Unit
                    "delText" -> Unit
                    "instrText" -> Unit
                    "drawing", "pict", "object" -> sb.append("<span class=\"img-placeholder\">🖼 이미지</span>")
                    "sym" -> {
                        val ch = Dom.attr(e, "char")?.toIntOrNull(16)?.toChar()
                        if (ch != null) sb.append(Html.escape(ch.toString()))
                    }
                    else -> appendRuns(e, sb)
                }
            }
            child = child.nextSibling
        }
    }

    private fun table(tbl: Element): String {
        val rows = ArrayList<List<String>>()
        var headerRow = true
        for (tr in Dom.children(tbl)) {
            if (Dom.name(tr) != "tr") continue
            val cells = ArrayList<String>()
            for (tc in Dom.children(tr)) {
                if (Dom.name(tc) != "tc") continue
                val inner = StringBuilder()
                for (block in Dom.children(tc)) {
                    when (Dom.name(block)) {
                        "p" -> {
                            val t = runText(block)
                            if (t.isNotBlank()) {
                                if (inner.isNotEmpty()) inner.append("<br/>")
                                inner.append(t)
                            }
                        }
                        "tbl" -> inner.append(table(block))
                        else -> {
                            val t = runText(block)
                            if (t.isNotBlank()) inner.append(t)
                        }
                    }
                }
                cells.add(inner.toString())
            }
            if (cells.isNotEmpty()) rows.add(cells)
            headerRow = false
        }
        if (rows.isEmpty()) return ""
        return renderRichTable(rows)
    }

    /** Table cells already contain HTML, so this variant does not escape again. */
    private fun renderRichTable(rows: List<List<String>>): String {
        val sb = StringBuilder()
        sb.append("<div class=\"table-wrap\"><table class=\"grid\">")
        rows.forEachIndexed { index, row ->
            val tag = if (index == 0) "th" else "td"
            sb.append("<tr>")
            row.forEach { cell ->
                sb.append('<').append(tag).append('>').append(cell.ifBlank { "&nbsp;" }).append("</").append(tag).append('>')
            }
            sb.append("</tr>")
        }
        sb.append("</table></div>")
        return sb.toString()
    }
}
