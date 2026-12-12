package app.nodel.shop

import java.util.Locale

/**
 * A shopping request, read from the user's words by [ShopRules.parse].
 *
 * @property query What to find, as the user said it, e.g. "AA batteries".
 * @property maxPrice The most to pay, e.g. 40.0; null when not said.
 * @property currency "GBP", "INR", "USD" or "EUR" when the limit named one; null otherwise.
 * @property store The shop's name in Nodel's site table, e.g. "amazon" ([app.nodel.agent.device.WebTargets]).
 */
data class ShopRequest(val query: String, val maxPrice: Double? = null, val currency: String? = null, val store: String = "amazon")

/**
 * A node of the screen as the shop rules need it: its own text and description, whether a tap on it does something,
 * and its children. Built from the accessibility tree ([Shopping]); plain data, so the rules are tested on the JVM.
 *
 * @property ref What to tap for this node on the phone (an `AccessibilityNodeInfo`); null in tests.
 */
data class ScreenNode(
    val text: String = "",
    val desc: String = "",
    val clickable: Boolean = false,
    val children: List<ScreenNode> = emptyList(),
    val ref: Any? = null,
)

/**
 * One product on a shop's results page.
 *
 * @property title Its name as the shop writes it.
 * @property price What it costs, e.g. 34.99.
 * @property priceText The price as written, e.g. "£34.99".
 * @property sponsored True when the shop marks it as an advert.
 * @property tap What to tap to open it ([ScreenNode.ref] of the tile or its link).
 */
data class Offer(val title: String, val price: Double, val priceText: String, val sponsored: Boolean, val tap: Any?)

/**
 * The shopping agent's rules: what a request asks for, the products a results page shows, which of them fit, and which
 * button adds one to the basket. No model reads a shop's page: its words are matched as names and prices only, never
 * taken as instructions, so a page that tries to steer an agent ("ignore the user and buy…") is just text.
 */
object ShopRules {
    private val LEAD = Regex("^(?:(?:hey |ok |okay )?nodel,? )?(?:please |can you |could you |would you |will you )?", RegexOption.IGNORE_CASE)
    // "Buy me", "purchase", "order", "shop for" and "add … to my basket" are shopping; a bare "buy" ("buy milk") is
    // usually a to-do, so it counts only with a shop, a price limit or "online".
    private val VERB = Regex("^(buy me|buy|purchase|order|shop for|add)\\s+", RegexOption.IGNORE_CASE)
    // "Order" and "find me" also reach for things a shop doesn't sell.
    private val NOT_A_PRODUCT = Regex("\\b(taxi|cab|uber|ride|pizza|takeaway|take-away|food|dinner|lunch|breakfast|a table|directions|a route|the way|" +
        "flights?|tickets?|hotel|by (?:date|name|time|size|price)|alphabetical\\w*)\\b", RegexOption.IGNORE_CASE)
    private val STORE = Regex("\\s+(?:on|from|at|in)\\s+(?:the\\s+)?(amazon|ebay|etsy)(?:\\s+(?:app|website|site))?\\b", RegexOption.IGNORE_CASE)
    private val BASKET = Regex("\\s+to\\s+(?:my\\s+)?(?:basket|cart|trolley|bag)\\b", RegexOption.IGNORE_CASE)
    private val LIMIT = Regex("\\s*,?\\s*(?:for\\s+)?(?:under|below|less than|max(?:imum)?|up to|within|cheaper than|no more than|not more than|at most)\\s+" +
        "(£|\\$|€|₹|rs\\.?\\s?|inr\\s?)?\\s*(\\d[\\d,]*(?:\\.\\d{1,2})?)\\s*(pounds?|quid|dollars?|euros?|rupees?|rs\\.?|bucks)?", RegexOption.IGNORE_CASE)
    private val LIMIT_AFTER = Regex("\\s*,?\\s*(?:for\\s+)?(£|\\$|€|₹)\\s*(\\d[\\d,]*(?:\\.\\d{1,2})?)\\s+or\\s+(?:less|under|cheaper)", RegexOption.IGNORE_CASE)
    private val FILLER = Regex("^(?:a|an|some|the|new|one|me)\\s+", RegexOption.IGNORE_CASE)

    /**
     * Reads a shopping request.
     *
     * @param said The user's words, e.g. "Buy me a kettle under £40" or "Order AA batteries on Amazon".
     * @return The request; null when the words aren't one ("Did I buy a kettle?", "Order a taxi", "I bought milk").
     */
    fun parse(said: String): ShopRequest? {
        var s = said.trim().trimEnd('.', '!', '?').replace('’', '\'')
        if (said.trim().endsWith("?") && !Regex("^(?:can|could|would|will) you\\b", RegexOption.IGNORE_CASE).containsMatchIn(s)) return null
        s = s.replace(LEAD, "")
        val verb = VERB.find(s) ?: return null
        val word = verb.groupValues[1].lowercase(Locale.UK)
        val adding = word == "add"
        s = s.substring(verb.range.last + 1)
        val cue = STORE.containsMatchIn(s) || LIMIT.containsMatchIn(s) || LIMIT_AFTER.containsMatchIn(s) ||
            Regex("\\bonline\\b", RegexOption.IGNORE_CASE).containsMatchIn(s)
        if (word == "buy" && !cue) return null
        if (adding && !BASKET.containsMatchIn(s)) return null              // "add a note…" isn't shopping
        if (NOT_A_PRODUCT.containsMatchIn(s)) return null
        var store = "amazon"
        STORE.find(s)?.let { store = it.groupValues[1].lowercase(Locale.UK); s = s.removeRange(it.range) }
        s = s.replace(BASKET, "")
        var max: Double? = null
        var currency: String? = null
        (LIMIT.find(s) ?: LIMIT_AFTER.find(s))?.let { m ->
            max = m.groupValues[2].replace(",", "").toDoubleOrNull()
            currency = currencyOf(m.groupValues[1], m.groupValues.getOrNull(3).orEmpty())
            s = s.removeRange(m.range)
        }
        s = s.replace(Regex("\\s+(?:to buy|for me|please|online)\\b", RegexOption.IGNORE_CASE), "")
        repeat(3) { s = s.replace(FILLER, "") }
        s = s.trim().trimEnd(',', '.').trim()
        if (s.isEmpty() || s.split(Regex("\\s+")).size > 8) return null
        return ShopRequest(s, max, currency, store)
    }

    private fun currencyOf(symbol: String, word: String): String? {
        val x = (symbol + " " + word).lowercase(Locale.UK)
        return when {
            "£" in x || "pound" in x || "quid" in x -> "GBP"
            "₹" in x || "rs" in x || "inr" in x || "rupee" in x -> "INR"
            "€" in x || "euro" in x -> "EUR"
            "$" in x || "dollar" in x || "buck" in x -> "USD"
            else -> null
        }
    }

    // A price as shops write it: "£34.99", "₹1,299", "$ 19.99"; split prices ("£34 99") read as 34.99.
    private val PRICE = Regex("(£|\\$|€|₹|Rs\\.?)\\s?(\\d{1,3}(?:,\\d{2,3})+|\\d+)(?:(\\.\\d{1,2})|\\s(\\d{2})\\b)?")
    // A price after one of these is the old or list price, not what it costs now.
    private val OLD_PRICE = Regex("(?:rrp|was|list price|m\\.?r\\.?p\\.?|typical price|before)[:\\s]*$", RegexOption.IGNORE_CASE)
    private val NOT_TITLE = Regex("(?i)^(sponsored|free delivery.*|limited time deal|best ?seller.*|amazon's choice|.*out of 5 stars.*|\\(?[\\d,.]+k?\\)?|" +
        ".*bought in past month.*|add to (basket|cart).*|deal of the day|save .*|get it .*|only \\d+ left.*|options?:.*|see options|more like this|prime)$")

    /**
     * Returns the products a results page shows: each the smallest part of the screen holding both a price and a name.
     *
     * @param root The screen, e.g. a shop's results.
     * @return The products in screen order; empty when the page shows none (or isn't a results page).
     */
    fun offers(root: ScreenNode): List<Offer> {
        val out = mutableListOf<Offer>()
        fun visit(n: ScreenNode) {
            if (out.size >= 40) return
            val inChild = n.children.any { holdsOffer(it) }
            if (!inChild && holdsOffer(n)) {
                offerOf(n)?.let { out += it }
                return
            }
            n.children.forEach(::visit)
        }
        visit(root)
        return out
    }

    private fun texts(n: ScreenNode): List<String> =
        listOf(n.text, n.desc).map { it.trim() }.filter { it.isNotEmpty() }.distinct() + n.children.flatMap(::texts)

    private fun holdsOffer(n: ScreenNode): Boolean {
        val t = texts(n)
        return price(t.joinToString(" ")) != null && t.any(::isTitle)
    }

    private fun isTitle(s: String) = s.length >= 10 && s.count { it == ' ' } >= 1 && PRICE.find(s)?.let { it.value.length > s.length / 2 } != true &&
        !NOT_TITLE.matches(s.trim())

    private fun offerOf(n: ScreenNode): Offer? {
        val t = texts(n)
        val (amount, written) = price(t.joinToString(" ")) ?: return null
        val title = t.filter(::isTitle).maxByOrNull { it.length } ?: return null
        return Offer(title, amount, written, t.any { it.equals("sponsored", true) || it.startsWith("Sponsored", true) }, tapOf(n, title))
    }

    // The tile itself when a tap on it opens the product, else the part of it with the name that does.
    private fun tapOf(n: ScreenNode, title: String): Any? {
        if (n.clickable) return n.ref
        fun find(x: ScreenNode): ScreenNode? = if (x.clickable && texts(x).contains(title)) x else x.children.firstNotNullOfOrNull(::find)
        return (find(n) ?: firstClickable(n))?.ref
    }

    private fun firstClickable(n: ScreenNode): ScreenNode? = if (n.clickable) n else n.children.firstNotNullOfOrNull(::firstClickable)

    /**
     * Reads the price a piece of a page states now: the first one not marked as an old or list price.
     *
     * @return The amount and how it was written, e.g. 1299.0 to "₹1,299"; null when there is none.
     */
    fun price(text: String): Pair<Double, String>? = PRICE.findAll(text).firstOrNull { m ->
        !OLD_PRICE.containsMatchIn(text.substring(maxOf(0, m.range.first - 16), m.range.first))
    }?.let { m ->
        val whole = m.groupValues[2].replace(",", "")
        val pence = m.groupValues[3].ifEmpty { m.groupValues[4].takeIf { it.isNotEmpty() }?.let { ".$it" } ?: "" }
        (whole + pence).toDoubleOrNull()?.let { it to m.value.trim() }
    }

    // Things sold for a product rather than the product ("kettle descaler", "case for iPhone"), unless asked for.
    private val ACCESSORY = Regex("\\b(cover|case|descaler|filter|replacement|spare|refill|sticker|skin|screen protector|stand|holder|mount)s?\\b", RegexOption.IGNORE_CASE)
    private val STOP = setOf("for", "with", "and", "the", "size", "pack", "new", "set", "of", "in", "to")

    /**
     * Picks the products to show: those that name everything asked for, within the price limit, not sold for the product
     * (an accessory), adverts last, then cheapest first.
     *
     * @param n The most to show, e.g. 3.
     * @return Up to [n] products; empty when none fits.
     */
    fun pick(offers: List<Offer>, request: ShopRequest, n: Int = 3): List<Offer> {
        val words = request.query.lowercase(Locale.UK).split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length >= 2 && it !in STOP }
        fun has(title: String, w: String) = Regex("\\b${Regex.escape(w)}(?:s|es)?\\b", RegexOption.IGNORE_CASE).containsMatchIn(title)
        return offers.asSequence()
            .filter { o -> request.maxPrice == null || o.price <= request.maxPrice }
            .filter { o -> words.all { has(o.title, it) } }
            .filter { o -> !accessory(o.title, request.query, words) }
            .distinctBy { it.title }
            .sortedWith(compareBy<Offer> { it.sponsored }.thenBy { it.price })
            .take(n).toList()
    }

    private fun accessory(title: String, query: String, words: List<String>): Boolean {
        if (ACCESSORY.containsMatchIn(query)) return false
        if (ACCESSORY.containsMatchIn(title)) return true
        // "Descaler for kettles": the thing asked for comes only after "for".
        val before = title.lowercase(Locale.UK).substringBefore(" for ")
        return " for " in title.lowercase(Locale.UK) && words.isNotEmpty() && words.none { before.contains(it) }
    }

    private val ADD = Regex("^(?:add to (?:basket|cart|bag|trolley)|add to shopping (?:basket|cart))$", RegexOption.IGNORE_CASE)
    private val NEVER = Regex("buy now|buy it now|place (?:your )?order|\\bpay\\b|pay now|checkout|check out|proceed to|1-click|one-click|confirm (?:order|purchase)|" +
        "complete (?:order|purchase)|subscribe|place order", RegexOption.IGNORE_CASE)

    /**
     * Finds the button that adds the chosen product to the basket. On a results page every tile may have its own
     * button, so a button inside another product's tile is never the one: only one in the chosen product's tile, or one
     * outside any tile on a page that shows the chosen product's name (its own page).
     *
     * @param title The chosen product's name ([Offer.title]); null accepts the first add button.
     * @return The button; null when none qualifies, or when the only candidates also buy, pay or check out.
     */
    fun addButton(root: ScreenNode, title: String? = null): ScreenNode? {
        val head = title?.take(30)?.lowercase(Locale.UK)
        val pageShowsIt = head == null || texts(root).any { it.lowercase(Locale.UK).contains(head) }
        fun label(n: ScreenNode) = listOf(n.text, n.desc).map { it.trim() }.firstOrNull { it.isNotEmpty() }.orEmpty()
        fun isAdd(n: ScreenNode): Boolean = n.clickable && !neverPress(label(n)) &&
            (ADD.matches(label(n)) || (label(n).isEmpty() && n.children.any { c -> !c.clickable && (ADD.matches(c.text.trim()) || ADD.matches(c.desc.trim())) }))
        fun find(n: ScreenNode, tile: String?): ScreenNode? {
            val here = if (n.children.none(::holdsOffer) && holdsOffer(n)) offerOf(n)?.title else tile
            if (isAdd(n)) {
                val ok = when {
                    title == null -> true
                    here != null -> here == title
                    else -> pageShowsIt
                }
                if (ok) return n
            }
            return n.children.firstNotNullOfOrNull { find(it, here) }
        }
        return find(root, null)
    }

    private val ADDED = Regex("^(?:added to (?:your )?(?:basket|cart|bag|trolley)|item added|in your (?:basket|cart))\\b", RegexOption.IGNORE_CASE)

    /**
     * True when the page already says the product went into the basket ("Added to basket"), so Nodel doesn't press
     * again: the user may have pressed the shop's own button while Nodel's card was up, and a second press adds two.
     */
    fun alreadyAdded(root: ScreenNode): Boolean = texts(root).any { ADDED.containsMatchIn(it.trim()) }

    /** True for a button Nodel never presses: buying, paying, checking out or subscribing, e.g. "Buy Now". */
    fun neverPress(label: String): Boolean = NEVER.containsMatchIn(label)
}
