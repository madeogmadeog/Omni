package com.pickle.alldocviewer

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.pickle.alldocviewer.core.ByteSource
import com.pickle.alldocviewer.core.DocFormat
import com.pickle.alldocviewer.core.DocumentEngine
import com.pickle.alldocviewer.core.DocumentException
import com.pickle.alldocviewer.core.Html
import com.pickle.alldocviewer.core.LoadedDocument
import com.pickle.alldocviewer.core.ZipArchive
import com.pickle.alldocviewer.data.DocumentRepository
import com.pickle.alldocviewer.data.RecentItem
import com.pickle.alldocviewer.data.RecentStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class OpenScreen(
    val document: LoadedDocument,
    val displayName: String,
    val uriString: String?,
    val format: DocFormat,
    val pdfFile: File? = null,
    val sizeBytes: Long = 0L,
    val insideArchive: String? = null
)

data class ViewerUiState(
    val loading: Boolean = false,
    val loadingName: String = "",
    val stack: List<OpenScreen> = emptyList(),
    val recents: List<RecentItem> = emptyList(),
    val error: String? = null
) {
    val screen: OpenScreen? get() = stack.lastOrNull()
}

class ViewerViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = DocumentRepository(application)
    private val recentStore = RecentStore(application)

    private val _state = MutableStateFlow(ViewerUiState(recents = recentStore.load()))
    val state: StateFlow<ViewerUiState> = _state.asStateFlow()

    fun openUri(uri: Uri, fallbackName: String? = null) {
        _state.update {
            it.copy(loading = true, loadingName = fallbackName ?: runCatching { repository.displayName(uri, fallbackName) }.getOrDefault("문서"), error = null)
        }
        viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                runCatching {
                    val opened = repository.open(uri, fallbackName)
                    val loaded = DocumentEngine.load(opened.source)
                    val format = DocumentEngine.detect(opened.name, opened.source)
                    val pdfFile = if (loaded is LoadedDocument.Pdf) repository.cachePdf(opened.source.bytes) else null
                    OpenScreen(
                        document = loaded,
                        displayName = opened.name,
                        uriString = uri.toString(),
                        format = format,
                        pdfFile = pdfFile,
                        sizeBytes = opened.size
                    )
                }
            }
            outcome.onSuccess { screen ->
                if (screen.document is LoadedDocument.Unsupported) {
                    _state.update { it.copy(loading = false, error = (screen.document as LoadedDocument.Unsupported).reason) }
                    return@onSuccess
                }
                val recent = RecentItem(
                    uri = uri.toString(),
                    name = screen.displayName,
                    size = screen.sizeBytes,
                    openedAt = System.currentTimeMillis(),
                    label = screen.format.label
                )
                recentStore.add(recent)
                _state.update {
                    it.copy(
                        loading = false,
                        stack = listOf(screen),
                        recents = recentStore.load()
                    )
                }
            }.onFailure { error ->
                _state.update {
                    it.copy(loading = false, error = friendlyError(error))
                }
            }
        }
    }

    fun openRecent(item: RecentItem) {
        val uri = runCatching { Uri.parse(item.uri) }.getOrNull()
        if (uri == null) {
            _state.update { it.copy(error = "최근 문서의 주소를 읽을 수 없습니다.") }
            return
        }
        openUri(uri, item.name)
    }

    fun openArchiveEntry(entryName: String) {
        val current = _state.value.screen ?: return
        val archive = current.document as? LoadedDocument.Archive ?: return
        val source = archive.source
        _state.update { it.copy(loading = true, loadingName = entryName) }
        viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                runCatching {
                    val zip = ZipArchive.read(source)
                    val item = zip.find(entryName)
                        ?: throw DocumentException("압축 파일 안에서 '$entryName'을(를) 찾을 수 없습니다.")
                    if (item.isDirectory) throw DocumentException("폴더는 열 수 없습니다.")
                    val loaded = DocumentEngine.loadEntry(source, item.name, item.bytes)
                    val format = DocumentEngine.detect(item.name, ByteSource(item.name, item.bytes))
                    val pdfFile = if (loaded is LoadedDocument.Pdf) repository.cachePdf(item.bytes) else null
                    val displayName = item.name.substringAfterLast('/')
                    OpenScreen(
                        document = loaded,
                        displayName = displayName,
                        uriString = current.uriString,
                        format = format,
                        pdfFile = pdfFile,
                        sizeBytes = item.size.toLong(),
                        insideArchive = current.displayName
                    )
                }
            }
            outcome.onSuccess { screen ->
                if (screen.document is LoadedDocument.Unsupported) {
                    _state.update {
                        it.copy(loading = false, error = (screen.document as LoadedDocument.Unsupported).reason)
                    }
                    return@onSuccess
                }
                _state.update { it.copy(loading = false, stack = it.stack + screen) }
            }.onFailure { error ->
                _state.update { it.copy(loading = false, error = friendlyError(error)) }
            }
        }
    }

    /** Returns true when a previous screen was shown. */
    fun goBack(): Boolean {
        val current = _state.value
        if (current.stack.size <= 1) return false
        _state.update { it.copy(stack = it.stack.dropLast(1)) }
        return true
    }

    fun goHome() {
        _state.update { it.copy(stack = emptyList()) }
    }

    fun dismissError() {
        _state.update { it.copy(error = null) }
    }

    fun removeRecent(uri: String) {
        recentStore.remove(uri)
        _state.update { it.copy(recents = recentStore.load()) }
    }

    fun clearRecents() {
        recentStore.clear()
        _state.update { it.copy(recents = emptyList()) }
    }

    private fun friendlyError(error: Throwable): String {
        val message = error.message
        return when {
            error is DocumentException && !message.isNullOrBlank() -> message
            error is OutOfMemoryError -> "문서가 너무 커서 메모리가 부족합니다."
            message.isNullOrBlank() -> "문서를 여는 중 문제가 발생했습니다."
            else -> "문서를 열 수 없습니다: $message"
        }
    }
}

/** Human readable file size used by the UI. */
fun formatSize(bytes: Long): String = Html.formatBytes(bytes)
