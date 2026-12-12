package app.nodel.web

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import app.nodel.AppGraph
import app.nodel.MainActivity
import app.nodel.core.data.LedgerItem
import app.nodel.form.FormService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Nodel's web search, on the phone and with no account: the search opens in Chrome as the user would open it, Nodel's
 * screen helper ([FormService]) reads the results page as text (direct answers such as the weather or a price included),
 * Nodel comes back to the front, and LFM3 writes the answer on the phone from that page, with the site it came from.
 *
 * Only the search words leave the phone (to Google, through Chrome), and each search is written word for word to What
 * left this phone. Off until the user turns it on (You → Search the web). An answer with a number the page doesn't show
 * is not given ([WebRules.keepsToPage]): LFM3 added numbers of its own before. Limits: it needs the screen helper and the
 * phone unlocked, Chrome is on the screen for a few seconds, only the first screen of results is read, and a page asking
 * to accept cookies or prove the user is human stops it (Nodel doesn't answer those).
 */
object WebSearch {
    const val TAG = "NodelWeb"
    private const val CHROME = "com.android.chrome"

    private fun prefs(c: Context) = c.getSharedPreferences("web_search", Context.MODE_PRIVATE)

    /** True when the user turned web search on. */
    fun enabled(c: Context): Boolean = prefs(c).getBoolean("on", false)

    /** Turns web search on or off. */
    fun setEnabled(c: Context, on: Boolean) = prefs(c).edit().putBoolean("on", on).apply()

    /**
     * One answer.
     *
     * @property text What Nodel says, e.g. "It's 12°C with light rain in Brighton, says BBC Weather."
     * @property sites The sites the results named, e.g. ["bbc.co.uk"].
     * @property found False when the page didn't answer (or couldn't be read).
     */
    data class Answer(val text: String, val sites: List<String> = emptyList(), val found: Boolean = false)

    /**
     * Searches the web for [query] and answers [question] from the results.
     *
     * @param question The user's words, e.g. "Will it rain in Brighton today?".
     * @param query The search words; the question itself unless the user named them ("search the web for …").
     * @return The answer; never throws (a failure is said in [Answer.text]).
     */
    suspend fun answer(graph: AppGraph, question: String, query: String = question): Answer {
        val context = graph.context
        val helper = FormService.instance
            ?: return Answer("To search the web, Nodel reads the results in Chrome with its screen helper: turn it on in the phone's Settings, Accessibility, Nodel screen helper.")
        val t0 = System.currentTimeMillis()
        // A local question searches for the user's town, from Nodel's own idea of home (memory, then Personal), and its
        // country from a UK postcode or else from Nodel's offline map: "Will it rain tomorrow Brighton" got Brighton-Le-Sands.
        val home = if (WebRules.local(query)) graph.placeFinder.home()?.let { WebRules.home(it.address, it.others) }
            ?.let { (town, country) -> town to (country ?: graph.maps.country()) } else null
        val searched = home?.let { (town, country) -> WebRules.localise(query, town, country) } ?: query
        val url = WebRules.searchUrl(searched)
        if (app.nodel.BuildConfig.DEBUG) Log.i(TAG, "searching: $searched")   // debug builds only, for measuring
        withContext(Dispatchers.IO) {
            graph.db.ledger().insert(LedgerItem(at = System.currentTimeMillis(), feature = "Web search", consentLevel = "you turned on web search",
                model = "Google, opened in Chrome", payloadText = "Search: $searched", payloadBytes = searched.length, responseBytes = 0,
                assertionReportJson = "{}", status = "sent"))
        }
        val opened = withContext(Dispatchers.Main) {
            runCatching {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).setPackage(CHROME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }.isSuccess
        }
        if (!opened) return Answer("Nodel couldn't open Chrome to search.")
        val lines = withContext(Dispatchers.Main) { read(helper, searched) }
        // Back to Nodel before the model runs: the phone starts a model only while Nodel is on the screen.
        withContext(Dispatchers.Main) {
            runCatching {
                context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
            }
        }
        val page = WebRules.pageText(lines, searched)
        Log.i(TAG, "read ${lines.size} lines, ${page.length} characters in ${System.currentTimeMillis() - t0} ms")
        if (page.length < 40) return Answer("Nodel couldn't read the search results. They're open in Chrome.")
        if (Regex("(?i)before you continue|unusual traffic|not a robot|accept all").containsMatchIn(page))
            return Answer("Google is asking something first (cookies or a check that you're a person). Answer it in Chrome, then ask again.")
        delay(600)                                           // let Nodel come to the front before the engine starts
        val today = LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE d MMMM yyyy", Locale.ENGLISH))
        // Its first paragraph: on the phone LFM3 went on to list the results after its answer.
        val reply = runCatching { graph.ai.webAnswer(webPrompt(today, question, page)).value.trim().split(Regex("\n\\s*\n")).first().trim() }.getOrElse {
            Log.w(TAG, "model failed", it)
            return Answer("Nodel read the results but couldn't write an answer just now. They're open in Chrome.")
        }
        val sites = WebRules.sites(page)
        Log.i(TAG, "answered in ${System.currentTimeMillis() - t0} ms; sites ${sites.size}")
        if (app.nodel.BuildConfig.DEBUG) Log.i(TAG, "answer: ${reply.take(240)}")   // debug builds only, for measuring
        return when {
            reply.isBlank() || reply.trimEnd('.').equals(WEB_NOT_FOUND, ignoreCase = true) ->
                Answer("The search results didn't answer that. They're open in Chrome.", sites)
            !WebRules.keepsToPage(reply, page) -> {
                Log.i(TAG, "answer had a number not on the page")
                Answer("I couldn't give a sure answer from the results. They're open in Chrome.", sites)
            }
            else -> Answer(reply, sites, found = true)
        }
    }

    // Reads Chrome's page as lines of text, once the results are there and stop changing (about 1 to 6 s).
    private suspend fun read(helper: FormService, query: String): List<String> {
        val words = query.lowercase(Locale.UK).split(Regex("\\W+")).filter { it.length >= 3 }
        var last = emptyList<String>()
        val end = System.currentTimeMillis() + 12_000
        delay(1_500)
        while (System.currentTimeMillis() < end) {
            val root = helper.screen()?.takeIf { it.packageName == CHROME }
            if (root != null) {
                val lines = texts(root)
                // Results, not just the page's top: Google's own search box repeats the words at once, so the words
                // alone don't show the results are in (a half-loaded page read 18 lines). Enough text beyond the box.
                val results = lines.filterNot { l -> words.isNotEmpty() && words.all { l.lowercase(Locale.UK).contains(it) } }
                val ready = results.sumOf { it.length } >= 700 && lines.size >= 30
                if (ready && lines.size == last.size) return lines   // the same twice: the page has settled
                last = lines
            }
            delay(900)
        }
        return last
    }

    private fun texts(root: AccessibilityNodeInfo): List<String> {
        val out = mutableListOf<String>()
        fun walk(n: AccessibilityNodeInfo?, depth: Int) {
            if (n == null || depth > 60 || out.size > 1_500) return
            if (n.viewIdResourceName?.endsWith("url_bar") == true) return      // the address bar isn't a result
            listOfNotNull(n.text?.toString(), n.contentDescription?.toString()).map { it.trim() }.filter { it.isNotEmpty() }.distinct().forEach { out += it }
            for (i in 0 until n.childCount) walk(n.getChild(i), depth + 1)
        }
        walk(root, 0)
        return out
    }
}
