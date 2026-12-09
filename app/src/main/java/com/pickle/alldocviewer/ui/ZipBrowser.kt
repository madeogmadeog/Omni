package com.pickle.alldocviewer.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Slideshow
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pickle.alldocviewer.core.LoadedDocument
import com.pickle.alldocviewer.core.ZipOutlineItem
import com.pickle.alldocviewer.formatSize

/** Lists the contents of a zip archive and opens documents inside it. */
@Composable
fun ZipBrowser(
    document: LoadedDocument.Archive,
    onOpenEntry: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val items = document.outline
    if (items.isEmpty()) {
        Text(
            text = "압축 파일이 비어 있습니다.",
            modifier = modifier.padding(24.dp),
            style = MaterialTheme.typography.bodyLarge
        )
        return
    }
    Column(modifier = modifier.fillMaxSize()) {
        Text(
            text = "${document.source.name} · ${items.count { !it.isDirectory }}개 파일",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)
        )
        HorizontalDivider()
        LazyColumn(Modifier.fillMaxSize()) {
            items(items, key = { it.name }) { item ->
                ZipRow(item, onClick = { if (!item.isDirectory) onOpenEntry(item.name) })
            }
        }
    }
}

@Composable
private fun ZipRow(item: ZipOutlineItem, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = !item.isDirectory, onClick = onClick)
            .padding(start = 16.dp + (item.depth * 14).dp, end = 16.dp, top = 11.dp, bottom = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Start
    ) {
        Icon(
            imageVector = if (item.isDirectory) Icons.Rounded.Folder else iconFor(item.name),
            contentDescription = null,
            modifier = Modifier.size(22.dp),
            tint = if (item.isDirectory) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = item.name.substringAfterLast('/').ifBlank { item.name },
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = if (item.isDirectory) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface
            )
        }
        if (!item.isDirectory) {
            Spacer(Modifier.width(8.dp))
            Text(
                text = formatSize(item.size),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

private fun iconFor(name: String): ImageVector {
    return when (name.substringAfterLast('.', "").lowercase()) {
        "pdf" -> Icons.Rounded.PictureAsPdf
        "xls", "xlsx", "csv", "tsv" -> Icons.Rounded.TableChart
        "ppt", "pptx" -> Icons.Rounded.Slideshow
        "epub" -> Icons.Rounded.MenuBook
        "zip" -> Icons.Rounded.Archive
        "png", "jpg", "jpeg", "webp", "gif", "bmp", "heic" -> Icons.Rounded.Image
        "md", "txt", "json", "xml", "log" -> Icons.Rounded.Code
        else -> Icons.Rounded.Description
    }
}
