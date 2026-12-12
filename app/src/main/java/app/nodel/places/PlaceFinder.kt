package app.nodel.places

import android.util.Log
import app.nodel.AppGraph
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.Locale

/**
 * Where a place the user names is, from what Nodel already knows, so "Take me to my dentist" opens Maps at the user's
 * dentist and not at whichever dentist is nearest. Rules only, no model.
 *
 * It knows: home and "my new flat" (memory's dated RESIDES_AT facts, then Personal's addresses), someone's home
 * ("Priya's"), work (the user's employer), "my dentist", "my GP" and other kinds of place (by the names memory knows),
 * "my next appointment" (the documents' appointments), and any place or organisation memory knows by name ("Boots").
 * The place is opened at, best first: the spot the user saved with "I'm here" (exact), the places memory's facts put it
 * at ("Boots Pharmacy, North Street, Brighton"), or its name with the user's town. Opening Maps sends that place to Google,
 * as the typed words were sent before.
 *
 * Limits: a phrase that is only part of a name matches it, so "seafront" finds "Seafront Dental Practice" when memory
 * knows no place called the seafront; and memory's facts give streets and towns, rarely a house number.
 */
object PlaceFinderRules {
    /** A place the user saved where they stood (Room's `Place`). */
    data class Saved(val name: String, val lat: Double, val lon: Double)

    /**
     * An organisation or place memory knows.
     *
     * @param at The places its current facts put it at, e.g. ["North Street", "Brighton"].
     */
    data class Known(val name: String, val organisation: Boolean, val aliases: List<String> = emptyList(), val at: List<String> = emptyList())

    /** Someone's home from memory (a RESIDES_AT fact), with its days; "user" is the user. */
    data class Home(val who: String, val place: String, val from: LocalDate?, val until: LocalDate?)

    /** A person memory knows, by every name it has for them. */
    data class Person(val names: List<String>)

    /** An appointment a document gives, e.g. "Appointment card for Maya Hart at SEAFRONT DENTAL PRACTICE". */
    data class Appointment(val title: String, val at: LocalDateTime)

    /**
     * Everything the rules read.
     *
     * @param addresses Personal's addresses as (whose, address); whose is "me" for the user's own.
     * @param employer The organisation the user works for now, if memory knows it.
     */
    data class Facts(
        val saved: List<Saved> = emptyList(),
        val known: List<Known> = emptyList(),
        val homes: List<Home> = emptyList(),
        val people: List<Person> = emptyList(),
        val addresses: List<Pair<String, String>> = emptyList(),
        val appointments: List<Appointment> = emptyList(),
        val employer: String? = null,
    )

    sealed interface Result {
        /**
         * Open Maps at [maps]: "lat,lon" for a saved place, otherwise words.
         *
         * @param label The place's name for the reply, e.g. "Seafront Dental Practice".
         * @param why Where Nodel knew it from, shown with the action, e.g. "where you saved it".
         */
        data class Found(val label: String, val maps: String, val why: String) : Result

        /** Memory should know this place but doesn't, e.g. the home of someone without an address. */
        data class Missing(val why: String) : Result
    }

    /**
     * Returns where [phrase] is, as Nodel knows it.
     *
     * @param phrase What the user asked for, e.g. "my dentist", "Priya's", "home", "Boots".
     * @return [Result.Found] with the place; [Result.Missing] when it's someone's home memory has no address for; null when
     *   the phrase isn't about a place Nodel knows ("the Royal Pavilion") or memory adds nothing to the words, so Maps
     *   gets the words as typed.
     */
    fun find(phrase: String, f: Facts, now: LocalDateTime): Result? {
        val p = phrase.trim().trimEnd('.', '!', '?').replace('’', '\'').replace(Regex("\\s+"), " ")
            .replace(Regex("(?i)\\s+(?:please|now|right now)$"), "").replace(Regex("(?i)^the "), "")
        val l = p.lowercase(Locale.UK)
        val today = now.toLocalDate()
        if (HOME.matches(l)) return home(USER, f, today, upcoming = false)?.let { Result.Found(it, it, "your home, from your notes") }
        if (NEW_HOME.matches(l)) return home(USER, f, today, upcoming = true)?.let { Result.Found(it, it, "your new home, from your notes") }
        if (WORK.matches(l)) return f.employer?.let { locate(it, f, today) }
        APPOINTMENT.matchEntire(l)?.let { m -> return appointment(m.groupValues[1], m.groupValues[2], f, now) }
        ROLE.matchEntire(l)?.let { m -> role(m.groupValues[1], f, now)?.let { return it } }
        POSSESSIVE.matchEntire(p)?.let { m ->
            val who = m.groupValues[1].trim()
            val person = f.people.firstOrNull { pp -> pp.names.any { it.equals(who, true) } } ?: return@let
            val name = person.names.first()
            homeOf(person.names, f, today)?.let { (place, full) ->
                return if (full) Result.Found("$name's home", place, "$name's address, from your notes")
                else Result.Found("$name's home", place, "memory only knows $name lives in $place, not the address")
            }
            return Result.Missing("Memory doesn't know where $name lives, so I didn't open Maps.")
        }
        val names = f.saved.map { it.name } + f.known.flatMap { listOf(it.name) + it.aliases }
        val exact = names.firstOrNull { it.equals(p, true) }
            ?: names.filter { proper(it) && partOf(l, it) }.sortedWith(compareBy({ n -> f.saved.none { it.name == n } }, { -it.length })).firstOrNull()
            ?: return null
        val found = locate(exact, f, today)
        return found.takeUnless { it.maps.equals(p, true) }
    }

    /**
     * A place worth a pin on the user's map: what to look for on it ([query]: coordinates "lat,lon", an address or a name)
     * and why it's there.
     *
     * @param kind "saved", "home", "person" or "organisation".
     */
    data class Wanted(val label: String, val query: String, val kind: String, val why: String)

    /**
     * Returns the places Nodel knows that could go on a map: saved places, the user's home (and next home), people's
     * homes with an address, and the organisations memory knows (with the places its facts give). Whether each is on the
     * map is up to the map.
     */
    fun wanted(f: Facts, now: LocalDateTime): List<Wanted> {
        val today = now.toLocalDate()
        val out = mutableListOf<Wanted>()
        f.saved.forEach { out += Wanted(it.name, "%.6f,%.6f".format(Locale.ROOT, it.lat, it.lon), "saved", "A place you saved with “I'm here”") }
        home(USER, f, today, upcoming = false)?.let { out += Wanted("Home", it, "home", it) }
        home(USER, f, today, upcoming = true)?.let { out += Wanted("Your next home", it, "home", it) }
        f.people.forEach { p -> home(p.names, f, today, upcoming = false)?.let { out += Wanted("${p.names.first()}'s home", it, "person", it) } }
        // A letter to the user prints the user's address, and memory can take it for the sender's ("Harbour Mutual
        // Insurance" at Maya's flat): an organisation at one of the user's own addresses isn't pinned there.
        val mine = (f.homes.filter { it.who == USER }.map { it.place } + f.addresses.filter { it.first.equals("me", true) }.map { it.second })
            .map { it.lowercase(Locale.UK) }.toSet()
        f.known.filter { k -> k.organisation && proper(k.name) && f.saved.none { sameBusiness(it.name, k.name) } &&
            k.at.none { it.lowercase(Locale.UK) in mine } }.forEach { k ->
            val name = shown(k.name)
            out += Wanted(name, (listOf(name) + k.at.filterNot { name.contains(it, true) }).joinToString(", "), "organisation", "From your notes")
        }
        return out.distinctBy { it.label.lowercase(Locale.UK) }
    }

    // ---- What a phrase asks for ----
    private const val USER = "user"
    private val HOME = Regex("^(?:my )?(?:home|house|flat|apartment|place)$")
    private val NEW_HOME = Regex("^my (?:new|next) (?:home|house|flat|apartment|place|address)$")
    private val WORK = Regex("^(?:my )?(?:work|office|workplace)$")
    private val APPOINTMENT = Regex("^(?:my )?(?:next |upcoming )?(?:(\\p{L}+?)(?:'s)? )?appointment(?: (today|tomorrow))?$")
    private val ROLE = Regex("^(?:my |our )?(\\p{L}+?)(?:'s|s)?(?: surgery| practice)?$")
    private val POSSESSIVE = Regex("^(.+?)'s(?: (?:house|home|flat|apartment|place|address))?$", RegexOption.IGNORE_CASE)

    // A kind of place the user may call theirs ("my dentist"), by the words its name has.
    private val ROLES = mapOf(
        "dentist" to "dental|dentist", "dental" to "dental|dentist",
        "gp" to "surgery|medical cent|health cent|\\bgp\\b", "doctor" to "surgery|medical cent|health cent|\\bgp\\b",
        "pharmacy" to "pharmacy|chemist", "chemist" to "pharmacy|chemist", "hospital" to "hospital", "clinic" to "clinic",
        "optician" to "optician|opticians|eye", "vet" to "\\bvets?\\b|veterinary", "gym" to "\\bgym\\b|fitness|leisure",
    )

    private fun role(word: String, f: Facts, now: LocalDateTime): Result? {
        val pattern = Regex(ROLES[word] ?: return null, RegexOption.IGNORE_CASE)
        val named = f.saved.map { it.name } + f.known.filter { it.organisation }.map { it.name }
        val fits = named.filter { pattern.containsMatchIn(it) }.ifEmpty { return null }
        // A saved place first, then the one the next appointment is at.
        val next = f.appointments.filter { it.at.isAfter(now) }.sortedBy { it.at }
        val pick = fits.firstOrNull { n -> f.saved.any { it.name == n } }
            ?: fits.firstOrNull { n -> next.any { PlaceRules.names(n, it.title) } } ?: fits.first()
        return locate(pick, f, now.toLocalDate())
    }

    private fun appointment(kind: String, day: String, f: Facts, now: LocalDateTime): Result? {
        val pattern = ROLES[kind]?.let { Regex(it, RegexOption.IGNORE_CASE) }
        val next = f.appointments.filter { it.at.isAfter(now) }
            .filter { a -> when (day) { "today" -> a.at.toLocalDate() == now.toLocalDate(); "tomorrow" -> a.at.toLocalDate() == now.toLocalDate().plusDays(1); else -> true } }
            .filter { a -> pattern == null || pattern.containsMatchIn(a.title) }
            .minByOrNull { it.at } ?: return null
        val named = f.saved.map { it.name } + f.known.filter { it.organisation }.map { it.name }
        val place = named.filter { PlaceRules.names(it, next.title) }
            .sortedWith(compareBy({ n -> f.saved.none { it.name == n } }, { -it.length })).firstOrNull() ?: return null
        return locate(place, f, now.toLocalDate())
    }

    // ---- Where a named place is ----
    private fun locate(name: String, f: Facts, today: LocalDate): Result.Found {
        val known = f.known.firstOrNull { it.name.equals(name, true) || it.aliases.any { a -> a.equals(name, true) } }
        val saved = f.saved.firstOrNull { it.name.equals(name, true) }
            ?: f.saved.firstOrNull { s -> known?.organisation == true && sameBusiness(s.name, known.name) }
        if (saved != null) return Result.Found(saved.name, "%.6f,%.6f".format(Locale.ROOT, saved.lat, saved.lon), "where you saved it")
        val shown = shown(known?.name ?: name)
        val at = known?.at.orEmpty().filterNot { shown.contains(it, true) }.distinctBy { it.lowercase() }
            .sortedBy { if (it.any(Char::isDigit) || STREET.containsMatchIn(it)) 0 else 1 }.take(2)
        if (at.isNotEmpty()) return Result.Found(shown, (listOf(shown) + at).joinToString(", "), "${at.joinToString(", ")}, from your notes")
        val town = town(f, today)
        return if (known?.organisation == true && town != null && !shown.contains(town, true))
            Result.Found(shown, "$shown, $town", "memory knows its name, not its address")
        else Result.Found(shown, shown, "memory knows its name, not its address")
    }

    // The user's or someone's home: an address with a number, the latest that started (memory can end a home early),
    // or the next one to start; then Personal's addresses; else (place, false) for a town or area alone ("Hove").
    private fun homeOf(names: List<String>, f: Facts, today: LocalDate): Pair<String, Boolean>? {
        home(names, f, today, upcoming = false)?.let { return it to true }
        val theirs = f.homes.filter { h -> names.any { it.equals(h.who, true) } && (h.until == null || h.until.isAfter(today)) }
        return theirs.maxByOrNull { it.from ?: LocalDate.MIN }?.let { it.place to false }
    }

    private fun home(who: String, f: Facts, today: LocalDate, upcoming: Boolean): String? = home(listOf(who), f, today, upcoming)

    private fun home(names: List<String>, f: Facts, today: LocalDate, upcoming: Boolean): String? {
        val theirs = f.homes.filter { h -> names.any { it.equals(h.who, true) } && address(h.place) }
        if (upcoming) return theirs.filter { it.from != null && it.from.isAfter(today) }.minByOrNull { it.from!! }?.place
        theirs.filter { it.from == null || !it.from.isAfter(today) }.maxByOrNull { it.from ?: LocalDate.MIN }?.let { return it.place }
        val whose = if (names.any { it == USER }) listOf("me") else names
        val personal = f.addresses.filter { (w, _) -> whose.any { it.equals(w, true) } }.map { it.second }.distinct()
        return personal.singleOrNull()
    }

    // An address, not a fragment of one: a number and a comma, or a number in three words or more ("Flat 3" isn't one).
    private fun address(place: String) = place.any(Char::isDigit) && (place.contains(',') || place.trim().split(' ').size >= 3)

    /**
     * The user's home now, for a web search that needs their town.
     *
     * @property address Their home address now (memory's dated RESIDES_AT facts, else Personal's one address).
     * @property others Every address Personal holds as theirs, which may carry the postcode memory's address lacks.
     */
    data class YourHome(val address: String, val others: List<String>)

    /** The user's home now ([YourHome]); null when Nodel doesn't know it. */
    fun yourHome(f: Facts, today: LocalDate): YourHome? = home(USER, f, today, upcoming = false)?.let { address ->
        YourHome(address, f.addresses.filter { (w, _) -> w.equals("me", true) }.map { it.second }.distinct())
    }

    private fun town(f: Facts, today: LocalDate): String? = home(USER, f, today, upcoming = false)
        ?.split(',')?.map { it.trim() }?.lastOrNull { it.isNotEmpty() && it.none(Char::isDigit) }

    // ---- Names ----
    private val STREET = Regex("(?i)\\b(?:street|st|road|rd|lane|avenue|terrace|square|place|gardens|rise|way|parade|crescent|hill|row|yard)\\b")
    private val STOP = setOf("the", "and", "of", "&", "ltd", "limited", "plc", "co", "company", "group", "partners")

    private fun words(s: String) = s.lowercase(Locale.UK).split(Regex("[^\\p{L}\\p{N}']+")).filter { it.isNotEmpty() && it !in STOP }

    // The phrase is part of the name, from its first word: "Boots" of "Boots Pharmacy".
    private fun partOf(phrase: String, name: String): Boolean {
        val p = words(phrase); val n = words(name)
        return p.isNotEmpty() && p.first() == n.firstOrNull() && n.containsAll(p)
    }

    // "Waitrose" and "WAITROSE & PARTNERS": one's words are all the other's.
    private fun sameBusiness(a: String, b: String): Boolean {
        val x = words(a).toSet(); val y = words(b).toSet()
        return x.isNotEmpty() && y.isNotEmpty() && (x.containsAll(y) || y.containsAll(x))
    }

    private fun proper(name: String) = name.firstOrNull()?.isUpperCase() == true

    /** "SEAFRONT DENTAL PRACTICE", as a card prints it, shown as "Seafront Dental Practice". */
    internal fun shown(name: String): String = if (name.length > 3 && name == name.uppercase() && name.any(Char::isLetter))
        name.lowercase(Locale.UK).split(' ').joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } } else name
}

/**
 * Reads what [PlaceFinderRules] needs from the phone: saved places, memory's organisations, places, homes and people,
 * Personal's addresses and the documents' appointments. Reads memory and the database each time it's asked.
 */
class PlaceFinder(private val graph: AppGraph) {
    /**
     * Returns where [phrase] is, as Nodel knows it; null when it isn't a place Nodel knows or reading failed.
     *
     * @param phrase What the user asked Maps for, e.g. "my dentist".
     */
    suspend fun find(phrase: String, now: LocalDateTime = LocalDateTime.now()): PlaceFinderRules.Result? =
        runCatching { onMap(PlaceFinderRules.find(phrase, facts(now), now)) }
            .onFailure { Log.w(TAG, "couldn't look up \"$phrase\"", it) }.getOrNull()
            .also { Log.i(TAG, "\"$phrase\" → $it") }

    // An address or a place's name that the user's map has becomes its point, found on the phone.
    private suspend fun onMap(r: PlaceFinderRules.Result?): PlaceFinderRules.Result? {
        val found = r as? PlaceFinderRules.Result.Found ?: return r
        if (COORDS.matches(found.maps)) return r
        val at = runCatching { graph.maps.locate(found.maps) }.getOrNull() ?: return r
        val why = when {
            found.why.startsWith("memory knows its name") -> "found by its name on your map"
            at.how == "the street" -> "${found.why}; your map has the street, not the house number"
            else -> "${found.why}, placed on your map"
        }
        return found.copy(maps = "%.6f,%.6f".format(Locale.ROOT, at.lat, at.lon), why = why)
    }

    /** The user's home now ([PlaceFinderRules.yourHome]); null when Nodel doesn't know it. */
    suspend fun home(now: LocalDateTime = LocalDateTime.now()): PlaceFinderRules.YourHome? =
        runCatching { PlaceFinderRules.yourHome(facts(now), now.toLocalDate()) }.getOrNull()

    /** The places Nodel knows that could go on the map ([PlaceFinderRules.wanted]). */
    suspend fun wanted(now: LocalDateTime = LocalDateTime.now()): List<PlaceFinderRules.Wanted> = PlaceFinderRules.wanted(facts(now), now)

    /** Everything the rules read, gathered now. */
    suspend fun facts(now: LocalDateTime = LocalDateTime.now()): PlaceFinderRules.Facts = withContext(Dispatchers.IO) {
        val saved = graph.db.places().all().map { PlaceFinderRules.Saved(it.name, it.lat, it.lon) }
        val appointments = graph.db.docs().stored().mapNotNull { d ->
            val at = d.appointmentAt?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() } ?: return@mapNotNull null
            if (at.isBefore(now)) null else PlaceFinderRules.Appointment(d.title ?: d.appointmentWhat ?: "", at)
        }
        graph.memory.use { m ->
            val db = m.client.db
            fun rows(q: String) = runCatching { db.runRaw(q) }.onFailure { Log.w(TAG, "query failed", it) }.getOrDefault(emptyList())
            fun list(v: Any?) = (v as? List<*>).orEmpty().mapNotNull { it?.toString() }
            fun day(v: Any?) = v?.toString()?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            val known = rows(KNOWN).map { r ->
                PlaceFinderRules.Known(r["name"].toString(), r["type"] == "ORGANIZATION", list(r["aliases"]), list(r["at"]))
            }
            val homes = rows(HOMES).map { r -> PlaceFinderRules.Home(r["who"].toString(), r["place"].toString(), day(r["from"]), day(r["until"])) }
            val people = rows(PEOPLE).map { r -> PlaceFinderRules.Person(list(r["names"])) }
            val addresses = rows(ADDRESSES).mapNotNull { r -> r["value"]?.toString()?.let { (r["whose"]?.toString() ?: "me") to it } }
            val employer = rows(EMPLOYER).firstOrNull()?.get("name")?.toString()
            PlaceFinderRules.Facts(saved, known, homes, people, addresses, appointments, employer)
        }
    }

    companion object {
        private const val TAG = "NodelPlaces"
        private val COORDS = Regex("^-?\\d+(?:\\.\\d+)?,-?\\d+(?:\\.\\d+)?$")

        // Organisations and places, with the places their current facts put them at.
        private const val KNOWN = """MATCH (e:Entity) WHERE e.type IN ['ORGANIZATION', 'LOCATION'] AND NOT (e)-[:MERGED_INTO]->()
OPTIONAL MATCH (e)-[:SUBJECT_OF]->(f:Fact)-[:OBJECT]->(o:Entity)
  WHERE f.type IN ['HEADQUARTERS_AT', 'LOCATED_AT', 'LOCATED_IN'] AND f.valid_until IS NULL
RETURN e.name AS name, e.type AS type, coalesce(e.aliases, []) AS aliases, collect(o.name) AS at"""

        private const val HOMES = """MATCH (p:Entity)-[:SUBJECT_OF]->(f:Fact {type: 'RESIDES_AT'})-[:OBJECT]->(o:Entity)
WHERE NOT (p)-[:MERGED_INTO]->()
RETURN p.name AS who, o.name AS place, toString(date(f.valid_from)) AS from, toString(date(f.valid_until)) AS until"""

        private const val PEOPLE = """MATCH (e:Entity {type: 'PERSON'}) WHERE NOT (e)-[:MERGED_INTO]->() AND e.name <> 'user'
OPTIONAL MATCH (x:Entity)-[:MERGED_INTO]->(e)
WITH e, collect(x.name) AS merged
RETURN [e.name] + coalesce(e.aliases, []) + merged AS names"""

        private const val ADDRESSES = "MATCH (a:Address) RETURN a.whose AS whose, a.value AS value"

        private const val EMPLOYER = """MATCH (:Entity {name: 'user'})-[:SUBJECT_OF]->(f:Fact {type: 'EMPLOYED_BY'})-[:OBJECT]->(o:Entity)
WHERE f.valid_until IS NULL RETURN o.name AS name LIMIT 1"""
    }
}
