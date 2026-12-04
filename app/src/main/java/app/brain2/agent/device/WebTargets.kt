package app.brain2.agent.device

import java.net.URLEncoder
import java.util.Locale

/**
 * Where "go to YouTube" and "find a kettle on Amazon" lead: a small table of well-known sites and their search
 * links. Brain2 only opens the page or the results; the user does the rest (it never signs in, buys or posts).
 */
object WebTargets {
    data class Target(val label: String, val url: String, val alt: String? = null, val shopping: Boolean = false)

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
    private fun key(s: String) = s.lowercase().replace(Regex("^(?:the |my )"), "").replace(Regex("(?: app| application| website| site| web ?page| page| homepage|\\.com|\\.co\\.uk)$"), "")
        .replace(Regex("[^a-z0-9 ]"), "").trim()

    private fun amazon(country: String) = "https://www.amazon." + when (country.uppercase()) {
        "GB" -> "co.uk"; "AU" -> "com.au"; "IN" -> "in"; "DE" -> "de"; "FR" -> "fr"; "CA" -> "ca"; "JP" -> "co.jp"; "ES" -> "es"; "IT" -> "it"; else -> "com"
    }
    private fun ebay(country: String) = "https://www.ebay." + when (country.uppercase()) { "GB" -> "co.uk"; "AU" -> "com.au"; "DE" -> "de"; else -> "com" }

    private class Site(val label: String, val home: (String) -> String, val search: ((String, String) -> Pair<String, String?>)? = null, val shopping: Boolean = false)

    private val SITES: Map<String, Site> = buildMap {
        fun add(names: String, site: Site) = names.split('|').forEach { put(it, site) }
        add("youtube|you tube", Site("YouTube", { "https://www.youtube.com" }, { q, _ -> "https://www.youtube.com/results?search_query=${enc(q)}" to null }))
        add("youtube music|yt music", Site("YouTube Music", { "https://music.youtube.com" }, { q, _ -> "https://music.youtube.com/search?q=${enc(q)}" to null }))
        add("spotify", Site("Spotify", { "https://open.spotify.com" }, { q, _ -> "spotify:search:${enc(q).replace("+", "%20")}" to "https://open.spotify.com/search/${enc(q).replace("+", "%20")}" }))
        add("google", Site("Google", { "https://www.google.com" }, { q, _ -> "https://www.google.com/search?q=${enc(q)}" to null }))
        add("amazon", Site("Amazon", { amazon(it) }, { q, c -> "${amazon(c)}/s?k=${enc(q)}" to null }, shopping = true))
        add("ebay", Site("eBay", { ebay(it) }, { q, c -> "${ebay(c)}/sch/i.html?_nkw=${enc(q)}" to null }, shopping = true))
        add("etsy", Site("Etsy", { "https://www.etsy.com" }, { q, _ -> "https://www.etsy.com/search?q=${enc(q)}" to null }, shopping = true))
        add("play store|google play|app store", Site("Play Store", { "https://play.google.com/store" }, { q, _ -> "market://search?q=${enc(q)}" to "https://play.google.com/store/search?q=${enc(q)}" }))
        add("wikipedia", Site("Wikipedia", { "https://en.wikipedia.org" }, { q, _ -> "https://en.wikipedia.org/wiki/Special:Search?search=${enc(q)}" to null }))
        add("reddit", Site("Reddit", { "https://www.reddit.com" }, { q, _ -> "https://www.reddit.com/search/?q=${enc(q)}" to null }))
        add("github", Site("GitHub", { "https://github.com" }, { q, _ -> "https://github.com/search?q=${enc(q)}" to null }))
        add("netflix", Site("Netflix", { "https://www.netflix.com" }, { q, _ -> "https://www.netflix.com/search?q=${enc(q)}" to null }))
        add("x|twitter", Site("X", { "https://x.com" }, { q, _ -> "https://x.com/search?q=${enc(q)}" to null }))
        add("imdb", Site("IMDb", { "https://www.imdb.com" }, { q, _ -> "https://www.imdb.com/find/?q=${enc(q)}" to null }))
        add("pinterest", Site("Pinterest", { "https://www.pinterest.com" }, { q, _ -> "https://www.pinterest.com/search/pins/?q=${enc(q)}" to null }))
        add("bing", Site("Bing", { "https://www.bing.com" }, { q, _ -> "https://www.bing.com/search?q=${enc(q)}" to null }))
        add("duckduckgo|duck duck go", Site("DuckDuckGo", { "https://duckduckgo.com" }, { q, _ -> "https://duckduckgo.com/?q=${enc(q)}" to null }))
        add("gmail", Site("Gmail", { "https://mail.google.com" }))
        add("google maps", Site("Google Maps", { "https://www.google.com/maps" }))
        add("facebook", Site("Facebook", { "https://www.facebook.com" }))
        add("instagram", Site("Instagram", { "https://www.instagram.com" }))
        add("linkedin", Site("LinkedIn", { "https://www.linkedin.com" }))
        add("bbc|bbc news", Site("BBC", { "https://www.bbc.co.uk" }))
        add("hacker news", Site("Hacker News", { "https://news.ycombinator.com" }))
        add("stack overflow", Site("Stack Overflow", { "https://stackoverflow.com" }))
    }

    /** "Search the web / online / in Chrome for…" all mean a web search. */
    private val WEB_WORDS = setOf("web", "internet", "online", "browser", "chrome", "google chrome")
    private fun searchSite(name: String): Site? = key(name).let { k -> SITES[k]?.takeIf { it.search != null } ?: SITES["google"].takeIf { k in WEB_WORDS } }

    /** Names the rules accept after "on / in" ("find a kettle on amazon"), longest first so "youtube music" wins over "youtube". */
    val SEARCHABLE: String = (SITES.filterValues { it.search != null }.keys + WEB_WORDS).sortedByDescending { it.length }.joinToString("|") { Regex.escape(it) }
    val KNOWN: String = SITES.keys.sortedByDescending { it.length }.joinToString("|") { Regex.escape(it) }

    private val DOMAIN = Regex("^(?:https?://)?(?:[a-z0-9-]+\\.)+[a-z]{2,}(?:[/?#]\\S*)?$", RegexOption.IGNORE_CASE)

    fun looksLikeAddress(s: String) = DOMAIN.matches(s.trim())
    fun isKnownSite(s: String) = key(s) in SITES

    /** A web address ("bbc.co.uk/news") or a well-known site's name ("YouTube") → where to go; null if neither. */
    fun site(name: String, country: String = Locale.getDefault().country): Target? {
        val s = name.trim().trimEnd('.', ',')
        if (DOMAIN.matches(s)) {
            val url = if (s.startsWith("http", true)) s else "https://$s"
            return Target(s.removePrefix("https://").removePrefix("http://").removePrefix("www.").trimEnd('/'), url)
        }
        val site = SITES[key(s)] ?: return null
        return Target(site.label, site.home(country))
    }

    /** "lo-fi music" on "YouTube" → the results page. An app Brain2 doesn't know becomes a web search for both. */
    fun search(app: String?, query: String, country: String = Locale.getDefault().country): Target {
        val site = app?.let { searchSite(it) }
        if (site == null) {
            // An app or site Brain2 has no search link for: search the web for both ("lo-fi SoundCloud").
            val q = listOfNotNull(query, app?.takeIf { it.isNotBlank() }).joinToString(" ")
            return Target("Google", "https://www.google.com/search?q=${enc(q)}")
        }
        val (url, alt) = site.search!!(query, country)
        return Target(site.label, url, alt, site.shopping)
    }

    private val BROWSERS = mapOf("chrome" to "com.android.chrome", "google chrome" to "com.android.chrome", "firefox" to "org.mozilla.firefox",
        "edge" to "com.microsoft.emmx", "microsoft edge" to "com.microsoft.emmx", "brave" to "com.brave.browser",
        "samsung internet" to "com.sec.android.app.sbrowser", "opera" to "com.opera.browser", "duckduckgo" to "com.duckduckgo.mobile.android")
    const val BROWSER_WORDS = "google chrome|chrome|firefox|microsoft edge|edge|brave|samsung internet|opera|(?:the |my |a )?(?:web )?browser"

    /** The Android package for a named browser, or null for "the browser" (the user's default). */
    fun browserPackage(name: String?): String? = name?.let { BROWSERS[key(it)] }
    fun isBrowser(name: String) = key(name).let { it in BROWSERS || it == "browser" || it == "web browser" }
}
