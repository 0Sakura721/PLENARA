package com.plenara.app.ui

import android.annotation.SuppressLint
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.plenara.app.agent.BlockParser
import com.plenara.app.agent.MemoryParser
import com.plenara.app.data.QuizAttemptEntity
import java.io.ByteArrayInputStream
import kotlinx.coroutines.delay

private sealed interface Segment {
    data class Plain(val text: String) : Segment
    data class Code(val language: String, val code: String) : Segment
    data class Widget(val html: String) : Segment
    data class Quiz(val body: String) : Segment
    data class Cards(val body: String) : Segment
    data class Plan(val body: String) : Segment
}

/**
 * Splits a reply into plain Markdown and fenced blocks. Line-based so a
 * still-streaming reply with an unclosed fence renders sensibly instead of
 * leaking raw backticks into the bubble.
 */
private fun parseSegments(raw: String): List<Segment> {
    val text = MemoryParser.stripForDisplay(raw)
    val lines = text.replace("\r\n", "\n").split('\n')
    val segments = mutableListOf<Segment>()
    val plain = StringBuilder()

    fun flushPlain() {
        val chunk = plain.toString().trim()
        if (chunk.isNotEmpty()) segments += Segment.Plain(chunk)
        plain.clear()
    }

    var i = 0
    while (i < lines.size) {
        val trimmed = lines[i].trim()
        if (trimmed.startsWith("```")) {
            flushPlain()
            val language = trimmed.removePrefix("```").trim().lowercase()
            val body = StringBuilder()
            i++
            while (i < lines.size && !lines[i].trim().startsWith("```")) {
                body.appendLine(lines[i])
                i++
            }
            if (i < lines.size) i++ // closing fence, if present
            val content = body.toString().trimEnd('\n')
            segments += when (language) {
                "html" -> Segment.Widget(content.trim())
                "plenara-quiz" -> Segment.Quiz(content)
                "plenara-cards" -> Segment.Cards(content)
                "plenara-plan" -> Segment.Plan(content)
                else -> Segment.Code(language, content)
            }
        } else {
            plain.appendLine(lines[i])
            i++
        }
    }
    flushPlain()
    if (segments.isEmpty() && text.isNotBlank()) segments += Segment.Plain(text)
    return segments
}

/**
 * Renders an assistant message: Markdown text, styled code blocks with a
 * copy button, model-generated HTML widgets in a sandboxed WebView, and
 * interactive quiz / flashcard / study-plan cards. plenara-memory blocks
 * are stripped before display.
 */
@Composable
fun MessageContent(
    raw: String,
    modifier: Modifier = Modifier,
    messageId: Long = 0,
    widgetsEnabled: Boolean = true,
    quizAttempt: QuizAttemptEntity? = null,
    planChecked: Set<Int> = emptySet(),
    onQuizAnswer: (selected: Int, correct: Boolean, concept: String?) -> Unit = { _, _, _ -> },
    onPlanToggle: (index: Int, checked: Boolean) -> Unit = { _, _ -> },
) {
    val segments = remember(raw) { parseSegments(raw) }
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        segments.forEach { segment ->
            when (segment) {
                is Segment.Plain -> MarkdownText(
                    text = segment.text,
                    modifier = Modifier.padding(vertical = 2.dp),
                )

                is Segment.Code -> CodeBlock(language = segment.language, code = segment.code)

                is Segment.Widget -> {
                    if (widgetsEnabled) {
                        WidgetCard(html = segment.html)
                    } else {
                        CodeBlock(language = "html", code = segment.html)
                    }
                }

                is Segment.Quiz -> {
                    val quiz = remember(segment.body) { BlockParser.parseQuiz(segment.body) }
                    if (quiz != null) {
                        // Key state by message so recycled bubbles don't leak answers.
                        key(messageId) {
                            QuizCard(
                                quiz = quiz,
                                attempt = quizAttempt,
                                onAnswer = onQuizAnswer,
                                modifier = Modifier.padding(vertical = 4.dp),
                            )
                        }
                    } else {
                        CodeBlock(language = "plenara-quiz", code = segment.body)
                    }
                }

                is Segment.Cards -> {
                    val cards = remember(segment.body) { BlockParser.parseCards(segment.body) }
                    if (!cards.isNullOrEmpty()) {
                        CardsPreview(
                            cards = cards,
                            modifier = Modifier.padding(vertical = 4.dp),
                        )
                    } else {
                        CodeBlock(language = "plenara-cards", code = segment.body)
                    }
                }

                is Segment.Plan -> {
                    val plan = remember(segment.body) { BlockParser.parsePlan(segment.body) }
                    if (plan != null) {
                        PlanCard(
                            plan = plan,
                            checked = planChecked,
                            onToggle = onPlanToggle,
                            modifier = Modifier.padding(vertical = 4.dp),
                        )
                    } else {
                        CodeBlock(language = "plenara-plan", code = segment.body)
                    }
                }
            }
        }
    }
}

@Composable
private fun CodeBlock(language: String, code: String) {
    val clipboard = LocalClipboardManager.current
    var copied by remember(code) { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(1500)
            copied = false
        }
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.07f)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = language.ifBlank { "代码" },
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            TextButton(
                onClick = {
                    clipboard.setText(AnnotatedString(code))
                    copied = true
                },
            ) {
                Text(text = if (copied) "已复制" else "复制")
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
        ) {
            SelectionContainer {
                Text(
                    text = code,
                    style = MaterialTheme.typography.bodyMedium,
                    fontFamily = FontFamily.Monospace,
                )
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
