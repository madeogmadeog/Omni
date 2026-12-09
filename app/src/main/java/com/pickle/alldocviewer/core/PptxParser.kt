package com.pickle.alldocviewer.core

import org.w3c.dom.Element

/** Reads .pptx presentations into a card-per-slide layout. */
object PptxParser {

    fun parse(source: ByteSource): HtmlDoc {
        val zip = ZipArchive.read(source)
        val presentation = zip.findFirst("ppt/presentation.xml")
            ?: throw DocumentException("PowerPoint 파일(ppt/presentation.xml)을 찾을 수 없습니다.")
        val rels = readRels(zip, "ppt/_rels/presentation.xml.rels")
        val dom = Dom.parse(presentation.bytes)

        val slideIds = Dom.descendants(dom.documentElement, "sldId")
        val slidePaths = ArrayList<String>()
        for ((index, sldId) in slideIds.withIndex()) {
            val relId = listOf("id", "r:id").mapNotNull { Dom.attr(sldId, it) }.firstOrNull()
            val target = relId?.let { rels[it] }
            val path = when {
                target == null -> "ppt/slides/slide${index + 1}.xml"
                target.startsWith("/") -> target.removePrefix("/")
                else -> "ppt/" + target.removePrefix("./")
            }
            slidePaths.add(path)
        }
        if (slidePaths.isEmpty()) {
            val found = zip.items.map { it.name }.filter { Regex("^ppt/slides/slide\\d+\\.xml$").matches(it) }
                .sortedBy { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
            slidePaths.addAll(found)
        }

        val sb = StringBuilder()
        val plain = StringBuilder()
        val toc = ArrayList<TocEntry>()
        if (slidePaths.isEmpty()) {
            sb.append("<p class=\"notice\">슬라이드를 찾을 수 없습니다.</p>")
        }

        slidePaths.forEachIndexed { index, path ->
            val slideEntry = zip.find(path) ?: return@forEachIndexed
            val slideDom = Dom.parse(slideEntry.bytes)
            val title = slideTitle(slideDom) ?: "슬라이드 ${index + 1}"
            val body = slideBody(slideDom)
            val notes = readNotes(zip, path)
            val anchor = "slide-${index + 1}"
            toc.add(TocEntry(title, anchor))

            sb.append("<section class=\"slide\" id=\"$anchor\">")
            sb.append("<div class=\"slide-num\">SLIDE ${index + 1}</div>")
            sb.append("<h3 class=\"slide-title\">").append(Html.escape(title)).append("</h3>")
            sb.append("<div class=\"slide-body\">")
            if (body.isEmpty()) {
                sb.append("<p class=\"muted\">텍스트가 없는 슬라이드입니다.</p>")
            } else {
                for (paragraph in body) {
                    sb.append("<p>").append(Html.escape(paragraph)).append("</p>")
                }
            }
            sb.append("</div>")
            if (notes.isNotBlank()) {
                sb.append("<div class=\"slide-notes\"><strong>노트</strong><p>")
                    .append(Html.escape(notes)).append("</p></div>")
            }
            sb.append("</section>")
            plain.append(title).append('\n').append(body.joinToString("\n")).append('\n')
        }

        return HtmlDoc(
            title = TextFormats.baseName(source.name),
            bodyHtml = sb.toString(),
            toc = toc,
            formatLabel = "PowerPoint (.pptx)",
            plainText = plain.toString(),
            notices = listOf("총 ${slidePaths.size}장")
        )
    }

    private fun slideTitle(slideDom: org.w3c.dom.Document): String? {
        for (sp in Dom.descendants(slideDom.documentElement, "sp")) {
            val placeholder = Dom.descendants(sp, "ph").firstOrNull() ?: continue
            val type = Dom.attr(placeholder, "type") ?: "body"
            if (type == "title" || type == "ctrTitle") {
                val text = Dom.descendants(sp, "t").joinToString("") { it.textContent ?: "" }.trim()
                if (text.isNotEmpty()) return text
            }
        }
        // Fall back to the first non-empty text box.
        return Dom.descendants(slideDom.documentElement, "t")
            .map { (it.textContent ?: "").trim() }
            .firstOrNull { it.isNotEmpty() }
    }

    private fun slideBody(slideDom: org.w3c.dom.Document): List<String> {
        val out = ArrayList<String>()
        for (sp in Dom.descendants(slideDom.documentElement, "sp")) {
            val placeholder = Dom.descendants(sp, "ph").firstOrNull()
            val type = placeholder?.let { Dom.attr(it, "type") ?: "body" }
            if (type == "title" || type == "ctrTitle") continue
            for (p in Dom.descendants(sp, "p")) {
                val text = Dom.descendants(p, "t").joinToString("") { it.textContent ?: "" }.trim()
                if (text.isNotEmpty()) out.add(text)
            }
        }
        if (out.isEmpty()) {
            // Tables / grouped shapes: collect every paragraph on the slide that has text.
            for (p in Dom.descendants(slideDom.documentElement, "p")) {
                val text = Dom.descendants(p, "t").joinToString("") { it.textContent ?: "" }.trim()
                if (text.isNotEmpty() && text !in out) out.add(text)
            }
        }
        return out
    }

    private fun readNotes(zip: ZipArchive, slidePath: String): String {
        val fileName = slidePath.substringAfterLast('/')
        val dir = slidePath.substringBeforeLast('/', "")
        val relPath = if (dir.isEmpty()) "ppt/slides/_rels/$fileName.rels" else "$dir/_rels/$fileName.rels"
        val rels = readRels(zip, relPath)
        val notesTarget = rels.entries.firstOrNull { it.key.contains("notesSlide") }?.value
        val notesPath = when {
            notesTarget == null -> "ppt/notesSlides/notesSlide${digitOf(fileName)}.xml"
            notesTarget.startsWith("/") -> notesTarget.removePrefix("/")
            else -> "ppt/" + notesTarget.removePrefix("../").removePrefix("./")
        }
        val entry = zip.find(notesPath) ?: return ""
        val dom = Dom.parse(entry.bytes)
        return Dom.descendants(dom.documentElement, "t").joinToString(" ") { (it.textContent ?: "").trim() }
            .replace(Regex("\\s+"), " ").trim()
    }

    private fun digitOf(name: String): String = name.filter(Char::isDigit).ifEmpty { "1" }

    private fun readRels(zip: ZipArchive, path: String): Map<String, String> {
        val entry = zip.findFirst(path) ?: return emptyMap()
        return runCatching {
            val dom = Dom.parse(entry.bytes)
            val map = HashMap<String, String>()
            for (rel in Dom.descendants(dom.documentElement, "Relationship")) {
                val id = Dom.attr(rel, "Id") ?: continue
                val type = Dom.attr(rel, "Type") ?: ""
                val target = Dom.attr(rel, "Target") ?: continue
                map[id] = target
                // Allow lookup by relationship type too.
                map[type.substringAfterLast('/')] = target
            }
            map
        }.getOrElse { emptyMap() }
    }
}
