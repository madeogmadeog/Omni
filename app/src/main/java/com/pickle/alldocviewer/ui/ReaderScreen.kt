package com.pickle.alldocviewer.ui

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.List
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pickle.alldocviewer.OpenScreen
import com.pickle.alldocviewer.core.HtmlDoc
import com.pickle.alldocviewer.core.LoadedDocument
import com.pickle.alldocviewer.core.TocEntry
import com.pickle.alldocviewer.formatSize
import kotlinx.coroutines.delay
import org.json.JSONObject
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderScreen(
    screen: OpenScreen,
    dark: Boolean,
    onBack: () -> Unit,
    onOpenEntry: (String) -> Unit
) {
    val context = LocalContext.current
    val htmlDoc: HtmlDoc? = (screen.document as? LoadedDocument.Html)?.doc

    val holder = remember(screen) { WebViewHolder() }
    var showSearch by remember(screen) { mutableStateOf(false) }
    var query by remember(screen) { mutableStateOf("") }
    var hits by remember(screen) { mutableIntStateOf(0) }
    var hitIndex by remember(screen) { mutableIntStateOf(0) }
    var showFontSheet by remember { mutableStateOf(false) }
    var showTocSheet by remember { mutableStateOf(false) }
    var fontScale by remember { mutableFloatStateOf(loadFontScale(context)) }
    var selectedTab by remember(screen) { mutableStateOf(htmlDoc?.tabs?.firstOrNull()?.anchor) }
    var nightMode by rememberSaveable(screen.displayName) { mutableStateOf(false) }
    var pdfPage by rememberSaveable(screen.displayName) { mutableIntStateOf(0) }
    var pdfPageCount by remember { mutableIntStateOf(0) }

    val isPdf = screen.document is LoadedDocument.Pdf
    val tocEntries: List<TocEntry> = htmlDoc?.toc.orEmpty()

    fun runJs(script: String, callback: ((String) -> Unit)? = null) {
        val view = holder.webView
        if (view == null) {
            callback?.invoke("")
            return
        }
        if (callback == null) {
            view.evaluateJavascript(script, null)
        } else {
            view.evaluateJavascript(script) { value -> callback(value ?: "") }
        }
    }

    LaunchedEffect(query, showSearch) {
        if (!showSearch) return@LaunchedEffect
        delay(250)
        if (query.isBlank()) {
            hits = 0
            hitIndex = 0
            runJs("omniClear()")
            return@LaunchedEffect
        }
        val quoted = JSONObject.quote(query)
        runJs("omniFind($quoted)") { result ->
            val count = result.trim().trim('"').toIntOrNull() ?: 0
            hits = count
            hitIndex = if (count > 0) 1 else 0
        }
    }

    LaunchedEffect(fontScale) {
        saveFontScale(context, fontScale)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "뒤로")
                    }
                },
                title = {
                    Column {
                        Text(
                            text = screen.displayName,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val subtitle = buildString {
                            append(screen.format.label)
                            if (screen.sizeBytes > 0) append(" · ").append(formatSize(screen.sizeBytes))
                            if (isPdf && pdfPageCount > 0) append(" · ").append(pdfPageCount).append("쪽")
                        }
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                },
                actions = {
                    if (htmlDoc != null) {
                        IconButton(onClick = {
                            showSearch = !showSearch
                            if (!showSearch) {
                                query = ""
                                hits = 0
                                runJs("omniClear()")
                            }
                        }) {
                            Icon(Icons.Rounded.Search, contentDescription = "문서 검색")
                        }
                        IconButton(onClick = { showFontSheet = true }) {
                            Icon(Icons.Rounded.TextFields, contentDescription = "글자 크기")
                        }
                        if (tocEntries.isNotEmpty()) {
                            IconButton(onClick = { showTocSheet = true }) {
                                Icon(Icons.AutoMirrored.Rounded.List, contentDescription = "목차")
                            }
                        }
                    }
                    if (isPdf) {
                        IconButton(onClick = { nightMode = !nightMode }) {
                            Icon(
                                if (nightMode) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                                contentDescription = if (nightMode) "주간 모드" else "야간 반전"
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        },
        bottomBar = {
            if (isPdf && pdfPageCount > 1) {
                PdfPager(
                    page = pdfPage,
                    pageCount = pdfPageCount,
                    onPage = { pdfPage = it }
                )
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            if (showSearch) {
                SearchPanel(
                    query = query,
                    onQueryChange = { query = it },
                    hits = hits,
                    index = hitIndex,
                    onNext = {
                        runJs("omniNext()") { value ->
                            val index = value.trim().trim('"').toIntOrNull() ?: 0
                            if (index > 0) hitIndex = index
                        }
                    },
                    onPrev = {
                        runJs("omniPrev()") { value ->
                            val index = value.trim().trim('"').toIntOrNull() ?: 0
                            if (index > 0) hitIndex = index
                        }
                    },
                    onClose = {
                        showSearch = false
                        query = ""
                        hits = 0
                        runJs("omniClear()")
                    }
                )
            }

            val tabs = htmlDoc?.tabs.orEmpty()
            if (tabs.size > 1) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    tabs.forEach { tab ->
                        FilterChip(
                            selected = selectedTab == tab.anchor,
                            onClick = {
                                selectedTab = tab.anchor
                                runJs("omniTab(${JSONObject.quote(tab.anchor)})")
                            },
                            label = { Text(tab.title) }
                        )
                    }
                }
                HorizontalDivider()
            }

            Box(Modifier.weight(1f)) {
                when (val document = screen.document) {
                    is LoadedDocument.Html -> HtmlReader(
                        doc = document.doc,
                        fontScale = fontScale,
                        dark = dark,
                        holder = holder,
                        modifier = Modifier.fillMaxSize(),
                        onPageFinished = {
                            selectedTab?.let { runJs("omniTab(${JSONObject.quote(it)})") }
                        }
                    )
                    is LoadedDocument.Pdf -> {
                        val file = screen.pdfFile
                        if (file != null) {
                            PdfReader(
                                file = file,
                                page = pdfPage,
                                nightMode = nightMode,
                                onPageCount = { count ->
                                    pdfPageCount = count
                                    if (pdfPage >= count) pdfPage = 0
                                },
                                onError = { },
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            MissingContent("PDF 파일을 준비하지 못했습니다.")
                        }
                    }
                    is LoadedDocument.Image -> ImageReader(
                        bytes = document.source.bytes,
                        modifier = Modifier.fillMaxSize()
                    )
                    is LoadedDocument.Archive -> ZipBrowser(
                        document = document,
                        onOpenEntry = onOpenEntry,
                        modifier = Modifier.fillMaxSize()
                    )
                    is LoadedDocument.Unsupported -> MissingContent(document.reason)
                }
            }
        }
    }

    if (showFontSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showFontSheet = false },
            sheetState = sheetState
        ) {
            FontSheet(
                fontScale = fontScale,
                onScaleChange = { fontScale = it },
                onReset = { fontScale = 1f }
            )
        }
    }

    if (showTocSheet && tocEntries.isNotEmpty()) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showTocSheet = false },
            sheetState = sheetState
        ) {
            Column(Modifier.padding(bottom = 24.dp)) {
                Text(
                    text = "목차",
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp)
                )
                LazyColumn {
                    items(tocEntries) { entry ->
                        TextButton(
                            onClick = {
                                showTocSheet = false
                                runJs("omniGoto(${JSONObject.quote(entry.anchor)})")
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = entry.title,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = ((entry.level - 1).coerceIn(0, 4) * 14).dp),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchPanel(
    query: String,
    onQueryChange: (String) -> Unit,
    hits: Int,
    index: Int,
    onNext: () -> Unit,
    onPrev: () -> Unit,
    onClose: () -> Unit
) {
    Surface(tonalElevation = 2.dp) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
            OutlinedTextField(
                value = query,
                onValueChange = onQueryChange,
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("문서에서 찾기") },
                singleLine = true,
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                trailingIcon = {
                    IconButton(onClick = onClose) {
                        Icon(Icons.Rounded.Close, contentDescription = "검색 닫기")
                    }
                }
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = when {
                        query.isBlank() -> "검색어를 입력하세요"
                        hits == 0 -> "일치하는 내용이 없습니다"
                        else -> "${hits}개 중 ${index}"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f).padding(start = 6.dp)
                )
                IconButton(onClick = onPrev, enabled = hits > 0) {
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, contentDescription = "이전 결과")
                }
                IconButton(onClick = onNext, enabled = hits > 0) {
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = "다음 결과")
                }
            }
        }
    }
}

@Composable
private fun FontSheet(
    fontScale: Float,
    onScaleChange: (Float) -> Unit,
    onReset: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp)
            .padding(bottom = 28.dp)
    ) {
        Text("글자 크기", style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(4.dp))
        Text(
            "본문을 읽기 편한 크기로 조절하세요.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(18.dp))
        Text(
            text = "다봐 뷰어에서 문서를 읽고 있습니다.",
            style = MaterialTheme.typography.bodyLarge.copy(
                fontSize = (17 * fontScale).sp
            )
        )
        Spacer(Modifier.height(18.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("가", style = MaterialTheme.typography.labelMedium)
            Slider(
                value = fontScale,
                onValueChange = onScaleChange,
                valueRange = 0.75f..2.2f,
                steps = 14,
                modifier = Modifier.weight(1f).padding(horizontal = 12.dp)
            )
            Text("가", style = MaterialTheme.typography.headlineSmall)
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "${(fontScale * 100).roundToInt()}%",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = onReset) { Text("기본 크기") }
        }
    }
}

@Composable
private fun PdfPager(
    page: Int,
    pageCount: Int,
    onPage: (Int) -> Unit
) {
    Surface(tonalElevation = 3.dp) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = { if (page > 0) onPage(page - 1) }, enabled = page > 0) {
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, contentDescription = "이전 쪽")
            }
            Slider(
                value = page.toFloat(),
                onValueChange = { onPage(it.roundToInt().coerceIn(0, (pageCount - 1).coerceAtLeast(0))) },
                valueRange = 0f..(pageCount - 1).coerceAtLeast(0).toFloat(),
                steps = (pageCount - 2).coerceAtLeast(0),
                modifier = Modifier.weight(1f).padding(horizontal = 8.dp)
            )
            IconButton(
                onClick = { if (page < pageCount - 1) onPage(page + 1) },
                enabled = page < pageCount - 1
            ) {
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = "다음 쪽")
            }
            Spacer(Modifier.width(4.dp))
            Text(
                text = "${page + 1} / $pageCount",
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.width(64.dp),
                maxLines = 1
            )
        }
    }
}

@Composable
private fun MissingContent(message: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(
            text = message,
            modifier = Modifier.padding(28.dp),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

private fun loadFontScale(context: Context): Float {
    val prefs = context.getSharedPreferences("viewer_ui", Context.MODE_PRIVATE)
    return prefs.getFloat("font_scale", 1f).coerceIn(0.75f, 2.2f)
}

private fun saveFontScale(context: Context, scale: Float) {
    context.getSharedPreferences("viewer_ui", Context.MODE_PRIVATE)
        .edit()
        .putFloat("font_scale", scale)
        .apply()
}
