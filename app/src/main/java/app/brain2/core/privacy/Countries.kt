package app.brain2.core.privacy

import java.util.Locale

/**
 * Country names, which Brain2 does not hide from the cloud: a country says little about the user, and hidden as
 * "[PLACE_2]" it can't answer "Which country do I live in?" (the model can't tell a country from a street). People,
 * cities, streets and organisations stay hidden.
 */
object Countries {
    // Everyday and short forms the standard list doesn't have.
    private val OTHER_NAMES = listOf(
        "USA", "US", "U.S.", "U.S.A.", "United States of America", "America", "UK", "U.K.", "Britain", "Great Britain",
        "England", "Scotland", "Wales", "Northern Ireland", "Holland", "Czech Republic", "Korea", "Russia", "Vietnam",
        "Turkey", "Türkiye", "UAE", "Ivory Coast", "Burma", "Swaziland", "East Timor", "Vatican", "Vatican City",
    )

    // Every country's English name from the standard list (ISO 3166), with the forms above, in lower case.
    private val NAMES: Set<String> by lazy {
        (Locale.getISOCountries().map { Locale("", it).getDisplayCountry(Locale.ENGLISH) } + OTHER_NAMES)
            .map { it.lowercase().trim() }.filter { it.isNotEmpty() }.toSet()
    }

    /**
     * Returns true if [name] is a country, e.g. "Japan", "USA", "the United Kingdom".
     *
     * @param name A place's name as memory or the user wrote it.
     * @return True for a country; false for anything else (a city, a street, a person).
     */
    fun isCountry(name: String): Boolean {
        val n = name.trim().lowercase().removePrefix("the ").trim()
        return n in NAMES || n.trimEnd('.') in NAMES
    }
}
