package com.pickle.alldocviewer.core

/** One entry of a document's table of contents. */
data class TocEntry(
    val title: String,
    val anchor: String,
    val level: Int = 1
)

/**
 * A document that has been parsed into HTML. [bodyHtml] is a fragment that is
 * wrapped with the viewer stylesheet by the Android layer.
 */
data class HtmlDoc(
    val title: String,
    val bodyHtml: String,
    val toc: List<TocEntry> = emptyList(),
    val formatLabel: String = "",
    val plainText: String = "",
    /** Extra tabs such as Excel sheets or HWP sections: label + anchor. */
    val tabs: List<TocEntry> = emptyList(),
    /** Non-fatal notes shown to the reader (e.g. "표는 일부만 표시"). */
    val notices: List<String> = emptyList()
)

/** Result of decoding a byte array into text. */
data class DecodedText(
    val text: String,
    val charsetName: String
)

/** Raised when a file cannot be opened by this app. */
class DocumentException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** Raised when a container (zip/ole) is malformed. */
class CorruptDocumentException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** The document families this app understands. */
enum class DocFormat(val label: String) {
    PDF("PDF"),
    HWPX("한글 문서 (HWPX)"),
    HWP("한글 문서 (HWP 5.0)"),
    DOCX("Word 문서"),
    DOC("Word 문서 (97-2003)"),
    XLSX("Excel 통합 문서"),
    XLS("Excel 통합 문서 (97-2003)"),
    PPTX("PowerPoint 프레젠테이션"),
    PPT("PowerPoint 프레젠테이션 (97-2003)"),
    EPUB("EPUB 전자책"),
    MARKDOWN("마크다운"),
    CSV("CSV 표"),
    TSV("TSV 표"),
    JSON("JSON"),
    XML("XML"),
    HTML("HTML"),
    CODE("텍스트/코드"),
    LOG("로그"),
    IMAGE("이미지"),
    ZIP("압축 파일"),
    UNKNOWN("알 수 없는 파일")
}
