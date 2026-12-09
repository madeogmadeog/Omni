package com.pickle.alldocviewer.ui

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.File
import kotlin.math.max

/** Renders PDF pages with Android's built-in PdfRenderer (no network, no extra library). */
class PdfPageRenderer(private val file: File) : Closeable {

    private val descriptor: ParcelFileDescriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    private val renderer: PdfRenderer = PdfRenderer(descriptor)

    val pageCount: Int get() = renderer.pageCount

    @Synchronized
    fun renderPage(index: Int, targetWidthPx: Int): Bitmap? {
        if (index !in 0 until pageCount) return null
        val page = renderer.openPage(index)
        return try {
            val width = max(1, targetWidthPx)
            val height = max(1, (page.height.toFloat() / page.width.toFloat() * width).toInt())
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(AndroidColor.WHITE)
            val matrix = Matrix().apply {
                setScale(width.toFloat() / page.width.toFloat(), height.toFloat() / page.height.toFloat())
            }
            page.render(bitmap, null, matrix, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            bitmap
        } finally {
            page.close()
        }
    }

    override fun close() {
        runCatching { renderer.close() }
        runCatching { descriptor.close() }
    }
}

@Composable
fun PdfReader(
    file: File,
    page: Int,
    nightMode: Boolean,
    onPageCount: (Int) -> Unit,
    onError: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val renderer = remember(file) {
        runCatching { PdfPageRenderer(file) }.getOrElse { error ->
            onError("PDF를 열 수 없습니다: ${error.message ?: "알 수 없는 오류"}")
            null
        }
    }
    DisposableEffect(renderer) {
        onDispose { renderer?.close() }
    }

    var bitmap by remember { mutableStateOf<Bitmap?>(null) }
    var failed by remember { mutableStateOf(false) }

    LaunchedEffect(renderer) {
        renderer?.let {
            onPageCount(it.pageCount)
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(if (nightMode) Color(0xFF0B0C0F.toInt()) else Color(0xFFF2F2F5.toInt()))
            .clipToBounds()
    ) {
        val widthPx = with(LocalDensity.current) { maxWidth.toPx() * 1.6f }
        LaunchedEffect(renderer, page, widthPx) {
            if (renderer == null) return@LaunchedEffect
            bitmap = null
            failed = false
            val result = runCatching {
                withContext(Dispatchers.IO) { renderer.renderPage(page, widthPx.toInt()) }
            }
            result.onFailure { failed = true }
            bitmap = result.getOrNull()
        }

        val current = bitmap
        if (current != null) {
            ZoomableImage(
                bitmap = current,
                invert = nightMode,
                modifier = Modifier.fillMaxSize()
            )
        } else if (failed) {
            Text(
                text = "페이지를 표시할 수 없습니다.",
                modifier = Modifier.align(Alignment.Center).padding(24.dp),
                style = MaterialTheme.typography.bodyLarge
            )
        } else {
            CircularProgressIndicator(Modifier.align(Alignment.Center))
        }
    }
}

/** Pinch-to-zoom / pan image surface with double-tap zoom. */
@Composable
fun ZoomableImage(
    bitmap: Bitmap,
    invert: Boolean = false,
    modifier: Modifier = Modifier
) {
    var scale by remember(bitmap) { mutableFloatStateOf(1f) }
    var offset by remember(bitmap) { mutableStateOf(Offset.Zero) }
    var boxSize by remember { mutableStateOf(IntSize.Zero) }

    val transformState = rememberTransformableState { zoomChange, panChange, _ ->
        val next = (scale * zoomChange).coerceIn(1f, 6f)
        scale = next
        offset = if (next <= 1.001f) {
            Offset.Zero
        } else {
            val maxX = (boxSize.width * (next - 1f)) / 2f
            val maxY = (boxSize.height * (next - 1f)) / 2f
            Offset(
                x = (offset.x + panChange.x).coerceIn(-maxX, maxX),
                y = (offset.y + panChange.y).coerceIn(-maxY, maxY)
            )
        }
    }

    val invertFilter = remember {
        ColorFilter.colorMatrix(
            ColorMatrix(
                floatArrayOf(
                    -1f, 0f, 0f, 0f, 255f,
                    0f, -1f, 0f, 0f, 255f,
                    0f, 0f, -1f, 0f, 255f,
                    0f, 0f, 0f, 1f, 0f
                )
            )
        )
    }

    Box(
        modifier = modifier
            .onSizeChanged { boxSize = it }
            .pointerInput(bitmap) {
                detectTapGestures(
                    onDoubleTap = {
                        if (scale > 1.2f) {
                            scale = 1f
                            offset = Offset.Zero
                        } else {
                            scale = 2.5f
                        }
                    }
                )
            }
            .transformable(transformState),
        contentAlignment = Alignment.Center
    ) {
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = null,
            colorFilter = if (invert) invertFilter else null,
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = offset.x
                    translationY = offset.y
                }
        )
    }
}

@Composable
fun ImageReader(
    bytes: ByteArray,
    modifier: Modifier = Modifier
) {
    var bitmap by remember(bytes) { mutableStateOf<Bitmap?>(null) }
    var failed by remember(bytes) { mutableStateOf(false) }

    LaunchedEffect(bytes) {
        val decoded = withContext(Dispatchers.IO) {
            runCatching { ImageDecoding.decode(bytes) }.getOrNull()
        }
        bitmap = decoded
        failed = decoded == null
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
            .clipToBounds()
    ) {
        val current = bitmap
        if (current != null) {
            ZoomableImage(current, modifier = Modifier.fillMaxSize())
        } else if (failed) {
            Text(
                text = "이 기기에서 이 이미지 형식을 표시할 수 없습니다.",
                modifier = Modifier.align(Alignment.Center).padding(24.dp),
                style = MaterialTheme.typography.bodyLarge
            )
        } else {
            CircularProgressIndicator(Modifier.align(Alignment.Center))
        }
    }
}

@Composable
fun PageChip(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        modifier = modifier
            .background(
                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                RoundedCornerShape(8.dp)
            )
            .padding(horizontal = 8.dp, vertical = 3.dp),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}
