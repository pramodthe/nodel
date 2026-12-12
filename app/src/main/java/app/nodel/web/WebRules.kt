package app.nodel.web

import java.net.URLEncoder
import java.util.Locale

/**
 * The rules of Nodel's web search ([WebSearch]): which messages ask for it in so many words, the search link, the
 * results page's text without the browser's and the search engine's own words, the sites it came from, and whether an
 * answer keeps to what the page says (every number in it is on the page).
 */
object WebRules {
    private val EXPLICIT = listOf(
        Regex("^(?:please |can you |could you )?(?:search|look)(?: on)? (?:the web|the internet|online|google) (?:for |about )?(.+)$", RegexOption.IGNORE_CASE),
        Regex("^(?:please |can you |could you )?(?:search|look up|find|check) (.+?) (?:online|on the web|on the internet|on google)$", RegexOption.IGNORE_CASE),
        Regex("^(?:please |can you |could you )?google (.+)$", RegexOption.IGNORE_CASE),
    )
    // Not a bare "look up …": "Look up Priya's number" is the phone's contact lookup.

    /**
     * The search words of a message that asks for a web search in so many words.
     *
     * @param said E.g. "Search the web for the best budget 3D printer" or "Google Brighton tide times".
     * @return E.g. "the best budget 3D printer"; null when the message doesn't ask for a search that way.
     */
    fun explicit(said: String): String? {
        val s = said.trim().trimEnd('.', '!', '?').replace('’', '\'')
        for (r in EXPLICIT) r.find(s)?.let { return it.groupValues[1].trim().takeIf { q -> q.length >= 2 } }
        return null
    }

    /** The results page for [query], in English, e.g. "https://www.google.com/search?q=…&hl=en". */
    fun searchUrl(query: String): String = "https://www.google.com/search?q=" + URLEncoder.encode(query, "UTF-8") + "&hl=en"

    // The browser's and the search engine's own words, not results.
    private val CHROME = Regex("(?i)^(search google or type url|new tab|tabs?|more options|home|share|bookmark|downloads|reload|" +
        "\\d+ tabs?|switch or close tabs|google apps|google account.*|sign in|settings|privacy|terms|feedback|learn more|help|" +
        "all|images|videos|news|shopping|maps|books|flights|finance|web|forums|short videos|tools|more|filters?( and topics)?|" +
        "search modes|ai mode|send feedback|about this result|share|more results|next|previous|people also ask|people also search for|" +
        "related searches|top stories|things to know|see more|show more|show less|view all|dismiss|results for.*|" +
        "choose what you're giving feedback on|clear|voice search|search by image|google lens|search|go|close)$")

    /**
     * The results page as plain lines: the search engine's and the browser's own words left out, repeats dropped.
     *
     * @param lines The page's texts in screen order, as the screen helper read them.
     * @param query The search words; the line repeating them in the search box is left out.
     * @param max The most characters to keep, e.g. 3500 (LFM3 reads it with the question in 8,192 tokens).
     * @return The lines joined with newlines; empty when the page held no results.
     */
    fun pageText(lines: List<String>, query: String, max: Int = MAX_CHARS): String {
        val seen = HashSet<String>()
        val q = query.trim().lowercase(Locale.UK)
        val out = StringBuilder()
        for (raw in lines) {
            val line = raw.replace(Regex("\\s+"), " ").trim()
            if (line.length < 2 || CHROME.matches(line) || line.lowercase(Locale.UK) == q || line.startsWith("http", true) && line.length > 120) continue
            if (!seen.add(line.lowercase(Locale.UK))) continue
            if (out.length + line.length + 1 > max) break
            out.append(line).append('\n')
        }
        return out.toString().trim()
    }

    // A result's site as the page writes it: "www.bbc.co.uk › weather", "https://www.metoffice.gov.uk".
    private val SITE = Regex("(?i)\\b(?:https?://)?(?:www\\.)?((?:[a-z0-9-]+\\.)+(?:com|org|net|gov|edu|co\\.uk|org\\.uk|gov\\.uk|ac\\.uk|uk|in|co\\.in|io|info|news|tv|de|fr|au|ca|eu))\\b")

    /**
     * The sites the results came from, in the order shown.
     *
     * @return Up to [n] site names, e.g. ["bbc.co.uk", "metoffice.gov.uk"]; empty when none is named.
     */
    fun sites(page: String, n: Int = 3): List<String> =
        SITE.findAll(page).map { it.groupValues[1].lowercase(Locale.UK) }.filterNot { it.endsWith("google.com") || it.startsWith("google.") }.distinct().take(n).toList()

    private val NUMBER = Regex("\\d+(?:[.,:]\\d+)*")

    /**
     * True when [answer] keeps to the page: every number in it (a temperature, a price, a time, a score) is on the page.
     * LFM3 added numbers of its own in answers before; a number written differently ("1,299" or "1299") counts.
     */
    fun keepsToPage(answer: String, page: String): Boolean {
        val have = NUMBER.findAll(page).map { it.value.replace(",", "") }.toSet()
        return NUMBER.findAll(answer).all { it.value.replace(",", "") in have }
    }

    /** The most characters of the results page LFM3 reads. */
    const val MAX_CHARS = 3_500
}
