package com.plenara.app.ui

import android.annotation.SuppressLint
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.plenara.app.agent.MemoryParser
import java.io.ByteArrayInputStream

private sealed interface Segment {
    data class Plain(val text: String) : Segment
    data class Code(val language: String, val code: String) : Segment
    data class Widget(val html: String) : Segment
}

private val fenceRegex = Regex(
    """```([A-Za-z0-9_-]*)\s*\n(.*?)```""",
    setOf(RegexOption.DOT_MATCHES_ALL),
)

private fun parseSegments(raw: String): List<Segment> {
    val text = MemoryParser.stripForDisplay(raw)
    val segments = mutableListOf<Segment>()
    var cursor = 0
    for (match in fenceRegex.findAll(text)) {
        val before = text.substring(cursor, match.range.first).trim()
        if (before.isNotEmpty()) segments += Segment.Plain(before)
        val language = match.groupValues[1].lowercase()
        val body = match.groupValues[2].trim()
        segments += if (language == "html") Segment.Widget(body) else Segment.Code(language, body)
        cursor = match.range.last + 1
    }
    val tail = text.substring(cursor).trim()
    if (tail.isNotEmpty()) segments += Segment.Plain(tail)
    if (segments.isEmpty() && text.isNotBlank()) segments += Segment.Plain(text)
    return segments
}

/**
 * Renders an assistant message: plain text, styled code blocks, and
 * model-generated HTML widgets in a sandboxed WebView.
 */
@Composable
fun MessageContent(raw: String, modifier: Modifier = Modifier) {
    val segments = remember(raw) { parseSegments(raw) }
    Column(modifier = modifier) {
        segments.forEach { segment ->
            when (segment) {
                is Segment.Plain -> Text(
                    text = segment.text,
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.padding(vertical = 2.dp),
                )
                is Segment.Code -> Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .padding(12.dp),
                ) {
                    Text(
                        text = segment.code,
                        style = MaterialTheme.typography.bodyMedium,
                        fontFamily = FontFamily.Monospace,
                    )
                }
                is Segment.Widget -> WidgetCard(html = segment.html)
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun WidgetCard(html: String) {
    val context = LocalContext.current
    val webView = remember {
        WebView(context).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = false
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.allowFileAccessFromFileURLs = false
            settings.allowUniversalAccessFromFileURLs = false
            settings.setSupportMultipleWindows(false)
            webViewClient = object : WebViewClient() {
                // Sandbox: the widget may not reach the network at all.
                override fun shouldInterceptRequest(
                    view: WebView?,
                    request: WebResourceRequest?,
                ): WebResourceResponse =
                    WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))

                override fun shouldOverrideUrlLoading(
                    view: WebView?,
                    request: WebResourceRequest?,
                ): Boolean = true
            }
        }
    }
    DisposableEffect(webView) {
        onDispose { webView.destroy() }
    }
    val document = remember(html) { wrapWidgetHtml(html) }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surface),
    ) {
        AndroidView(
            factory = { webView },
            update = { view ->
                if (view.tag != document) {
                    view.tag = document
                    view.loadDataWithBaseURL(null, document, "text/html", "utf-8", null)
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .height(340.dp),
        )
    }
}

private fun wrapWidgetHtml(html: String): String {
    val csp = "<meta http-equiv=\"Content-Security-Policy\" " +
        "content=\"default-src 'none'; script-src 'unsafe-inline'; " +
        "style-src 'unsafe-inline'; img-src data:; font-src data:\">"
    val viewport = "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">"
    val baseStyle = "<style>body{font-family:sans-serif;margin:12px;color:#14201f;" +
        "background:#fdfcf8}input[type=range]{width:100%}</style>"
    return if (html.contains("<html", ignoreCase = true)) {
        // Inject sandbox headers right after <head> when present.
        val headEnd = html.indexOf('>', html.indexOf("<head", ignoreCase = true))
        if (html.contains("<head", ignoreCase = true) && headEnd >= 0) {
            html.substring(0, headEnd + 1) + csp + viewport + baseStyle + html.substring(headEnd + 1)
        } else {
            html
        }
    } else {
        "<!DOCTYPE html><html><head><meta charset=\"utf-8\">$csp$viewport$baseStyle</head>" +
            "<body>$html</body></html>"
    }
}
