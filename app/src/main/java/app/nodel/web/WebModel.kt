package app.nodel.web

import app.nodel.core.ai.AiClient

// What web search asks the phone's model: an answer from the results page Nodel read in Chrome.

/** The word LFM3 answers with when the page doesn't answer the question. */
const val WEB_NOT_FOUND = "NOT_FOUND"

/**
 * The prompt for an answer from a results page.
 *
 * @param today E.g. "Saturday 12 December 2026".
 * @param question The user's question, e.g. "Will it rain in Brighton today?".
 * @param page The results page's text ([WebRules.pageText]).
 */
fun webPrompt(today: String, question: String, page: String): String = """
You answer the user's question from the web search results below, read on their phone just now. Today is $today.
Rules:
- Use only what the results say. Never guess or add outside knowledge.
- Answer in 1 to 3 short sentences. Give the number, time, price or name the question asks for, as the results write it.
- Say which site it comes from when the results name one.
- If the results don't answer the question, reply with the single word $WEB_NOT_FOUND and nothing else.

Search results:
$page

Question: $question
""".trimIndent()

/** One answer from a results page, on the phone (LFM3); a short call: the page and the question fit in its context. */
suspend fun AiClient.webAnswer(prompt: String) = onDeviceText(prompt, maxTokens = 220)
