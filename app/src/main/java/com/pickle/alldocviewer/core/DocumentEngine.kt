package com.pickle.alldocviewer.core

/** What the Android layer should display. */
sealed interface LoadedDocument {
    data class Html(val doc: HtmlDoc) : LoadedDocument
    data class Pdf(val source: ByteSource) : LoadedDocument
    data class Image(val source: ByteSource) : LoadedDocument
    data class Archive(
        val source: ByteSource,
        val outline: List<ZipOutlineItem>
    ) : LoadedDocument
    data class Unsupported(val name: String, val reason: String) : LoadedDocument
}

/**
 * Format detection and dispatch for every supported document family.
 * This object is free of Android imports so it can be unit tested on the JVM.
 */
object DocumentEngine {

    private val IMAGE_EXTENSIONS = setOf("png", "jpg", "jpeg", "webp", "gif", "bmp", "heic", "heif", "avif", "jfif", "ico")
    private val PLAIN_TEXT_EXTENSIONS = setOf(
        "txt", "text", "log", "nfo", "ini", "conf", "cfg", "properties", "env", "gitignore", "editorconfig"
    )
    private val CODE_EXTENSIONS = mapOf(
        "kt" to "Kotlin", "kts" to "Kotlin", "java" to "Java", "py" to "Python", "js" to "JavaScript",
        "mjs" to "JavaScript", "cjs" to "JavaScript", "ts" to "TypeScript", "tsx" to "TypeScript",
        "jsx" to "JavaScript", "c" to "C", "h" to "C", "cpp" to "C++", "cc" to "C++", "hpp" to "C++",
        "cs" to "C#", "go" to "Go", "rs" to "Rust", "rb" to "Ruby", "php" to "PHP", "swift" to "Swift",
        "sh" to "Shell", "bash" to "Shell", "zsh" to "Shell", "bat" to "Batch", "ps1" to "PowerShell",
        "sql" to "SQL", "css" to "CSS", "scss" to "SCSS", "less" to "LESS", "yaml" to "YAML",
        "yml" to "YAML", "toml" to "TOML", "gradle" to "Gradle", "dockerfile" to "Dockerfile",
        "makefile" to "Makefile", "r" to "R", "lua" to "Lua", "dart" to "Dart", "vue" to "Vue"
    )

    fun extensionOf(name: String): String {
        val base = name.substringAfterLast('/').substringAfterLast('\\')
        val ext = base.substringAfterLast('.', "")
        return ext.lowercase()
    }

    fun detect(name: String, source: ByteSource): DocFormat {
        val ext = extensionOf(name)
        when (ext) {
            "pdf" -> return DocFormat.PDF
            "hwpx" -> return DocFormat.HWPX
            "hwp" -> return DocFormat.HWP
            "docx" -> return DocFormat.DOCX
            "doc" -> return DocFormat.DOC
            "xlsx", "xlsm" -> return DocFormat.XLSX
            "xls" -> return DocFormat.XLS
            "pptx" -> return DocFormat.PPTX
            "ppt" -> return DocFormat.PPT
            "epub" -> return DocFormat.EPUB
            "md", "markdown", "mdown", "mkd" -> return DocFormat.MARKDOWN
            "csv" -> return DocFormat.CSV
            "tsv", "tab" -> return DocFormat.TSV
            "json", "jsonc" -> return DocFormat.JSON
            "xml", "xsd", "plist", "svg" -> return DocFormat.XML
            "html", "htm", "xhtml" -> return DocFormat.HTML
            "log" -> return DocFormat.LOG
            "zip" -> return DocFormat.ZIP
        }
        if (ext in IMAGE_EXTENSIONS) return DocFormat.IMAGE

        // Signature based detection when the extension is missing or lies.
        if (source.looksLikePdf()) return DocFormat.PDF
        if (isImageSignature(source.bytes)) return DocFormat.IMAGE
        if (source.looksLikeZip()) {
            if (source.bytes.size > 30) {
                val zip = runCatching { ZipArchive.read(source) }.getOrNull()
                if (zip != null) {
                    if (zip.find("mimetype")?.bytes?.toString(Charsets.UTF_8)?.trim() == "application/epub+zip") return DocFormat.EPUB
                    if (zip.find("word/document.xml") != null) return DocFormat.DOCX
                    if (zip.find("xl/workbook.xml") != null) return DocFormat.XLSX
                    if (zip.find("ppt/presentation.xml") != null) return DocFormat.PPTX
                    if (zip.findFirst("Contents/content.hpf") != null ||
                        zip.items.any { Regex("^Contents/section\\d+\\.xml$").matches(it.name) }
                    ) return DocFormat.HWPX
                }
            }
            return DocFormat.ZIP
        }
        if (source.looksLikeOle()) {
            val ole = runCatching { Ole2File.open(source) }.getOrNull()
            if (ole != null) {
                if (ole.stream("FileHeader") != null) return DocFormat.HWP
                if (ole.stream("WordDocument") != null) return DocFormat.DOC
                if (ole.stream("Workbook") != null || ole.stream("Book") != null) return DocFormat.XLS
                if (ole.stream("PowerPoint Document") != null) return DocFormat.PPT
            }
        }
        if (ext in CODE_EXTENSIONS.keys) return DocFormat.CODE
        if (ext in PLAIN_TEXT_EXTENSIONS) return DocFormat.CODE
        if (isProbablyText(source.bytes)) return DocFormat.CODE
        return DocFormat.UNKNOWN
    }

    fun load(source: ByteSource): LoadedDocument {
        val format = detect(source.name, source)
        return when (format) {
            DocFormat.PDF -> LoadedDocument.Pdf(source)
            DocFormat.IMAGE -> LoadedDocument.Image(source)
            DocFormat.ZIP -> {
                val outline = outlineZip(source)
                LoadedDocument.Archive(source, outline)
            }
            DocFormat.UNKNOWN -> LoadedDocument.Unsupported(
                source.name,
                "지원하지 않는 파일 형식입니다. (${Html.formatBytes(source.size.toLong())})"
            )
            else -> LoadedDocument.Html(parseAsHtml(source, format))
        }
    }

    fun loadEntry(archive: ByteSource, entryName: String, entryBytes: ByteArray): LoadedDocument {
        val entrySource = ByteSource(entryName, entryBytes)
        val format = detect(entryName, entrySource)
        if (format == DocFormat.ZIP) {
            return LoadedDocument.Archive(entrySource, outlineZip(entrySource))
        }
        if (format == DocFormat.PDF) return LoadedDocument.Pdf(entrySource)
        if (format == DocFormat.IMAGE) return LoadedDocument.Image(entrySource)
        if (format == DocFormat.UNKNOWN) {
            return LoadedDocument.Unsupported(entryName, "이 파일 형식은 미리보기를 지원하지 않습니다.")
        }
        return LoadedDocument.Html(parseAsHtml(entrySource, format))
    }

    fun parseAsHtml(source: ByteSource, format: DocFormat = detect(source.name, source)): HtmlDoc {
        return when (format) {
            DocFormat.HWPX -> HwpxParser.parse(source)
            DocFormat.HWP -> HwpParser.parse(source)
            DocFormat.DOCX -> DocxParser.parse(source)
            DocFormat.DOC -> LegacyDocParser.parse(source)
            DocFormat.XLSX -> XlsxParser.parse(source)
            DocFormat.XLS -> LegacyXlsParser.parse(source)
            DocFormat.PPTX -> PptxParser.parse(source)
            DocFormat.PPT -> LegacyPptParser.parse(source)
            DocFormat.EPUB -> EpubParser.parse(source)
            DocFormat.MARKDOWN -> {
                val decoded = TextDecoder.decode(source.bytes)
                MarkdownParser.render(decoded.text, TextFormats.baseName(source.name))
                    .copy(plainText = decoded.text, notices = listOf("문자 인코딩: ${decoded.charsetName}"))
            }
            DocFormat.CSV -> {
                val decoded = TextDecoder.decode(source.bytes)
                val delimiter = if (extensionOf(source.name) == "tsv") '\t' else TextFormats.guessDelimiter(decoded.text)
                TextFormats.csv(source.name, decoded.text, decoded.charsetName, delimiter, "CSV 표")
            }
            DocFormat.TSV -> {
                val decoded = TextDecoder.decode(source.bytes)
                TextFormats.csv(source.name, decoded.text, decoded.charsetName, '\t', "TSV 표")
            }
            DocFormat.JSON -> {
                val decoded = TextDecoder.decode(source.bytes)
                TextFormats.json(source.name, decoded.text, decoded.charsetName)
            }
            DocFormat.XML -> {
                val decoded = TextDecoder.decode(source.bytes)
                TextFormats.xml(source.name, decoded.text, decoded.charsetName)
            }
            DocFormat.HTML -> {
                val decoded = TextDecoder.decode(source.bytes)
                TextFormats.htmlSource(source.name, decoded.text, decoded.charsetName)
            }
            DocFormat.LOG -> {
                val decoded = TextDecoder.decode(source.bytes)
                TextFormats.code(source.name, decoded.text, decoded.charsetName, "Log", "로그")
            }
            DocFormat.CODE -> {
                val decoded = TextDecoder.decode(source.bytes)
                val ext = extensionOf(source.name)
                if (ext in PLAIN_TEXT_EXTENSIONS || ext.isEmpty()) {
                    val label = if (ext == "log") "로그" else "텍스트"
                    TextFormats.code(source.name, decoded.text, decoded.charsetName, "text", label)
                } else {
                    val language = CODE_EXTENSIONS[ext] ?: "Text"
                    TextFormats.code(source.name, decoded.text, decoded.charsetName, language, "코드")
                }
            }
            DocFormat.PDF -> throw DocumentException("PDF는 페이지 렌더러로 표시합니다.")
            DocFormat.IMAGE -> throw DocumentException("이미지는 이미지 뷰어로 표시합니다.")
            DocFormat.ZIP -> throw DocumentException("압축 파일은 압축 브라우저로 표시합니다.")
            DocFormat.UNKNOWN -> throw DocumentException("지원하지 않는 형식입니다.")
        }
    }

    private fun isProbablyText(bytes: ByteArray): Boolean {
        if (bytes.isEmpty()) return true
        val sample = minOf(bytes.size, 4096)
        var control = 0
        for (i in 0 until sample) {
            val v = bytes[i].toInt() and 0xFF
            if (v == 0) return false
            if (v < 9 || (v in 14..31)) control++
        }
        return control * 100 / sample < 2
    }

    private fun isImageSignature(bytes: ByteArray): Boolean {
        if (bytes.size < 12) return false
        val png = bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() && bytes[2] == 0x4E.toByte()
        val jpg = bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte()
        val gif = bytes[0] == 'G'.code.toByte() && bytes[1] == 'I'.code.toByte() && bytes[2] == 'F'.code.toByte()
        val bmp = bytes[0] == 'B'.code.toByte() && bytes[1] == 'M'.code.toByte()
        val webp = bytes[0] == 'R'.code.toByte() && bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte() && bytes[3] == 'F'.code.toByte() &&
            bytes[8] == 'W'.code.toByte() && bytes[9] == 'E'.code.toByte()
        val heic = bytes.size > 11 && bytes[4] == 'f'.code.toByte() && bytes[5] == 't'.code.toByte() &&
            bytes[6] == 'y'.code.toByte() && bytes[7] == 'p'.code.toByte()
        return png || jpg || gif || bmp || webp || heic
    }

    /** For the Home screen format chips. */
    fun supportedSummary(): List<Pair<String, String>> = listOf(
        "PDF" to "pdf",
        "한글" to "hwp · hwpx",
        "Word" to "doc · docx",
        "Excel" to "xls · xlsx · csv · tsv",
        "PowerPoint" to "ppt · pptx",
        "EPUB" to "epub",
        "텍스트" to "md · txt · log · json · xml · 코드",
        "이미지" to "jpg · png · webp · heic …",
        "압축" to "zip (내부 문서 바로 열기)"
    )
}
