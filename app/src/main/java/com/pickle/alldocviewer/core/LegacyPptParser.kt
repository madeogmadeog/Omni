package com.pickle.alldocviewer.core

/** Reads text from legacy PowerPoint 97-2003 (.ppt) binary files. */
object LegacyPptParser {

    private const val TYPE_DOCUMENT = 0x03E8
    private const val TYPE_SLIDE = 0x03EE
    private const val TYPE_NOTES = 0x03F0
    private const val TYPE_TEXT_CHARS = 0x0FA0
    private const val TYPE_TEXT_BYTES = 0x0FA8
    private const val TYPE_SLIDE_LIST_WITH_TEXT = 0x0FF0

    private class SlideText(val lines: MutableList<String> = ArrayList(), var isNotes: Boolean = false)

    fun parse(source: ByteSource): HtmlDoc {
        val ole = Ole2File.open(source)
        val stream = ole.stream("PowerPoint Document")
            ?: throw DocumentException("PowerPoint 문서 스트림을 찾을 수 없습니다.")

        val slides = ArrayList<SlideText>()
        val loose = ArrayList<String>()

        fun readTextAtoms(start: Int, length: Int, target: MutableList<String>) {
            val end = minOf(start + length, stream.size)
            val sb = StringBuilder()
            if (start + 2 <= end) {
                val first = u16(stream, start)
                val isUtf16 = first == 0x0D || first == 0x0A || first == 0x20 || first >= 0x0020 && (stream[start + 1].toInt() == 0)
                if (isUtf16) {
                    var p = start
                    while (p + 1 < end) {
                        val code = u16(stream, p)
                        p += 2
                        if (code == 0) continue
                        sb.append(code.toChar())
                    }
                } else {
                    for (p in start until end) {
                        val b = stream[p].toInt() and 0xFF
                        if (b != 0) sb.append(b.toChar())
                    }
                }
            }
            splitText(sb.toString(), target)
        }

        fun walk(start: Int, length: Int, depth: Int, current: SlideText?) {
            if (depth > 32) return
            var p = start
            val end = minOf(start + length, stream.size)
            while (p + 8 <= end) {
                val verInstance = u16(stream, p)
                val recType = u16(stream, p + 2)
                val recLen = u32(stream, p + 4).toInt()
                val dataStart = p + 8
                if (recLen < 0 || dataStart + recLen > end) return
                val isContainer = (verInstance and 0x0F) == 0x0F
                when (recType) {
                    TYPE_SLIDE -> {
                        val slide = SlideText()
                        slides.add(slide)
                        if (isContainer) walk(dataStart, recLen, depth + 1, slide)
                    }
                    TYPE_NOTES -> {
                        if (isContainer) walk(dataStart, recLen, depth + 1, SlideText(isNotes = true))
                    }
                    TYPE_DOCUMENT, TYPE_SLIDE_LIST_WITH_TEXT -> {
                        if (isContainer) walk(dataStart, recLen, depth + 1, current)
                    }
                    TYPE_TEXT_CHARS, TYPE_TEXT_BYTES -> {
                        val target = current?.lines ?: loose
                        readTextAtoms(dataStart, recLen, target)
                    }
                    else -> {
                        if (isContainer) walk(dataStart, recLen, depth + 1, current)
                    }
                }
                p = dataStart + recLen
            }
        }

        walk(0, stream.size, 0, null)

        val meaningful = slides.filter { it.lines.isNotEmpty() }
        val sb = StringBuilder()
        val toc = ArrayList<TocEntry>()
        val plain = StringBuilder()

        if (meaningful.isEmpty()) {
            if (loose.isEmpty()) {
                sb.append("<p class=\"notice\">슬라이드에서 텍스트를 찾지 못했습니다. (이미지 중심 프레젠테이션일 수 있습니다.)</p>")
            } else {
                sb.append("<section class=\"slide\">")
                loose.forEach { sb.append("<p>").append(Html.escape(it)).append("</p>") }
                sb.append("</section>")
            }
        } else {
            meaningful.forEachIndexed { index, slide ->
                val anchor = "slide-${index + 1}"
                val title = slide.lines.firstOrNull()?.take(80) ?: "슬라이드 ${index + 1}"
                toc.add(TocEntry(title, anchor))
                sb.append("<section class=\"slide\" id=\"$anchor\">")
                sb.append("<div class=\"slide-num\">SLIDE ${index + 1}</div>")
                sb.append("<h3 class=\"slide-title\">").append(Html.escape(title)).append("</h3>")
                sb.append("<div class=\"slide-body\">")
                slide.lines.drop(1).forEach { line ->
                    sb.append("<p>").append(Html.escape(line)).append("</p>")
                }
                sb.append("</div></section>")
                plain.append(slide.lines.joinToString("\n")).append('\n')
            }
        }

        return HtmlDoc(
            title = TextFormats.baseName(source.name),
            bodyHtml = sb.toString(),
            toc = toc,
            formatLabel = "PowerPoint (.ppt)",
            plainText = plain.toString(),
            notices = listOf("PowerPoint 97-2003 형식 · 텍스트만 추출", "슬라이드 ${meaningful.size}장")
        )
    }

    private fun splitText(text: String, target: MutableList<String>) {
        if (text.isBlank()) return
        text.split('\r', '\n', '\u000B')
            .map { it.trim().replace("\u0000", "") }
            .filter { it.isNotEmpty() }
            .forEach { target.add(it) }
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
