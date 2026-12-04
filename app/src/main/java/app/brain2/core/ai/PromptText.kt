package app.brain2.core.ai

/**
 * Fills a prompt template: trims its indentation first, then puts each value in place of its `{{key}}`, as written
 * (safe for values that span several lines).
 *
 * @param template The prompt, with placeholders such as `{{question}}`.
 * @param values Each placeholder's value, e.g. "question" to "When is the dentist?".
 * @return The prompt to send.
 */
fun fillPrompt(template: String, vararg values: Pair<String, String>): String =
    values.fold(template.trimIndent()) { acc, (k, v) -> acc.replace("{{$k}}", v) }
