package com.pickle.alldocviewer.core

import org.w3c.dom.Element
import java.util.Base64

/** Reads EPUB 2/3 books: OPF spine, navigation and inline images as data URIs. */
object EpubParser {

    fun parse(source: ByteSource): HtmlDoc {
        val zip = ZipArchive.read(source)
        val container = zip.findFirst("META-INF/container.xml")
            ?: throw DocumentException("EPUB 컨테이너(container.xml)를 찾을 수 없습니다.")
        val containerDom = Dom.parse(container.bytes)
        val rootFilePath = Dom.descendants(containerDom.documentElement, "rootfile")
            .firstOrNull()
            ?.let { Dom.attr(it, "full-path") }
            ?: throw DocumentException("EPUB 패키지 경로를 찾을 수 없습니다.")

        val opf = zip.find(rootFilePath) ?: throw DocumentException("EPUB 패키지($rootFilePath)를 찾을 수 없습니다.")
        val opfDom = Dom.parse(opf.bytes)
        val opfDir = rootFilePath.substringBeforeLast('/', "")

        val manifest = HashMap<String, Pair<String, String>>() // id -> (href, mediaType)
        for (item in Dom.descendants(opfDom.documentElement, "item")) {
            val id = Dom.attr(item, "id") ?: continue
            val href = Dom.attr(item, "href") ?: continue
            val media = Dom.attr(item, "media-type") ?: ""
            manifest[id] = href to media
        }

        val spine = ArrayList<String>()
        val spineElement = Dom.descendants(opfDom.documentElement, "spine").firstOrNull()
        if (spineElement != null) {
            for (itemref in Dom.children(spineElement)) {
                if (Dom.name(itemref) != "itemref") continue
                val idref = Dom.attr(itemref, "idref") ?: continue
                manifest[idref]?.let { spine.add(it.first) }
            }
        }
        if (spine.isEmpty()) {
            // Fall back to every XHTML item in manifest order.
            manifest.values.filter { it.second.contains("xhtml") }.forEach { spine.add(it.first) }
        }

        // Navigation: EPUB3 nav document, else EPUB2 NCX.
        val navTitles = readNavTitles(zip, opfDom, manifest, opfDir)
        val ncxTitles = if (navTitles.isEmpty()) readNcxTitles(zip, opfDom, manifest, opfDir) else emptyMap()

        val sectionIds = HashMap<String, String>()
        spine.forEachIndexed { index, href ->
            sectionIds[navKey(href)] = "ch-${index + 1}"
            sectionIds[href.substringAfterLast('/')] = "ch-${index + 1}"
        }

        val sb = StringBuilder()
        val toc = ArrayList<TocEntry>()
        val plain = StringBuilder()
        var chapters = 0

        spine.forEachIndexed { index, href ->
            val entry = zip.find(resolve(opfDir, href)) ?: zip.find(href) ?: return@forEachIndexed
            val html = TextDecoder.decode(entry.bytes).text
            val chapterTitle = navTitles[navKey(href)] ?: navTitles[href.substringAfterLast('/')] ?: ncxTitles[navKey(href)]
            val anchor = "ch-${index + 1}"
            val body = extractBody(html)
            val withImages = inlineResources(body, zip, opfDir, href)
            val rewritten = rewriteLinks(withImages, sectionIds)

            chapters++
            sb.append("<section class=\"epub-chapter\" id=\"$anchor\" data-chapter=\"${index + 1}\">")
            if (!chapterTitle.isNullOrBlank()) {
                sb.append("<h2 class=\"chapter-title\">").append(Html.escape(chapterTitle)).append("</h2>")
                toc.add(TocEntry(chapterTitle, anchor))
            }
            sb.append(rewritten)
            sb.append("</section>")
            plain.append(stripTags(rewritten)).append('\n')
        }

        if (chapters == 0) throw DocumentException("EPUB의 본문 문서를 찾을 수 없습니다.")

        val title = Dom.descendants(opfDom.documentElement, "title").firstOrNull()?.textContent?.trim()
            ?.ifBlank { null } ?: TextFormats.baseName(source.name)

        return HtmlDoc(
            title = title,
            bodyHtml = sb.toString(),
            toc = toc,
            formatLabel = "EPUB 전자책",
            plainText = plain.toString(),
            notices = listOf("챕터 ${chapters}개 · 오프라인 렌더링")
        )
    }

    private fun navKey(href: String): String = href.substringAfterLast('/').substringBefore('#')

    private fun resolve(baseDir: String, href: String): String {
        val clean = href.substringBefore('#')
        val raw = if (baseDir.isEmpty()) clean else "$baseDir/$clean"
        val parts = ArrayDeque<String>()
        for (segment in raw.split('/')) {
            when (segment) {
                "", "." -> Unit
                ".." -> if (parts.isNotEmpty()) parts.removeLast()
                else -> parts.addLast(segment)
            }
        }
        return parts.joinToString("/")
    }

    private fun readNavTitles(zip: ZipArchive, opfDom: org.w3c.dom.Document, manifest: Map<String, Pair<String, String>>, opfDir: String): Map<String, String> {
        val navHref = manifest.values.firstOrNull { it.second.contains("nav") }?.first
            ?: manifest.values.firstOrNull { it.first.endsWith("nav.xhtml") }?.first
            ?: return emptyMap()
        val entry = zip.find(resolve(opfDir, navHref)) ?: return emptyMap()
        return runCatching {
            val dom = Dom.parse(entry.bytes)
            val map = HashMap<String, String>()
            for (a in Dom.descendants(dom.documentElement, "a")) {
                val href = Dom.attr(a, "href") ?: continue
                val text = (a.textContent ?: "").trim()
                if (text.isNotEmpty()) map[navKey(href)] = text
            }
            map
        }.getOrElse { emptyMap() }
    }

    private fun readNcxTitles(zip: ZipArchive, opfDom: org.w3c.dom.Document, manifest: Map<String, Pair<String, String>>, opfDir: String): Map<String, String> {
        val ncxId = Dom.descendants(opfDom.documentElement, "spine").firstOrNull()?.let { Dom.attr(it, "toc") }
        val ncxHref = ncxId?.let { manifest[it]?.first } ?: manifest.values.firstOrNull { it.second.contains("ncx") }?.first
            ?: return emptyMap()
        val entry = zip.find(resolve(opfDir, ncxHref)) ?: return emptyMap()
        return runCatching {
            val dom = Dom.parse(entry.bytes)
            val map = HashMap<String, String>()
            for (navPoint in Dom.descendants(dom.documentElement, "navPoint")) {
                val label = Dom.descendants(navPoint, "text").firstOrNull()?.textContent?.trim() ?: continue
                val src = Dom.descendants(navPoint, "content").firstOrNull()?.let { Dom.attr(it, "src") } ?: continue
                map[navKey(src)] = label
            }
            map
        }.getOrElse { emptyMap() }
    }

    private val BODY_REGEX = Regex("(?is)<body[^>]*>(.*)</body>")

    private fun extractBody(html: String): String {
        val match = BODY_REGEX.find(html)
        return match?.groupValues?.get(1) ?: html
    }

    private fun inlineResources(body: String, zip: ZipArchive, opfDir: String, chapterHref: String): String {
        val chapterDir = resolve(opfDir, chapterHref).substringBeforeLast('/', "")
        val imgRegex = Regex("(?i)<img[^>]+src\\s*=\\s*[\"']([^\"']+)[\"'][^>]*>")
        return imgRegex.replace(body) { match ->
            val src = match.groupValues[1]
            if (src.startsWith("data:") || src.startsWith("http")) {
                match.value
            } else {
                val path = resolve(chapterDir, src)
                val entry = zip.find(path)
                if (entry == null) {
                    match.value
                } else {
                    val mime = mimeFor(path)
                    val encoded = Base64.getEncoder().encodeToString(entry.bytes)
                    match.value.replace(src, "data:$mime;base64,$encoded")
                }
            }
        }
    }

    private fun rewriteLinks(html: String, sectionIds: Map<String, String>): String {
        val hrefRegex = Regex("(?i)href\\s*=\\s*[\"']([^\"']+)[\"']")
        return hrefRegex.replace(html) { match ->
            val href = match.groupValues[1]
            if (href.startsWith("http") || href.startsWith("mailto:") || href.startsWith("data:") || href.startsWith("#")) {
                match.value
            } else {
                val key = navKey(href)
                val anchor = sectionIds[key]
                if (anchor != null) "href=\"#$anchor\"" else match.value
            }
        }
    }

    private fun mimeFor(path: String): String = when (path.substringAfterLast('.', "").lowercase()) {
        "png" -> "image/png"
        "gif" -> "image/gif"
        "svg" -> "image/svg+xml"
        "webp" -> "image/webp"
        else -> "image/jpeg"
    }

    private fun stripTags(html: String): String =
        html.replace(Regex("(?is)<(script|style)[^>]*>.*?</\\1>"), " ")
            .replace(Regex("(?s)<[^>]+>"), " ")
            .replace("&nbsp;", " ")
            .replace(Regex("\\s+"), " ")
            .trim()

    @Suppress("unused")
    private fun unusedElement(e: Element) = e
}
