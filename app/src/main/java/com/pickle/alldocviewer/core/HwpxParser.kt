package com.pickle.alldocviewer.core

import org.w3c.dom.Element
import org.w3c.dom.Node

/** Reads .hwpx (HWPML 2011) packages: paragraphs, runs, tables and line breaks. */
object HwpxParser {

    fun parse(source: ByteSource): HtmlDoc {
        val zip = ZipArchive.read(source)
        val sectionEntries = zip.items
            .filter { Regex("^Contents/section\\d+\\.xml$").matches(it.name) }
            .sortedBy { Regex("(\\d+)").find(it.name)?.groupValues?.get(1)?.toIntOrNull() ?: 0 }
        if (sectionEntries.isEmpty()) {
            // Some producers store sections under a different prefix.
            val fallback = zip.items.filter { it.name.endsWith(".xml") && it.name.contains("section", true) }
                .sortedBy { it.name }
            if (fallback.isEmpty()) throw DocumentException("HWPX 문서의 본문(Contents/section0.xml)을 찾을 수 없습니다.")
            return render(sectionEntries = fallback, zip = zip, source = source)
        }
        return render(sectionEntries, zip, source)
    }

    private fun render(sectionEntries: List<ZipItem>, zip: ZipArchive, source: ByteSource): HtmlDoc {
        val sb = StringBuilder()
        val plain = StringBuilder()
        var empty = true
        var tableCount = 0

        sectionEntries.forEachIndexed { index, entry ->
            val dom = Dom.parse(entry.bytes)
            val body = dom.documentElement ?: return@forEachIndexed
            if (sectionEntries.size > 1) {
                sb.append("<div class=\"section-sep\" data-section=\"${index + 1}\"></div>")
            }
            for (child in Dom.children(body)) {
                val html = block(child) { tableCount++ }
                if (html.isNotBlank()) {
                    empty = false
                    sb.append(html)
                }
            }
            plain.append(Dom.text(body)).append('\n')
        }

        if (empty) sb.append("<p class=\"notice\">문서에 표시할 본문이 없습니다.</p>")

        val title = metadataTitle(zip) ?: TextFormats.baseName(source.name)
        return HtmlDoc(
            title = title,
            bodyHtml = sb.toString(),
            formatLabel = "한글 문서 (.hwpx)",
            plainText = plain.toString(),
            notices = buildList {
                if (sectionEntries.size > 1) add("구역 ${sectionEntries.size}개")
                if (tableCount > 0) add("표 ${tableCount}개")
            }
        )
    }

    private fun metadataTitle(zip: ZipArchive): String? {
        val hpf = zip.findFirst("Contents/content.hpf") ?: return null
        return runCatching {
            val dom = Dom.parse(hpf.bytes)
            Dom.descendants(dom.documentElement, "title").firstOrNull()?.textContent?.trim()?.ifBlank { null }
        }.getOrNull()
    }

    private fun block(element: Element, onTable: () -> Unit): String {
        return when (Dom.name(element)) {
            "p" -> paragraph(element, onTable)
            "tbl" -> {
                onTable()
                table(element, onTable)
            }
            "sec" -> Dom.children(element).joinToString("") { block(it, onTable) }
            else -> {
                val children = Dom.children(element)
                if (children.isEmpty()) "" else children.joinToString("") { block(it, onTable) }
            }
        }
    }

    private fun paragraph(p: Element, onTable: () -> Unit): String {
        val inlineSb = StringBuilder()
        val after = StringBuilder()
        var hasTable = false

        fun walk(node: Node) {
            var child = node.firstChild
            while (child != null) {
                if (child.nodeType == Node.ELEMENT_NODE) {
                    val e = child as Element
                    when (Dom.name(e)) {
                        "t" -> inlineSb.append(Html.escape(e.textContent ?: ""))
                        "br" -> inlineSb.append("<br/>")
                        "tab" -> inlineSb.append("\u00A0\u00A0\u00A0\u00A0")
                        "tbl" -> {
                            onTable()
                            hasTable = true
                            after.append(table(e, onTable))
                        }
                        "equation", "chart", "ole", "video", "image" -> inlineSb.append(
                            "<span class=\"img-placeholder\">🖼 개체</span>"
                        )
                        "p" -> Unit
                        else -> walk(e)
                    }
                }
                child = child.nextSibling
            }
        }
        walk(p)

        val text = inlineSb.toString().trim()
        val html = StringBuilder()
        if (text.isNotEmpty()) html.append("<p>").append(text).append("</p>")
        if (hasTable) html.append(after)
        return html.toString()
    }

    private fun table(tbl: Element, onTable: () -> Unit): String {
        val rows = ArrayList<String>()
        val rowCount = Dom.attr(tbl, "rowCnt")?.toIntOrNull()
        for (tr in Dom.children(tbl)) {
            if (Dom.name(tr) != "tr") continue
            val cells = ArrayList<String>()
            for (tc in Dom.children(tr)) {
                if (Dom.name(tc) != "tc") continue
                val inner = StringBuilder()
                for (sub in Dom.children(tc)) {
                    if (Dom.name(sub) == "subList" || Dom.name(sub) == "cellAddr" || Dom.name(sub) == "cellSpan") {
                        if (Dom.name(sub) == "subList") {
                            for (child in Dom.children(sub)) {
                                if (Dom.name(child) == "p") {
                                    val t = inlineOf(child)
                                    if (t.isNotBlank()) {
                                        if (inner.isNotEmpty()) inner.append("<br/>")
                                        inner.append(t)
                                    }
                                } else if (Dom.name(child) == "tbl") {
                                    inner.append(table(child, onTable))
                                }
                            }
                        }
                    }
                }
                val span = Dom.descendants(tc, "cellSpan").firstOrNull()
                val colSpan = span?.let { Dom.attr(it, "colSpan")?.toIntOrNull() } ?: 1
                val rowSpan = span?.let { Dom.attr(it, "rowSpan")?.toIntOrNull() } ?: 1
                val attrs = StringBuilder()
                if (colSpan > 1) attrs.append(" colspan=\"").append(colSpan).append('"')
                if (rowSpan > 1) attrs.append(" rowspan=\"").append(rowSpan).append('"')
                cells.add("<td$attrs>${inner.ifBlank { "&nbsp;" }}</td>")
            }
            if (cells.isNotEmpty()) rows.add("<tr>${cells.joinToString("")}</tr>")
        }
        if (rows.isEmpty()) return ""
        val cls = if (rowCount != null && rows.size > 12) "grid dense" else "grid"
        return "<div class=\"table-wrap\"><table class=\"$cls\">${rows.joinToString("")}</table></div>"
    }

    private fun inlineOf(p: Element): String {
        val sb = StringBuilder()
        fun walk(node: Node) {
            var child = node.firstChild
            while (child != null) {
                if (child.nodeType == Node.ELEMENT_NODE) {
                    val e = child as Element
                    when (Dom.name(e)) {
                        "t" -> sb.append(Html.escape(e.textContent ?: ""))
                        "br" -> sb.append("<br/>")
                        "tab" -> sb.append("\u00A0\u00A0\u00A0\u00A0")
                        "tbl" -> Unit
                        else -> walk(e)
                    }
                }
                child = child.nextSibling
            }
        }
        walk(p)
        return sb.toString().trim()
    }
}
