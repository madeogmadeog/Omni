package com.pickle.alldocviewer.ui

import android.annotation.SuppressLint
import android.graphics.Color as AndroidColor
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import com.pickle.alldocviewer.core.HtmlDoc
import kotlin.math.roundToInt

const val BASE_FONT_PX = 17f

/** Holds the live WebView so Compose callbacks can drive search, tabs and font size. */
class WebViewHolder {
    var webView: WebView? = null
}

/** A WebView that renders parsed documents fully offline. */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun HtmlReader(
    doc: HtmlDoc,
    fontScale: Float,
    dark: Boolean,
    holder: WebViewHolder,
    modifier: Modifier = Modifier,
    onPageFinished: () -> Unit = {}
) {
    val html = remember(doc, dark) {
        HtmlTemplate.render(doc, (BASE_FONT_PX * fontScale).roundToInt(), dark)
    }

    DisposableEffect(Unit) {
        onDispose {
            holder.webView?.stopLoading()
            holder.webView?.destroy()
            holder.webView = null
        }
    }

    AndroidView(
        modifier = modifier,
        factory = { context ->
            WebView(context).apply {
                setBackgroundColor(AndroidColor.TRANSPARENT)
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = false
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                settings.blockNetworkLoads = true
                settings.loadsImagesAutomatically = true
                settings.setSupportZoom(false)
                settings.builtInZoomControls = false
                settings.displayZoomControls = false
                settings.mediaPlaybackRequiresUserGesture = true
                isVerticalScrollBarEnabled = true
                isHorizontalScrollBarEnabled = false
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                        val url = request?.url?.toString() ?: return true
                        // The viewer is offline: only same-page anchors and internal data URLs are allowed.
                        return !(url.startsWith("about:") || url.startsWith("data:") || url.startsWith("javascript:"))
                    }

                    override fun onPageFinished(view: WebView?, url: String?) {
                        super.onPageFinished(view, url)
                        view?.evaluateJavascript(
                            "omniSetScale(" + (BASE_FONT_PX * fontScale).roundToInt() + ")",
                            null
                        )
                        onPageFinished()
                    }
                }
                tag = html
                loadDataWithBaseURL(null, html, "text/html", "UTF-8", null)
                holder.webView = this
            }
        },
        update = { view ->
            if (view.tag != html) {
                view.tag = html
                view.loadDataWithBaseURL(null, html, "text/html", "UTF-8", null)
            }
        }
    )

    LaunchedEffect(fontScale) {
        holder.webView?.evaluateJavascript("omniSetScale(" + (BASE_FONT_PX * fontScale).roundToInt() + ")", null)
    }
}
