package com.pickle.alldocviewer.core

import java.util.Locale

/** Small HTML helpers shared by every renderer. */
object Html {

    fun escape(text: String): String {
        val sb = StringBuilder(text.length + 16)
        for (ch in text) {
            when (ch) {
                '&' -> sb.append("&amp;")
                '<' -> sb.append("&lt;")
                '>' -> sb.append("&gt;")
                '"' -> sb.append("&quot;")
                '\'' -> sb.append("&#39;")
                '\u0000' -> Unit
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    fun escapeAttribute(text: String): String = escape(text)

    fun slug(prefix: String, index: Int): String = "$prefix-$index"

    fun textToParagraphs(text: String, className: String = ""): String {
        val cls = if (className.isBlank()) "" else " class=\"${escapeAttribute(className)}\""
        return text.split("\n")
            .joinToString("") { line ->
                val t = line.trimEnd()
                if (t.isBlank()) "<p$cls>&nbsp;</p>" else "<p$cls>${escape(t)}</p>"
            }
    }

    /** Renders a simple table from rows of strings. */
    fun table(
        rows: List<List<String>>,
        headerRow: Boolean = true,
        className: String = "grid",
        caption: String? = null
    ): String {
        if (rows.isEmpty()) return ""
        val sb = StringBuilder(rows.size * 64)
        sb.append("<div class=\"table-wrap\"><table class=\"").append(className).append("\">")
        if (caption != null) sb.append("<caption>").append(escape(caption)).append("</caption>")
        rows.forEachIndexed { index, row ->
            val isHeader = headerRow && index == 0
            val tag = if (isHeader) "th" else "td"
            sb.append("<tr>")
            row.forEach { cell ->
                sb.append('<').append(tag)
                if (!isHeader && looksNumeric(cell)) sb.append(" class=\"num\"")
                sb.append('>')
                if (cell.isEmpty()) sb.append("&nbsp;") else sb.append(escape(cell))
                sb.append("</").append(tag).append('>')
            }
            sb.append("</tr>")
        }
        sb.append("</table></div>")
        return sb.toString()
    }

    private fun looksNumeric(cell: String): Boolean {
        val t = cell.trim()
        if (t.isEmpty()) return false
        return t.toDoubleOrNull() != null
    }

    fun formatBytes(bytes: Long): String {
        if (bytes < 1024) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024) return String.format(Locale.US, "%.1f KB", kb)
        val mb = kb / 1024.0
        if (mb < 1024) return String.format(Locale.US, "%.1f MB", mb)
        return String.format(Locale.US, "%.2f GB", mb / 1024.0)
    }
}
