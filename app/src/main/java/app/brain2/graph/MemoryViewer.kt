package app.brain2.graph

import android.view.ViewGroup
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.viewinterop.AndroidView
import app.brain2.core.ui.LocalTokens
import app.brain2.AppGraph
import app.brain2.memory.Brain2Memory

/**
 * relate-memory's memory graph viewer: the people, places and things memory knows, linked by the facts about them, with
 * the words each came from (a note by its name, a chat by its date) and a timeline of what was learned when.
 *
 * The page is made on the phone from memory and shown offline: JavaScript runs in it, but it can't load anything from
 * the network, and links never leave it. It wears Brain2's look (see [GraphSkin]), in Brain2's light theme whatever the
 * phone's setting, like the rest of the app.
 *
 * @param refresh Change it to load the page again, e.g. after memory learned something.
 */
@Composable
fun MemoryViewer(graph: AppGraph, modifier: Modifier = Modifier, refresh: Int = 0) {
    val tokens = LocalTokens.current
    val page by produceState<Result<String>?>(null, refresh) {
        // A second try: right after Brain2 restarts, the memory file can still be held by the process that just ended.
        var result: Result<String> = Result.failure(IllegalStateException("not loaded"))
        for (attempt in 1..3) {
            result = runCatching { GraphSkin.apply(graph.memory.use { it.graphHtml(Brain2Memory.USER, title = "Brain2's memory", theme = "light", embedded = true) }, tokens) }
            if (result.isSuccess) break
            kotlinx.coroutines.delay(800L * attempt)
        }
        value = result
    }
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        when (val p = page) {
            null -> CircularProgressIndicator()
            else -> p.fold(
                onSuccess = { html ->
                    AndroidView(
                        factory = { ctx ->
                            WebView(ctx).apply {
                                // Full size: with "wrap content" the page collapses to nothing.
                                layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                                settings.javaScriptEnabled = true
                                settings.blockNetworkLoads = true
                                settings.allowFileAccess = false
                                settings.allowContentAccess = false
                                // Brain2's page colour while the graph loads, instead of a white or black flash.
                                setBackgroundColor(tokens.canvas.toArgb())
                                webViewClient = object : WebViewClient() {
                                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true
                                }
                            }
                        },
                        update = { w ->
                            if (w.tag != html.hashCode()) { w.tag = html.hashCode(); w.loadDataWithBaseURL(GraphSkin.BASE_URL, html, "text/html", "utf-8", null) }
                        },
                        modifier = Modifier.fillMaxSize(),
                    )
                },
                onFailure = { Text("Couldn't draw memory: ${it.message?.take(120)}") },
            )
        }
    }
}
