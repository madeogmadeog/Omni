package com.pickle.alldocviewer.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Slideshow
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.ui.graphics.vector.ImageVector
import com.pickle.alldocviewer.core.DocFormat

/** Icon per document family, shared by the home list, archive browser and reader. */
fun iconForFormat(format: DocFormat): ImageVector = when (format) {
    DocFormat.PDF -> Icons.Rounded.PictureAsPdf
    DocFormat.HWP, DocFormat.HWPX, DocFormat.DOC, DocFormat.DOCX -> Icons.Rounded.Description
    DocFormat.XLS, DocFormat.XLSX, DocFormat.CSV, DocFormat.TSV -> Icons.Rounded.TableChart
    DocFormat.PPT, DocFormat.PPTX -> Icons.Rounded.Slideshow
    DocFormat.EPUB -> Icons.Rounded.MenuBook
    DocFormat.IMAGE -> Icons.Rounded.Image
    DocFormat.ZIP -> Icons.Rounded.Archive
    DocFormat.MARKDOWN, DocFormat.JSON, DocFormat.XML, DocFormat.HTML,
    DocFormat.CODE, DocFormat.LOG -> Icons.Rounded.Code
    DocFormat.UNKNOWN -> Icons.Rounded.Description
}

fun formatForFileName(name: String): DocFormat {
    return when (name.substringAfterLast('.', "").lowercase()) {
        "pdf" -> DocFormat.PDF
        "hwp" -> DocFormat.HWP
        "hwpx" -> DocFormat.HWPX
        "doc" -> DocFormat.DOC
        "docx" -> DocFormat.DOCX
        "xls" -> DocFormat.XLS
        "xlsx" -> DocFormat.XLSX
        "csv" -> DocFormat.CSV
        "tsv" -> DocFormat.TSV
        "ppt" -> DocFormat.PPT
        "pptx" -> DocFormat.PPTX
        "epub" -> DocFormat.EPUB
        "md", "markdown" -> DocFormat.MARKDOWN
        "json" -> DocFormat.JSON
        "xml" -> DocFormat.XML
        "html", "htm" -> DocFormat.HTML
        "log" -> DocFormat.LOG
        "zip" -> DocFormat.ZIP
        "png", "jpg", "jpeg", "webp", "gif", "bmp", "heic" -> DocFormat.IMAGE
        else -> DocFormat.CODE
    }
}
