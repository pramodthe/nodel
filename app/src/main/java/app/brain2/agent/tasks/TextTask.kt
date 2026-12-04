package app.brain2.agent.tasks

/**
 * Work on a text itself, not on what Brain2 remembers about it: summarise, rewrite (in a tone, or as an email), translate,
 * proofread. The text is a pinned note or insight, the last thing Brain2 wrote ("make it shorter"), or text written after
 * a colon ("translate into Spanish: see you at six").
 *
 * The memory agent answers questions from facts pulled out of many notes; that is wrong for "summarise it" (it retells
 * facts and mixes notes in) and useless for "translate it". This path sends the exact text with one instruction.
 * Pure, so it is unit-tested; the model calls are in [TextTaskAgent].
 */
object TextTask {
    enum class Kind { SUMMARY, REWRITE, TRANSLATE, PROOFREAD }

    /**
     * One request: what to do and how.
     *
     * [how] is the tone or form for a rewrite ("a polite email to Tom"), the language for a translation ("Spanish"),
     * "detailed" or "short" for a summary. [inline] is text given in the message itself, after a colon.
     */
    data class Request(val kind: Kind, val how: String?, val inline: String? = null) {
        /** What the result is called on its card: "Summary", "Rewritten as a polite email to Tom", "In Spanish". */
        val label: String get() = when (kind) {
            Kind.SUMMARY -> if (how == "detailed") "Detailed summary" else "Summary"
            Kind.REWRITE -> when {
                how == null -> "Rewritten"
                how == "a shorter version" -> "Shortened"
                how.endsWith("tone") || how.endsWith("wording") -> "Rewritten in $how"
                else -> "Rewritten as $how"
            }
            Kind.TRANSLATE -> "In ${how ?: "translation"}"
            Kind.PROOFREAD -> "Corrected"
        }
    }

    private val LANGS = listOf("English", "Spanish", "French", "German", "Italian", "Portuguese", "Dutch", "Polish", "Turkish", "Arabic", "Hindi", "Bengali",
        "Urdu", "Nepali", "Chinese", "Simplified Chinese", "Traditional Chinese", "Mandarin", "Cantonese", "Japanese", "Korean", "Vietnamese", "Thai",
        "Indonesian", "Malay", "Russian", "Ukrainian", "Greek", "Swedish", "Norwegian", "Danish", "Finnish", "Hebrew", "Tamil", "Telugu", "Punjabi", "Swahili", "Tagalog")
    private val LANG = LANGS.sortedByDescending { it.length }.joinToString("|") { Regex.escape(it) }

    private val IT = "(?:it|this|that|the note|this note|the text|the summary|the email|the message)"
    private val TRANSLATE = Regex("(?i)^(?:please )?(?:can you |could you )?(?:translate|say|put|write)\\s+(?:$IT\\s+)?(?:in|into|to)\\s+($LANG)\\b")
    private val TRANSLATE_BARE = Regex("(?i)^(?:please )?(?:can you |could you )?translate\\b(?:\\s+$IT)?\\s*[.?!]?$")
    private val IN_LANG = Regex("(?i)^(?:and |now )?(?:in|into)\\s+($LANG)\\s*[.?!]?$")
    private val SUMMARY = Regex("(?i)^(?:please )?(?:can you |could you )?(?:summari[sz]e|sum\\s+(?:$IT\\s+)?up|tl;?dr|give me (?:a |the )?(?:short |quick |brief |detailed )?summary|what(?:'s| is) the gist)\\b")
    private val SHORTEN = Regex("(?i)^(?:please )?(?:can you |could you )?(?:shorten|make (?:$IT )?(?:shorter|briefer|more concise|concise))\\b")
    private val PROOFREAD = Regex("(?i)^(?:please )?(?:can you |could you )?(?:proofread|fix (?:the )?(?:grammar|spelling|typos)|correct (?:the )?(?:grammar|spelling)|correct $IT)\\b")
    private val TONE = Regex("(?i)^(?:please )?(?:can you |could you )?(?:rewrite|rephrase|reword|polish|redo|make)\\s+(?:$IT\\s+)?(?:sound\\s+)?(?:more\\s+)?(formal|friendly|professional|polite|clear|clearer|casual|warm|warmer|simple|simpler|direct|kind|kinder|confident)\\b")
    private val AS_FORM = Regex("(?i)^(?:please )?(?:can you |could you )?(?:rewrite|rephrase|turn|make|write|draft|reword)\\s+(?:$IT\\s+)?(?:as|into)\\s+(?:an?\\s+)?(.{3,60}?)\\s*[.?!]?$")
    private val REWRITE_BARE = Regex("(?i)^(?:please )?(?:can you |could you )?(?:rewrite|rephrase|reword|polish)\\b(?:\\s+$IT)?\\s*[.?!]?$")

    /** The request in [message], or null when it isn't asking to work on a text. */
    fun parse(message: String): Request? {
        val (head, inline) = message.trim().let { m ->
            val i = m.indexOf(':')
            if (i in 4..80 && m.length - i > 3) m.substring(0, i).trim() to m.substring(i + 1).trim() else m to null
        }
        val h = head.trimEnd('.', '?', '!').trim()
        TRANSLATE.find(h)?.let { return Request(Kind.TRANSLATE, canonicalLang(it.groupValues[1]), inline) }
        IN_LANG.find(h)?.let { return Request(Kind.TRANSLATE, canonicalLang(it.groupValues[1]), inline) }
        if (TRANSLATE_BARE.containsMatchIn(h)) return Request(Kind.TRANSLATE, null, inline)
        if (SUMMARY.containsMatchIn(h)) return Request(Kind.SUMMARY, if (Regex("(?i)\\b(detailed|in detail|longer|full)\\b").containsMatchIn(h)) "detailed" else null, inline)
        if (SHORTEN.containsMatchIn(h)) return Request(Kind.REWRITE, "a shorter version", inline)
        if (PROOFREAD.containsMatchIn(h)) return Request(Kind.PROOFREAD, null, inline)
        TONE.find(h)?.let { return Request(Kind.REWRITE, toneWords(it.groupValues[1]), inline) }
        AS_FORM.find(h)?.let { m ->
            val form = m.groupValues[1].trim()
            // "make it into a reminder" is an action, not a rewrite.
            if (Regex("(?i)^(?:reminder|to-?do|task|calendar|event|note)\\b").containsMatchIn(form)) return null
            return Request(Kind.REWRITE, (if (Regex("(?i)^(?:an?|the) ").containsMatchIn(form)) form else "a $form").replace(Regex("^a ([aeiou])", RegexOption.IGNORE_CASE), "an $1"), inline)
        }
        if (REWRITE_BARE.containsMatchIn(h)) return Request(Kind.REWRITE, "clearer, plainer wording", inline)
        return null
    }

    /**
     * True for an adjustment of what Brain2 just wrote ("more formal", "shorter", "fix the grammar", "now in Spanish");
     * false for a new piece made from the source (a summary, "as an email to Tom").
     */
    fun adjusts(r: Request): Boolean = when (r.kind) {
        Kind.SUMMARY -> false
        Kind.TRANSLATE, Kind.PROOFREAD -> true
        Kind.REWRITE -> r.how == null || r.how == "a shorter version" || r.how.endsWith("tone") || r.how.endsWith("wording")
    }

    private fun canonicalLang(l: String) = LANGS.first { it.equals(l, ignoreCase = true) }.let { if (it == "Chinese" || it == "Mandarin") "Simplified Chinese" else it }

    private fun toneWords(t: String) = when (t.lowercase()) {
        "clear", "clearer" -> "clearer, plainer wording"
        "simple", "simpler" -> "simpler wording"
        "warm", "warmer" -> "a warmer tone"
        "kind", "kinder" -> "a kinder tone"
        else -> "a more ${t.lowercase()} tone"
    }

    /**
     * The instruction for the model, with the text between markers. It keeps who did what as written and adds nothing:
     * a rewrite of "Tom pulled me into a meeting" must not become "I pulled Tom in", and an email must not invent a promise.
     */
    fun prompt(r: Request, text: String): String = buildString {
        when (r.kind) {
            Kind.SUMMARY -> {
                append(if (r.how == "detailed") "Summarise the text below as 3 to 5 short bullet points, each starting with \"- \"."
                    else "Summarise the text below in one to three short sentences.")
                // Brain2 talks to the writer about their own note: "you", never "the speaker" or "the writer".
                append(" The text is the reader's own note: where it says \"I\" or \"me\", write \"you\".")
            }
            Kind.REWRITE -> append("Rewrite the text below ${if (r.how?.let { it.endsWith("tone") || it.endsWith("wording") } == true) "in" else "as"} ${r.how ?: "clearer, plainer wording"}. Write it from the writer's point of view (\"I\").")
            Kind.TRANSLATE -> append("Translate the text below into ${r.how ?: "English"}. Keep names as they are.")
            Kind.PROOFREAD -> append("Correct the spelling, grammar and punctuation of the text below. Change nothing else.")
        }
        append(" Keep who did what exactly as the text says. Do not add facts, events, promises, dates or names that are not in the text.")
        append(" Reply with only the result: no introduction, no notes, no quotation marks, no placeholders in square brackets.\n\nTEXT:\n<<<\n")
        append(text.trim())
        append("\n>>>")
    }

    /** What models sometimes put around the result anyway: "Here's the summary:", quotes, the markers. */
    fun clean(out: String): String = out.trim()
        .replace(Regex("^(?i)(?:sure[,!.]?\\s*)?(?:here(?:'s| is) (?:the |a |your )?[^:\\n]{0,40}:\\s*)"), "")
        .removePrefix("<<<").removeSuffix(">>>").trim()
        .let { if (it.length > 2 && it.first() == '"' && it.last() == '"') it.substring(1, it.length - 1).trim() else it }
        // A line that is only a placeholder ("[Your Name]") is dropped, and a sign-off left hanging keeps its comma.
        .lines().filterNot { Regex("^\\s*\\[[^\\]]{2,30}]\\s*$").matches(it) }.joinToString("\n").trim()

    /** Longer than Qwen handles well in one go: offer the cloud instead. */
    const val NANO_MAX_CHARS = 4_000
}
