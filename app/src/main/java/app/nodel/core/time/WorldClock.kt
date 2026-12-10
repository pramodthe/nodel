package app.nodel.core.time

import java.time.Duration
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

/**
 * The time and date, here or anywhere, worked out on the phone from its own clock and time-zone database: no model,
 * nothing sent. "What time is it in San Francisco?", "time in Tokyo", "what's the date?", "what day is it?", and through
 * [DayCount] days to or since a day ("How many days until Christmas?").
 * A place it can't pin to one time zone ("the US") returns null, so the question goes on to the general agent.
 */
object WorldClock {
    data class Answer(val text: String, val place: String?, val zone: ZoneId, val at: ZonedDateTime)

    private const val Q = "(?:hey |ok |okay |hi )?(?:nodel,? )?(?:please )?(?:can you |could you )?(?:tell me )?"
    private val TIME = Regex("^$Q(?:what(?:'s| is)? (?:the )?(?:current |local |exact )?time(?: is it)?|what time is it|the time|time|current time|local time)" +
        "(?: (?:right )?now)?(?: (?:in|at|over in|for) (.+?))?(?: (?:right )?now| at the moment| currently| today)?$")
    private val TIME_IN = Regex("^$Q(?:what(?:'s| is) the time|what time is it) (?:like )?(?:in|at|over in) (.+?)(?: (?:right )?now| at the moment)?$")
    private val DATE = Regex("^$Q(?:what(?:'s| is) (?:the |today's )?date(?: today)?|what day is (?:it|today)(?: today)?|what(?:'s| is) today(?:'s date)?|which day is (?:it|today)|today's date|what(?:'s| is) the day today)$")

    /** Common places, short names and zones by name; anything else is looked up in the phone's time-zone list. */
    private val PLACES: Map<String, Pair<String, String>> = buildMap {
        fun put(zone: String, display: String, vararg names: String) = names.forEach { put(it, display to zone) }
        put("America/Los_Angeles", "San Francisco", "san francisco", "sf", "bay area", "silicon valley", "san jose", "palo alto", "mountain view")
        put("America/Los_Angeles", "Los Angeles", "los angeles", "la", "l.a.", "hollywood")
        put("America/Los_Angeles", "Seattle", "seattle"); put("America/Los_Angeles", "Las Vegas", "las vegas", "vegas")
        put("America/Los_Angeles", "San Diego", "san diego"); put("America/Los_Angeles", "Portland", "portland")
        put("America/Los_Angeles", "California", "california"); put("America/Los_Angeles", "Pacific time", "pacific time", "pst", "pdt", "pt")
        put("America/Vancouver", "Vancouver", "vancouver")
        put("America/Denver", "Denver", "denver"); put("America/Phoenix", "Phoenix", "phoenix", "arizona")
        put("America/Chicago", "Chicago", "chicago"); put("America/Chicago", "Dallas", "dallas"); put("America/Chicago", "Houston", "houston")
        put("America/Chicago", "Austin", "austin"); put("America/Chicago", "Texas", "texas"); put("America/Chicago", "Central time", "central time", "cst", "cdt")
        put("America/New_York", "New York", "new york", "nyc", "new york city", "manhattan", "brooklyn")
        put("America/New_York", "Boston", "boston"); put("America/New_York", "Washington DC", "washington dc", "washington d.c.", "dc")
        put("America/New_York", "Miami", "miami", "florida"); put("America/New_York", "Atlanta", "atlanta"); put("America/New_York", "Philadelphia", "philadelphia")
        put("America/New_York", "Eastern time", "eastern time", "est", "edt", "et")
        put("America/Toronto", "Toronto", "toronto"); put("America/Toronto", "Montreal", "montreal"); put("America/Halifax", "Halifax", "halifax")
        put("America/Anchorage", "Alaska", "alaska", "anchorage"); put("Pacific/Honolulu", "Hawaii", "hawaii", "honolulu")
        put("America/Mexico_City", "Mexico City", "mexico city", "mexico"); put("America/Sao_Paulo", "São Paulo", "sao paulo", "são paulo", "rio", "rio de janeiro")
        put("America/Argentina/Buenos_Aires", "Buenos Aires", "buenos aires", "argentina"); put("America/Bogota", "Bogotá", "bogota", "bogotá", "colombia")
        put("America/Lima", "Lima", "lima", "peru"); put("America/Santiago", "Santiago", "santiago", "chile")
        put("Europe/London", "London", "london", "uk", "the uk", "united kingdom", "britain", "great britain", "england", "brighton", "manchester",
            "birmingham", "liverpool", "leeds", "bristol", "oxford", "cambridge", "edinburgh", "glasgow", "scotland", "wales", "cardiff", "belfast")
        put("Europe/Dublin", "Dublin", "dublin", "ireland")
        put("Europe/Paris", "Paris", "paris", "france"); put("Europe/Berlin", "Berlin", "berlin", "germany", "munich", "frankfurt", "hamburg")
        put("Europe/Madrid", "Madrid", "madrid", "spain", "barcelona"); put("Europe/Rome", "Rome", "rome", "italy", "milan")
        put("Europe/Amsterdam", "Amsterdam", "amsterdam", "netherlands", "holland"); put("Europe/Brussels", "Brussels", "brussels", "belgium")
        put("Europe/Lisbon", "Lisbon", "lisbon", "portugal"); put("Europe/Zurich", "Zurich", "zurich", "switzerland", "geneva")
        put("Europe/Vienna", "Vienna", "vienna", "austria"); put("Europe/Stockholm", "Stockholm", "stockholm", "sweden")
        put("Europe/Oslo", "Oslo", "oslo", "norway"); put("Europe/Copenhagen", "Copenhagen", "copenhagen", "denmark")
        put("Europe/Helsinki", "Helsinki", "helsinki", "finland"); put("Europe/Warsaw", "Warsaw", "warsaw", "poland")
        put("Europe/Prague", "Prague", "prague"); put("Europe/Athens", "Athens", "athens", "greece"); put("Europe/Istanbul", "Istanbul", "istanbul", "turkey")
        put("Europe/Moscow", "Moscow", "moscow"); put("Europe/Kyiv", "Kyiv", "kyiv", "kiev", "ukraine")
        put("Africa/Cairo", "Cairo", "cairo", "egypt"); put("Africa/Lagos", "Lagos", "lagos", "nigeria"); put("Africa/Nairobi", "Nairobi", "nairobi", "kenya")
        put("Africa/Johannesburg", "Johannesburg", "johannesburg", "cape town", "south africa"); put("Africa/Casablanca", "Casablanca", "casablanca", "morocco")
        put("Asia/Dubai", "Dubai", "dubai", "abu dhabi", "uae", "the uae"); put("Asia/Riyadh", "Riyadh", "riyadh", "saudi arabia")
        put("Asia/Qatar", "Doha", "doha", "qatar"); put("Asia/Tehran", "Tehran", "tehran", "iran"); put("Asia/Jerusalem", "Jerusalem", "jerusalem", "tel aviv", "israel")
        put("Asia/Karachi", "Karachi", "karachi", "lahore", "islamabad", "pakistan")
        put("Asia/Kolkata", "India", "india", "delhi", "new delhi", "mumbai", "bombay", "bangalore", "bengaluru", "kolkata", "calcutta", "chennai", "hyderabad", "pune", "ist")
        put("Asia/Kathmandu", "Kathmandu", "kathmandu", "nepal", "pokhara"); put("Asia/Dhaka", "Dhaka", "dhaka", "bangladesh")
        put("Asia/Colombo", "Colombo", "colombo", "sri lanka"); put("Asia/Bangkok", "Bangkok", "bangkok", "thailand")
        put("Asia/Ho_Chi_Minh", "Ho Chi Minh City", "ho chi minh city", "saigon", "hanoi", "vietnam"); put("Asia/Jakarta", "Jakarta", "jakarta", "indonesia")
        put("Asia/Makassar", "Bali", "bali"); put("Asia/Singapore", "Singapore", "singapore"); put("Asia/Kuala_Lumpur", "Kuala Lumpur", "kuala lumpur", "malaysia")
        put("Asia/Hong_Kong", "Hong Kong", "hong kong"); put("Asia/Shanghai", "China", "china", "beijing", "shanghai", "shenzhen", "guangzhou")
        put("Asia/Taipei", "Taipei", "taipei", "taiwan"); put("Asia/Manila", "Manila", "manila", "philippines")
        put("Asia/Seoul", "Seoul", "seoul", "korea", "south korea"); put("Asia/Tokyo", "Tokyo", "tokyo", "osaka", "kyoto", "japan")
        put("Australia/Sydney", "Sydney", "sydney", "canberra", "nsw"); put("Australia/Melbourne", "Melbourne", "melbourne", "victoria")
        put("Australia/Brisbane", "Brisbane", "brisbane", "queensland", "gold coast"); put("Australia/Adelaide", "Adelaide", "adelaide")
        put("Australia/Perth", "Perth", "perth"); put("Australia/Darwin", "Darwin", "darwin"); put("Australia/Hobart", "Hobart", "hobart", "tasmania")
        put("Pacific/Auckland", "Auckland", "auckland", "wellington", "new zealand", "nz")
        put("UTC", "UTC", "utc", "gmt", "zulu")
    }

    private val ZONES_BY_CITY: Map<String, String> by lazy {
        ZoneId.getAvailableZoneIds().filter { '/' in it && !it.startsWith("Etc/") && !it.startsWith("SystemV/") }
            .associateBy { it.substringAfterLast('/').replace('_', ' ').lowercase() }
    }

    /** "San Francisco" → (display name, zone); null when the place isn't a single time zone the phone knows. */
    fun zoneFor(place: String): Pair<String, ZoneId>? {
        val p = place.lowercase().trim().removePrefix("the ").trim().trimEnd('?', '.', '!', ',')
        PLACES[p]?.let { (d, z) -> return d to ZoneId.of(z) }
        ZONES_BY_CITY[p]?.let { z -> return place.trim().split(' ').joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } } to ZoneId.of(z) }
        return null
    }

    private fun clean(text: String) = text.lowercase().replace('’', '\'').trim().trimEnd('?', '.', '!').replace(Regex("\\s+"), " ").trim()

    /** True for questions this clock answers: the router sends them to the general agent, which answers here. */
    fun asks(text: String): Boolean = clean(text).let { TIME.matches(it) || TIME_IN.matches(it) || DATE.matches(it) } || DayCount.asks(text)

    fun answer(text: String, now: ZonedDateTime = ZonedDateTime.now(), h24: Boolean = false): Answer? {
        val t = clean(text)
        val day = DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.UK)
        val clock = DateTimeFormatter.ofPattern(if (h24) "H:mm" else "h:mm a", Locale.UK)
        fun time(z: ZonedDateTime) = z.format(clock).replace("AM", "am").replace("PM", "pm")
        if (DATE.matches(t)) return Answer("Today is ${now.format(DateTimeFormatter.ofPattern("EEEE d MMMM yyyy", Locale.UK))}.", null, now.zone, now)
        // Days to or since a day, and which day a day is ("How many days until Christmas?"): [DayCount].
        if (!TIME.matches(t) && !TIME_IN.matches(t)) return DayCount.answer(text, now.toLocalDate())?.let { Answer(it, null, now.zone, now) }
        val place = (TIME_IN.matchEntire(t) ?: TIME.matchEntire(t))?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }
            ?: return if (TIME.matches(t)) Answer("It's ${time(now)} on ${now.format(day)}.", null, now.zone, now) else null
        val (name, zone) = zoneFor(place) ?: return null
        val there = now.withZoneSameInstant(zone)
        val diff = Duration.ofSeconds((there.offset.totalSeconds - now.offset.totalSeconds).toLong())
        val gap = when {
            diff.isZero -> "the same time as you"
            else -> {
                val h = abs(diff.toHours()); val m = abs(diff.toMinutesPart())
                val amount = listOfNotNull(h.takeIf { it > 0 }?.let { "$it ${if (it == 1L) "hour" else "hours"}" }, m.takeIf { it > 0 }?.let { "$it minutes" }).joinToString(" and ")
                "$amount ${if (diff.isNegative) "behind" else "ahead of"} you"
            }
        }
        val date = if (there.toLocalDate() == now.toLocalDate()) "today, ${there.format(day)}" else there.format(day)
        return Answer("It's ${time(there)} in $name ($date). That's $gap.", name, zone, there)
    }
}
