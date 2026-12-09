package com.pickle.alldocviewer.core

/** Rendering for text-like formats: plain text, code, logs, JSON, XML, HTML source and CSV/TSV. */
object TextFormats {

    private const val MAX_LINES = 200_000

    fun plainText(name: String, text: String, charset: String, label: String = "텍스트"): HtmlDoc {
        val lines = text.split('\n')
        val body = if (lines.size > MAX_LINES) {
            Html.textToParagraphs(lines.take(MAX_LINES).joinToString("\n")) +
                "<p class=\"notice\">전체 ${lines.size}줄 중 ${MAX_LINES}줄만 표시합니다.</p>"
        } else {
            Html.textToParagraphs(text)
        }
        return HtmlDoc(
            title = baseName(name),
            bodyHtml = body,
            formatLabel = label,
            plainText = text,
            notices = listOf("문자 인코딩: $charset")
        )
    }

    fun code(name: String, text: String, charset: String, language: String, label: String = "코드"): HtmlDoc {
        val lines = text.split('\n')
        val shown = if (lines.size > MAX_LINES) lines.take(MAX_LINES) else lines
        val sb = StringBuilder(text.length + shown.size * 40)
        sb.append("<pre class=\"code numbered\"><code>")
        shown.forEach { line ->
            sb.append("<span class=\"line\">").append(Html.escape(line)).append("</span>\n")
        }
        sb.append("</code></pre>")
        if (lines.size > MAX_LINES) {
            sb.append("<p class=\"notice\">전체 ${lines.size}줄 중 ${MAX_LINES}줄만 표시합니다.</p>")
        }
        return HtmlDoc(
            title = baseName(name),
            bodyHtml = sb.toString(),
            formatLabel = label,
            plainText = text,
            notices = listOf("문자 인코딩: $charset", "언어: $language")
        )
    }

    fun json(name: String, text: String, charset: String): HtmlDoc {
        val pretty = runCatching { prettyJson(text) }.getOrElse { text }
        val doc = code(name, pretty, charset, "JSON", "JSON")
        return doc.copy(
            bodyHtml = doc.bodyHtml,
            formatLabel = "JSON",
            notices = listOf("문자 인코딩: $charset")
        )
    }

    fun xml(name: String, text: String, charset: String): HtmlDoc {
        val pretty = runCatching { prettyXml(text) }.getOrElse { text }
        val doc = code(name, pretty, charset, "XML", "XML")
        return doc.copy(formatLabel = "XML", notices = listOf("문자 인코딩: $charset"))
    }

    fun htmlSource(name: String, text: String, charset: String): HtmlDoc {
        val doc = code(name, text, charset, "HTML", "HTML 소스")
        return doc.copy(notices = listOf("문자 인코딩: $charset", "HTML은 소스로 표시합니다."))
    }

    fun csv(name: String, text: String, charset: String, delimiter: Char, label: String): HtmlDoc {
        val rows = parseDelimited(text, delimiter)
        if (rows.isEmpty()) {
            return HtmlDoc(title = baseName(name), bodyHtml = "<p class=\"notice\">표에 내용이 없습니다.</p>", formatLabel = label)
        }
        val maxCols = 500
        val maxRows = 20_000
        val limited = rows.take(maxRows).map { row -> row.take(maxCols) }
        val body = Html.table(limited, headerRow = true)
        val notes = StringBuilder("문자 인코딩: $charset · ${rows.size}행")
        return HtmlDoc(
            title = baseName(name),
            bodyHtml = body +
                if (rows.size > maxRows) "<p class=\"notice\">전체 ${rows.size}행 중 ${maxRows}행만 표시합니다.</p>" else "",
            formatLabel = label,
            plainText = text,
            notices = listOf(notes.toString())
        )
    }

    fun parseDelimited(text: String, delimiter: Char): List<List<String>> {
        val rows = ArrayList<List<String>>()
        val row = ArrayList<String>()
        val cell = StringBuilder()
        var inQuotes = false
        var i = 0
        val src = text.removePrefix("\uFEFF")
        while (i < src.length) {
            val ch = src[i]
            if (inQuotes) {
                if (ch == '"') {
                    if (i + 1 < src.length && src[i + 1] == '"') {
                        cell.append('"')
                        i += 2
                        continue
                    }
                    inQuotes = false
                    i++
                    continue
                }
                cell.append(ch)
                i++
                continue
            }
            when (ch) {
                '"' -> {
                    inQuotes = true
                    i++
                }
                delimiter -> {
                    row.add(cell.toString())
                    cell.setLength(0)
                    i++
                }
                '\r' -> {
                    if (i + 1 < src.length && src[i + 1] == '\n') i++
                    row.add(cell.toString())
                    cell.setLength(0)
                    rows.add(ArrayList(row))
                    row.clear()
                    i++
                }
                '\n' -> {
                    row.add(cell.toString())
                    cell.setLength(0)
                    rows.add(ArrayList(row))
                    row.clear()
                    i++
                }
                else -> {
                    cell.append(ch)
                    i++
                }
            }
        }
        if (cell.isNotEmpty() || row.isNotEmpty()) {
            row.add(cell.toString())
            rows.add(ArrayList(row))
        }
        // Drop a single trailing empty row.
        while (rows.isNotEmpty() && rows.last().all { it.isEmpty() }) rows.removeAt(rows.size - 1)
        return rows
    }

    fun guessDelimiter(text: String): Char {
        val sample = text.lineSequence().take(20).joinToString("\n")
        val candidates = charArrayOf(',', '\t', ';', '|')
        var best = ','
        var bestScore = -1
        for (candidate in candidates) {
            var count = 0
            var inQuotes = false
            for (ch in sample) {
                if (ch == '"') inQuotes = !inQuotes
                else if (ch == candidate && !inQuotes) count++
            }
            if (count > bestScore) {
                bestScore = count
                best = candidate
            }
        }
        return best
    }

    fun prettyJson(json: String): String {
        val sb = StringBuilder(json.length + json.length / 3)
        var indent = 0
        var inString = false
        var escaped = false
        var i = 0
        fun newline() {
            sb.append('\n')
            repeat(indent) { sb.append("  ") }
        }
        while (i < json.length) {
            val ch = json[i]
            if (inString) {
                sb.append(ch)
                if (escaped) escaped = false
                else if (ch == '\\') escaped = true
                else if (ch == '"') inString = false
                i++
                continue
            }
            when (ch) {
                '"' -> {
                    inString = true
                    sb.append(ch)
                }
                '{', '[' -> {
                    // Keep empty objects/arrays on one line.
                    val close = if (ch == '{') '}' else ']'
                    var j = i + 1
                    while (j < json.length && json[j].isWhitespace()) j++
                    if (j < json.length && json[j] == close) {
                        sb.append(ch).append(close)
                        i = j
                    } else {
                        sb.append(ch)
                        indent++
                        newline()
                    }
                }
                '}', ']' -> {
                    indent = (indent - 1).coerceAtLeast(0)
                    newline()
                    sb.append(ch)
                }
                ',' -> {
                    sb.append(',')
                    newline()
                }
                ':' -> sb.append(": ")
                ' ', '\n', '\r', '\t' -> Unit
                else -> sb.append(ch)
            }
            i++
        }
        return sb.toString().trim()
    }

    fun prettyXml(xml: String): String {
        val tokens = Regex("<[^>]+>|[^<]+").findAll(xml).map { it.value }.toList()
        val sb = StringBuilder(xml.length + xml.length / 4)
        var indent = 0
        for (token in tokens) {
            if (token.startsWith("</")) {
                indent = (indent - 1).coerceAtLeast(0)
                sb.append("  ".repeat(indent)).append(token).append('\n')
            } else if (token.startsWith("<?" ) || token.startsWith("<!") || token.startsWith("<!--")) {
                sb.append("  ".repeat(indent)).append(token.trim()).append('\n')
            } else if (token.startsWith("<") && token.endsWith("/>")) {
                sb.append("  ".repeat(indent)).append(token.trim()).append('\n')
            } else if (token.startsWith("<")) {
                sb.append("  ".repeat(indent)).append(token.trim()).append('\n')
                indent++
            } else {
                val text = token.trim()
                if (text.isNotEmpty()) sb.append("  ".repeat(indent)).append(text).append('\n')
            }
        }
        return sb.toString().trimEnd()
    }

    fun baseName(name: String): String {
        val cleaned = name.substringAfterLast('/').substringAfterLast('\\')
        return cleaned.ifBlank { "문서" }
    }
}
