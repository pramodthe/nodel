package app.nodel.agent.tasks

/** Small checks on text a model wrote, before it is shown or stored. */
object TextChecks {
    /** Writing systems of the letters in [s] (Latin, Han, Cyrillic…), ignoring digits and punctuation. */
    fun scripts(s: String): Set<Character.UnicodeScript> =
        s.codePoints().toArray().filter { Character.isLetter(it) }.map { Character.UnicodeScript.of(it) }.toSet() -
            setOf(Character.UnicodeScript.COMMON, Character.UnicodeScript.INHERITED)

    /** True when [text] uses a writing system the user's own words never use, e.g. a model writing "blood测试" for an English request. */
    fun foreignScript(text: String, original: String): Boolean = (scripts(text) - scripts(original)).isNotEmpty()
}
