package com.plenara.app.agent

import android.annotation.SuppressLint
import android.content.Context
import android.os.SystemClock
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import java.io.ByteArrayInputStream
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import org.json.JSONTokener

/**
 * Result of one [JsSandbox.run] call.
 *
 * [output] is the captured console output plus, when the code's completion
 * value is not `undefined`, that value as a final line. Capped at 8000 chars.
 * [error] is empty on success; on failure it holds the JS error (with stack
 * when available) or a sandbox-level message (timeout, load failure, ...).
 */
data class JsRunResult(
    val ok: Boolean,
    val output: String,
    val error: String,
    val durationMs: Long,
)

/**
 * Runs untrusted JavaScript in a hidden, throwaway WebView.
 *
 * Isolation model:
 * - A fresh WebView per run, created/used/destroyed on the main thread and
 *   never attached to a window. No `addJavascriptInterface` bridge at all, so
 *   JS has no path back into Kotlin objects.
 * - Network is blocked three ways: `blockNetworkLoads`, a WebViewClient that
 *   refuses every navigation and answers every subresource request with an
 *   empty response, and a CSP of `default-src 'none'` on the host page.
 * - File/content access and DOM storage are disabled; nothing persists
 *   between runs.
 *
 * Execution model: the user code is embedded as a JSON string literal into a
 * small wrapper script and run with indirect `eval`, so the completion value
 * of the last expression is the result. If that value is a Promise it is
 * awaited. Because `evaluateJavascript` cannot await a Promise (its callback
 * fires immediately with the serialized Promise object), the wrapper stores
 * its JSON result on `window.__plenaraResult` when finished — synchronously
 * or after the Promise settles — and Kotlin polls for it. Top-level `return`
 * and top-level `await` are therefore not supported; wrap such code in an
 * (async) IIFE, whose returned Promise is awaited.
 *
 * Timeout: [run]'s `timeoutMs` bounds the JS execution phase; page load gets
 * an additional fixed allowance. On timeout (or caller cancellation) the
 * WebView is stopped and destroyed from the main thread. The JS itself runs
 * on the WebView's own thread/process, so destroying from main works even
 * when JS is stuck in an infinite loop; the polling callback simply never
 * fires and the coroutine timeout is what unblocks us.
 *
 * [run] never throws, except that caller cancellation propagates as
 * [CancellationException] (after the WebView has been destroyed).
 */
object JsSandbox {

    /** Extra budget for WebView creation + host page load, on top of timeoutMs. */
    private const val PAGE_LOAD_ALLOWANCE_MS = 3000L
    private const val POLL_INTERVAL_MS = 40L
    private const val MAX_OUTPUT_CHARS = 8000
    private const val MAX_ERROR_CHARS = 4000
    private const val TRUNCATION_MARKER = "\n…（已截断）"
    private const val TIMEOUT_ERROR = "JS 执行超时（>3 秒），已终止。可能是死循环。"

    private const val HOST_HTML =
        "<!DOCTYPE html><html><head><meta charset=\"utf-8\">" +
            "<meta http-equiv=\"Content-Security-Policy\" " +
            "content=\"default-src 'none'; script-src 'unsafe-inline'\">" +
            "</head><body></body></html>"

    /**
     * Wrapper script; `__PLENARA_CODE__` is replaced with the user code as a
     * JSON string literal (see [buildWrapperScript]). Console output is
     * budget-capped in JS so a logging loop cannot OOM before the timeout.
     */
    private val WRAPPER_TEMPLATE = """
        (function () {
          var logs = [];
          var logChars = 0;
          var finished = false;
          function cap(s, n) {
            s = String(s);
            return s.length > n ? s.slice(0, n) + '…' : s;
          }
          function safe(v) {
            try {
              if (v === undefined) return '';
              if (v === null) return 'null';
              var t = typeof v;
              if (t === 'string') return cap(v, 4000);
              if (t === 'number' || t === 'boolean') return String(v);
              if (t === 'bigint') return String(v) + 'n';
              if (t === 'function' || t === 'symbol') return cap(String(v), 1000);
              if (v instanceof Error) return cap(String(v.stack || v), 4000);
              var seen = new WeakSet();
              var s = JSON.stringify(v, function (k, val) {
                if (typeof val === 'bigint') return String(val) + 'n';
                if (val && typeof val === 'object') {
                  if (seen.has(val)) return '[Circular]';
                  seen.add(val);
                }
                return val;
              });
              if (s === undefined) return cap(String(v), 4000);
              return cap(s, 4000);
            } catch (e) {
              try { return cap(String(v), 4000); } catch (e2) { return '[unprintable]'; }
            }
          }
          function fmt(v) { return v === undefined ? 'undefined' : safe(v); }
          function pushLog(line) {
            if (logs.length >= 200 || logChars >= 16000) return;
            line = cap(line, 2000);
            logs.push(line);
            logChars += line.length;
          }
          ['log', 'info', 'warn', 'error', 'debug'].forEach(function (k) {
            console[k] = function () {
              try {
                pushLog(Array.prototype.map.call(arguments, fmt).join(' '));
              } catch (e) { /* logging must never break user code */ }
            };
          });
          window.addEventListener('error', function (ev) {
            pushLog('Error: ' + cap(String((ev && ev.message) || ev), 1000));
          });
          window.addEventListener('unhandledrejection', function (ev) {
            var r = ev && ev.reason;
            pushLog('UnhandledRejection: ' + cap(String((r && r.stack) || r), 1000));
          });
          function finish(ok, value, error) {
            if (finished) return;
            finished = true;
            try {
              window.__plenaraResult = JSON.stringify({
                ok: ok, logs: logs, value: value, error: cap(error, 4000)
              });
            } catch (e) {
              window.__plenaraResult = JSON.stringify({
                ok: false, logs: [], value: '', error: cap(String(e), 4000)
              });
            }
          }
          try {
            var result = (0, eval)(__PLENARA_CODE__);
            if (result && typeof result.then === 'function') {
              result.then(
                function (v) { finish(true, safe(v), ''); },
                function (e) { finish(false, '', String((e && e.stack) || e)); }
              );
            } else {
              finish(true, safe(result), '');
            }
          } catch (e) {
            finish(false, '', String((e && e.stack) || e));
          }
          return 'started';
        })()
    """.trimIndent()

    suspend fun run(
        context: Context,
        code: String,
        timeoutMs: Long = 3000,
    ): JsRunResult {
        val startedAt = SystemClock.elapsedRealtime()
        fun elapsed(): Long = SystemClock.elapsedRealtime() - startedAt
        var webView: WebView? = null
        return try {
            val result = withContext(Dispatchers.Main) {
                try {
                    withTimeoutOrNull(timeoutMs + PAGE_LOAD_ALLOWANCE_MS) {
                        execute(context, code, timeoutMs) { created -> webView = created }
                    }
                } finally {
                    // Runs on success, timeout, error and caller cancellation:
                    // the WebView never outlives this call.
                    destroyQuietly(webView)
                    webView = null
                }
            }
            // Null means the overall budget (load allowance + timeoutMs) ran
            // out before execute() produced a result, e.g. a stuck page load.
            (result ?: JsRunResult(false, "", TIMEOUT_ERROR, 0))
                .copy(durationMs = elapsed())
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            // Includes MissingWebViewPackageException when no WebView
            // provider is installed, and any other platform failure.
            JsRunResult(
                ok = false,
                output = "",
                error = "JS 沙箱启动失败：${t.message ?: t.javaClass.simpleName}"
                    .take(MAX_ERROR_CHARS),
                durationMs = elapsed(),
            )
        }
    }

    /**
     * Creates the WebView, loads the host page, evaluates the wrapper and
     * polls for its result. Must be called on the main thread. The returned
     * [JsRunResult.durationMs] is a placeholder (0); [run] fills in the real
     * value. Throws only [CancellationException].
     */
    @SuppressLint("SetJavaScriptEnabled")
    @Suppress("DEPRECATION") // allowFileAccessFromFileURLs etc.: still the way to close these doors
    private suspend fun execute(
        context: Context,
        code: String,
        timeoutMs: Long,
        onCreated: (WebView) -> Unit,
    ): JsRunResult {
        val webView = WebView(context.applicationContext ?: context)
        onCreated(webView)
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = false
            databaseEnabled = false
            allowFileAccess = false
            allowContentAccess = false
            allowFileAccessFromFileURLs = false
            allowUniversalAccessFromFileURLs = false
            blockNetworkLoads = true
            cacheMode = WebSettings.LOAD_NO_CACHE
            loadsImagesAutomatically = false
            mediaPlaybackRequiresUserGesture = true
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(false)
            setGeolocationEnabled(false)
        }

        val pageLoaded = suspendCancellableCoroutine<Boolean> { cont ->
            webView.webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(
                    view: WebView?,
                    request: WebResourceRequest?,
                ): Boolean = true // block every navigation

                override fun shouldInterceptRequest(
                    view: WebView?,
                    request: WebResourceRequest?,
                ): WebResourceResponse = WebResourceResponse(
                    "text/plain",
                    "utf-8",
                    ByteArrayInputStream(ByteArray(0)),
                )

                override fun onPageFinished(view: WebView?, url: String?) {
                    if (cont.isActive) cont.resume(true)
                }

                override fun onReceivedError(
                    view: WebView?,
                    request: WebResourceRequest?,
                    error: WebResourceError?,
                ) {
                    if (request?.isForMainFrame == true && cont.isActive) {
                        cont.resume(false)
                    }
                }
            }
            webView.loadDataWithBaseURL(null, HOST_HTML, "text/html", "utf-8", null)
        }
        if (!pageLoaded) {
            return JsRunResult(false, "", "JS 沙箱页面加载失败。", 0)
        }

        // Fire and forget: the callback would only say "started". The real
        // result lands on window.__plenaraResult (see WRAPPER_TEMPLATE).
        webView.evaluateJavascript(buildWrapperScript(code), null)

        // Bound the execution phase itself by timeoutMs; the outer timeout in
        // run() additionally covers page load. If JS is stuck in a loop, the
        // poll callback never fires and this timeout is what rescues us.
        val raw = withTimeoutOrNull(timeoutMs) {
            var value: String? = null
            while (value == null) {
                val polled = suspendCancellableCoroutine<String?> { cont ->
                    webView.evaluateJavascript("window.__plenaraResult || null") { v ->
                        if (cont.isActive) cont.resume(v)
                    }
                }
                if (polled != null && polled != "null") {
                    value = polled
                } else {
                    delay(POLL_INTERVAL_MS)
                }
            }
            value
        } ?: return JsRunResult(false, "", TIMEOUT_ERROR, 0)

        return parseResult(raw)
    }

    private fun buildWrapperScript(code: String): String =
        // JSONObject.quote produces a valid JS string literal for arbitrary
        // code (quotes, newlines, unicode). The template holds the
        // placeholder exactly once, and replace() does not rescan the
        // inserted code, so user code containing the placeholder is safe.
        WRAPPER_TEMPLATE.replace("__PLENARA_CODE__", JSONObject.quote(code))

    /**
     * Decodes an `evaluateJavascript` return value: a JSON-encoded string
     * whose content is itself the wrapper's JSON result object.
     */
    private fun parseResult(raw: String): JsRunResult {
        return try {
            val decoded = JSONTokener(raw).nextValue() as? String
                ?: return JsRunResult(
                    false, "",
                    "JS 结果解码失败：${raw.take(200)}", 0,
                )
            val obj = JSONObject(decoded)
            val lines = mutableListOf<String>()
            val logs = obj.optJSONArray("logs")
            if (logs != null) {
                for (i in 0 until logs.length()) {
                    lines.add(logs.optString(i))
                }
            }
            val value = obj.optString("value", "")
            if (value.isNotEmpty()) lines.add(value)
            var output = lines.joinToString("\n")
            if (output.length > MAX_OUTPUT_CHARS) {
                output = output.take(MAX_OUTPUT_CHARS - TRUNCATION_MARKER.length) +
                    TRUNCATION_MARKER
            }
            JsRunResult(
                ok = obj.optBoolean("ok", false),
                output = output,
                error = obj.optString("error", "").take(MAX_ERROR_CHARS),
                durationMs = 0,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            JsRunResult(
                false, "",
                "JS 结果解析失败：${t.message ?: t.javaClass.simpleName}"
                    .take(MAX_ERROR_CHARS),
                0,
            )
        }
    }

    /** Main thread only. Never throws. */
    private fun destroyQuietly(webView: WebView?) {
        if (webView == null) return
        try {
            webView.stopLoading()
        } catch (_: Throwable) {
        }
        try {
            webView.webViewClient = WebViewClient()
        } catch (_: Throwable) {
        }
        try {
            webView.destroy()
        } catch (_: Throwable) {
        }
    }
}
