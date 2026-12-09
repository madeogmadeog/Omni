package com.pickle.alldocviewer.core

/** A compact Markdown renderer covering headings, lists, tables, code, quotes and inline styles. */
object MarkdownParser {

    fun render(markdown: String, title: String = "마크다운"): HtmlDoc {
        val lines = markdown.replace("\r\n", "\n").replace('\r', '\n').split('\n')
        val sb = StringBuilder(markdown.length + 512)
        val toc = ArrayList<TocEntry>()
        var headingCount = 0
        var i = 0

        while (i < lines.size) {
            val raw = lines[i]
            val line = raw.trimEnd()
            val trimmed = line.trim()

            // Fenced code block
            if (trimmed.startsWith("```") || trimmed.startsWith("~~~")) {
                val fence = if (trimmed.startsWith("```")) "```" else "~~~"
                val lang = trimmed.removePrefix(fence).trim()
                val code = StringBuilder()
                i++
                while (i < lines.size && !lines[i].trim().startsWith(fence)) {
                    code.append(lines[i]).append('\n')
                    i++
                }
                i++ // skip closing fence
                sb.append("<pre class=\"code\"><code")
                if (lang.isNotEmpty()) sb.append(" data-lang=\"").append(Html.escapeAttribute(lang)).append('"')
                sb.append('>').append(Html.escape(code.toString())).append("</code></pre>")
                continue
            }

            if (trimmed.isEmpty()) {
                i++
                continue
            }

            // Horizontal rule
            if (Regex("^([-*_])(\\s*\\1){2,}$").matches(trimmed)) {
                sb.append("<hr/>")
                i++
                continue
            }

            // ATX heading
            val heading = Regex("^(#{1,6})\\s+(.*)$").find(trimmed)
            if (heading != null) {
                val level = heading.groupValues[1].length
                val text = heading.groupValues[2].trim().trimEnd('#').trim()
                headingCount++
                val anchor = "h-$headingCount"
                toc.add(TocEntry(stripInline(text), anchor, level))
                sb.append("<h").append(level).append(" id=\"").append(anchor).append("\">")
                    .append(inline(text)).append("</h").append(level).append('>')
                i++
                continue
            }

            // Setext heading
            if (i + 1 < lines.size) {
                val next = lines[i + 1].trim()
                if (trimmed.isNotEmpty() && (next.matches(Regex("^=+$")) || next.matches(Regex("^-+$")))) {
                    val level = if (next.startsWith("=")) 1 else 2
                    headingCount++
                    val anchor = "h-$headingCount"
                    toc.add(TocEntry(stripInline(trimmed), anchor, level))
                    sb.append("<h").append(level).append(" id=\"").append(anchor).append("\">")
                        .append(inline(trimmed)).append("</h").append(level).append('>')
                    i += 2
                    continue
                }
            }

            // Table
            if (trimmed.contains('|') && i + 1 < lines.size && isTableSeparator(lines[i + 1])) {
                val headerCells = splitTableRow(trimmed)
                i += 2
                val rows = ArrayList<List<String>>()
                rows.add(headerCells)
                while (i < lines.size && lines[i].trim().contains('|') && lines[i].trim().isNotEmpty()) {
                    rows.add(splitTableRow(lines[i].trim()))
                    i++
                }
                sb.append(Html.table(rows, headerRow = true))
                continue
            }

            // Blockquote
            if (trimmed.startsWith(">")) {
                val quote = StringBuilder()
                while (i < lines.size && lines[i].trim().startsWith(">")) {
                    quote.append(lines[i].trim().removePrefix(">").trim()).append('\n')
                    i++
                }
                sb.append("<blockquote>").append(MarkdownParser.render(quote.toString()).bodyHtml).append("</blockquote>")
                continue
            }

            // Lists
            if (isListLine(line)) {
                i = renderList(lines, i, sb)
                sb.append('\n')
                continue
            }

            // Paragraph: merge until blank/other block
            val para = StringBuilder()
            while (i < lines.size) {
                val cur = lines[i].trim()
                if (cur.isEmpty() || cur.startsWith("#") || cur.startsWith("```") || cur.startsWith(">") ||
                    isListLine(lines[i]) || (cur.contains('|') && i + 1 < lines.size && isTableSeparator(lines[i + 1]))
                ) break
                if (para.isNotEmpty()) para.append('\n')
                para.append(cur)
                i++
            }
            sb.append("<p>").append(inline(para.toString())).append("</p>")
        }

        return HtmlDoc(
            title = title,
            bodyHtml = sb.toString(),
            toc = toc,
            formatLabel = "마크다운",
            plainText = markdown
        )
    }

    private fun isTableSeparator(line: String): Boolean {
        val t = line.trim()
        if (!t.contains('-')) return false
        return Regex("^\\|?\\s*:?-{2,}:?\\s*(\\|\\s*:?-{2,}:?\\s*)*\\|?$").matches(t)
    }

    private fun splitTableRow(line: String): List<String> {
        var t = line.trim()
        if (t.startsWith("|")) t = t.substring(1)
        if (t.endsWith("|")) t = t.dropLast(1)
        val cells = ArrayList<String>()
        val sb = StringBuilder()
        var inCode = false
        for (ch in t) {
            if (ch == '`') inCode = !inCode
            if (ch == '|' && !inCode) {
                cells.add(sb.toString().trim())
                sb.setLength(0)
            } else {
                sb.append(ch)
            }
        }
        cells.add(sb.toString().trim())
        return cells
    }

    private fun isListLine(line: String): Boolean {
        val t = line.trimStart()
        return Regex("^([-*+]|\\d{1,9}[.)])\\s+.*").containsMatchIn(t)
    }

    private fun renderList(lines: List<String>, start: Int, sb: StringBuilder): Int {
        var i = start
        val stack = ArrayList<Pair<Int, String>>() // indent, tag
        val baseIndent = indentOf(lines[start])
        var firstItem = true

        while (i < lines.size) {
            val line = lines[i]
            val trimmed = line.trim()
            if (trimmed.isEmpty()) {
                // A blank line inside a list only continues if the next line is still a list item.
                var j = i + 1
                while (j < lines.size && lines[j].trim().isEmpty()) j++
                if (j < lines.size && isListLine(lines[j]) && indentOf(lines[j]) >= baseIndent) {
                    i = j
                    continue
                }
                break
            }
            if (!isListLine(line) || indentOf(line) < baseIndent) break

            val indent = indentOf(line)
            val ordered = Regex("^(\\d{1,9})[.)]\\s+").find(trimmed) != null
            val content = trimmed.replaceFirst(Regex("^([-*+]|\\d{1,9}[.)])\\s+"), "")
            val tag = if (ordered) "ol" else "ul"

            if (firstItem) {
                sb.append('<').append(tag).append('>')
                stack.add(indent to tag)
                firstItem = false
            } else {
                while (stack.size > 1 && indent < stack.last().first) {
                    val (_, closeTag) = stack.removeAt(stack.size - 1)
                    sb.append("</li></").append(closeTag).append('>')
                }
                if (indent > stack.last().first) {
                    sb.append('<').append(tag).append('>')
                    stack.add(indent to tag)
                } else {
                    sb.append("</li>")
                }
            }

            // task list checkbox
            val task = Regex("^\\[([ xX])]\\s+(.*)$").find(content)
            if (task != null) {
                val checked = task.groupValues[1].lowercase() == "x"
                sb.append("<li class=\"task\">")
                    .append(if (checked) "☑ " else "☐ ")
                    .append(inline(task.groupValues[2]))
            } else {
                sb.append("<li>").append(inline(content))
            }
            i++
        }

        while (stack.isNotEmpty()) {
            val (_, tag) = stack.removeAt(stack.size - 1)
            sb.append("</li></").append(tag).append('>')
        }
        return i
    }

    private fun indentOf(line: String): Int {
        var count = 0
        for (ch in line) {
            if (ch == ' ') count++ else if (ch == '\t') count += 4 else break
        }
        return count
    }

    private fun stripInline(text: String): String =
        text.replace(Regex("[`*_~]"), "").replace(Regex("\\[([^]]*)]\\([^)]*\\)"), "$1")

    /** Inline markdown to HTML. */
    fun inline(text: String): String {
        val codeSpans = ArrayList<String>()
        var working = text.replace(Regex("`([^`]+)`")) { m ->
            codeSpans.add("<code>" + Html.escape(m.groupValues[1]) + "</code>")
            "\u0001${codeSpans.size - 1}\u0001"
        }

        working = Html.escape(working)

        // images ![alt](src)
        working = Regex("!\\[([^\\]]*)]\\(([^)\\s]+)(?:\\s+\"([^\"]*)\")?\\)").replace(working) { m ->
            val alt = m.groupValues[1]
            val src = m.groupValues[2]
            "<span class=\"img-placeholder\">🖼 ${Html.escape(alt.ifBlank { src })}</span>"
        }
        // links [text](url)
        working = Regex("\\[([^\\]]+)]\\(([^)\\s]+)(?:\\s+\"([^\"]*)\")?\\)").replace(working) { m ->
            val label = m.groupValues[1]
            val url = m.groupValues[2]
            if (url.startsWith("http://") || url.startsWith("https://")) {
                "<a href=\"${Html.escapeAttribute(url)}\">$label</a>"
            } else {
                label
            }
        }
        // autolinks
        working = Regex("(?<![\\w\"=/])(https?://[^\\s<]+)").replace(working) { m ->
            val url = m.groupValues[1]
            "<a href=\"${Html.escapeAttribute(url)}\">${m.groupValues[1]}</a>"
        }
        // bold / italic / strike
        working = Regex("\\*\\*([^*]+)\\*\\*").replace(working, "<strong>$1</strong>")
        working = Regex("__([^_]+)__").replace(working, "<strong>$1</strong>")
        working = Regex("(?<![*\\w])\\*([^*\\n]+)\\*(?!\\*+)").replace(working, "<em>$1</em>")
        working = Regex("(?<![_\\w])_([^_\\n]+)_(?![_\\w])").replace(working, "<em>$1</em>")
        working = Regex("~~([^~]+)~~").replace(working, "<del>$1</del>")
        // hard line break: two trailing spaces
        working = working.replace(Regex("  \\n"), "<br/>\n")

        // restore inline code
        for (index in codeSpans.indices) {
            working = working.replace("\u0001$index\u0001", codeSpans[index])
        }
        return working
    }
}
