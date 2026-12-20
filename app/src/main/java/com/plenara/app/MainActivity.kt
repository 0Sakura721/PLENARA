package com.plenara.app

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.lifecycle.viewmodel.compose.viewModel
import com.plenara.app.ui.PlenaraApp
import com.plenara.app.ui.PlenaraLaunchRequest
import com.plenara.app.ui.PlenaraTheme
import java.util.concurrent.atomic.AtomicLong

class MainActivity : ComponentActivity() {

    // Latest external entry (share sheet / process-text / widget /
    // notification), handed to PlenaraApp once and then cleared so a
    // configuration change never replays it.
    private var launchRequest by mutableStateOf<PlenaraLaunchRequest?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Only a fresh create parses the intent; recreation (rotation /
        // process restore) must not replay share/widget/OAuth entries.
        launchRequest = if (savedInstanceState == null) parseLaunchRequest(intent) else null
        intent = Intent()
        enableEdgeToEdge()
        setContent {
            val viewModel: PlenaraViewModel = viewModel()
            val prefs by viewModel.prefs.collectAsState()
            val density = LocalDensity.current
            // v0.7.0 PERF: stable Density instance so LocalDensity readers
            // are not invalidated by a fresh object on every recomposition.
            // Cold-start window background is the dark-safe
            // @color/plenara_window_background (#0E1621) in themes.xml.
            val scaledDensity = remember(density, prefs.fontScale) {
                Density(density.density, density.fontScale * prefs.fontScale)
            }
            CompositionLocalProvider(LocalDensity provides scaledDensity) {
                PlenaraTheme(prefs) {
                    Surface(
                        modifier = Modifier.fillMaxSize(),
                        color = MaterialTheme.colorScheme.background,
                    ) {
                        PlenaraApp(
                            viewModel = viewModel,
                            launchRequest = launchRequest,
                            onLaunchRequestConsumed = { launchRequest = null },
                        )
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        parseLaunchRequest(intent)?.let { launchRequest = it }
        setIntent(Intent())
    }

    /**
     * Translates an incoming intent into a [PlenaraLaunchRequest], or
     * null for a plain launcher / widget-root open. Handles ACTION_SEND
     * (text and image), ACTION_PROCESS_TEXT, the widget / notification
     * extras quick_ask / open_tab, and the MCP OAuth browser callback
     * plenara://mcp-oauth (code/state/error query params). Cold start
     * (onCreate) and hot start (onNewIntent) share this one path.
     */
    private fun parseLaunchRequest(intent: Intent?): PlenaraLaunchRequest? {
        intent ?: return null
        if (intent.action == Intent.ACTION_VIEW) {
            val uri = intent.data
            if (uri?.scheme == "plenara" && uri.host == "mcp-oauth") {
                val code = oauthParam(uri, "code")
                val state = oauthParam(uri, "state")
                val error = oauthParam(uri, "error")
                return PlenaraLaunchRequest(
                    id = nextRequestId.incrementAndGet(),
                    mcpOAuthCode = code,
                    mcpOAuthState = state,
                    // Bare callback with no params at all still routes
                    // to the ViewModel, which prompts explicitly.
                    mcpOAuthError = error
                        ?: if (code == null && state == null) "" else null,
                )
            }
        }
        var sharedText: String? = null
        var sharedImageUri: String? = null
        when (intent.action) {
            Intent.ACTION_SEND -> {
                val type = intent.type.orEmpty()
                if (type.startsWith("image/")) {
                    sharedImageUri = streamUri(intent)?.toString()
                }
                val text = intent.getStringExtra(Intent.EXTRA_TEXT)?.trim()
                val subject = intent.getStringExtra(Intent.EXTRA_SUBJECT)?.trim()
                sharedText = when {
                    text.isNullOrEmpty() -> subject
                    !subject.isNullOrEmpty() && !text.contains(subject) ->
                        "$subject\n$text"
                    else -> text
                }?.takeIf { it.isNotEmpty() }?.take(MAX_SHARED_TEXT)
                if (sharedImageUri == null && sharedText == null) return null
            }
            Intent.ACTION_PROCESS_TEXT -> {
                sharedText = intent.getStringExtra(Intent.EXTRA_PROCESS_TEXT)
                    ?.trim()?.takeIf { it.isNotEmpty() }?.take(MAX_SHARED_TEXT)
                    ?: return null
            }
        }
        // 小部件快捷提问带 focus_input：打开学习页并聚焦输入框弹键盘
        // （冷启动走 onCreate、热启动走 onNewIntent，同一解析路径）。
        val quickAsk = intent.getBooleanExtra("quick_ask", false) ||
            intent.getBooleanExtra("focus_input", false)
        val openTab = intent.getStringExtra("open_tab")
        if (sharedText == null && sharedImageUri == null && !quickAsk && openTab == null) {
            return null
        }
        return PlenaraLaunchRequest(
            id = nextRequestId.incrementAndGet(),
            initialSharedText = sharedText,
            initialSharedImageUri = sharedImageUri,
            quickAsk = quickAsk,
            openTab = openTab,
        )
    }

    /** OAuth callback param from the query, fragment as fallback. */
    private fun oauthParam(uri: Uri, name: String): String? =
        uri.getQueryParameter(name) ?: uri.fragment
            ?.split('&')
            ?.firstNotNullOfOrNull { pair ->
                val eq = pair.indexOf('=')
                if (eq > 0 && Uri.decode(pair.substring(0, eq)) == name) {
                    Uri.decode(pair.substring(eq + 1))
                } else {
                    null
                }
            }

    private fun streamUri(intent: Intent): Uri? {
        val fromExtra = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
        }
        // Some senders only put the image in ClipData.
        return fromExtra ?: intent.clipData?.takeIf { it.itemCount > 0 }
            ?.getItemAt(0)?.uri
    }

    private companion object {
        const val MAX_SHARED_TEXT = 20_000
        val nextRequestId = AtomicLong(0)
    }
}
