package app.nodel.agent.general

import app.nodel.core.ai.AiClient
import app.nodel.core.ai.AiException
import app.nodel.core.time.WorldClock
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * The general agent: everyday questions that are not about the user's notes.
 * The time and date here or anywhere come from the phone's clock ([WorldClock], no model); anything else, from the
 * phone's model, which never sees the user's notes. It can't see live data (weather, news, prices).
 */
class GeneralAgent(private val ai: AiClient) {
    sealed interface Reply {
        /**
         * [by]: "clock" (worked out on the phone), "rules" (thanks and greetings, no model), "lfm3" (the phone's model;
         * the name is stored in saved chats).
         */
        data class Text(val text: String, val by: String = "lfm3") : Reply
        data class Failed(val reason: String) : Reply
    }

    private fun now() = ZonedDateTime.now()
    private fun today(n: ZonedDateTime = now()) = n.format(DateTimeFormatter.ofPattern("EEEE d MMMM yyyy", Locale.UK))

    /** Last two exchanges, so "and in French?" or "and tomorrow?" works. */
    private fun history(h: List<Pair<String, String>>) = h.takeLast(2).joinToString("\n") { (q, a) -> "User: $q\nNodel: ${a.take(400)}" }

    /**
     * Answers an everyday question.
     *
     * @param message The user's message, e.g. "What time is it in Tokyo?".
     * @param recent The last exchanges of the chat, oldest first, as (question, answer).
     * @param h24 True to write clock times as 24-hour.
     * @return The clock's or the model's answer; [Reply.Failed] if the model couldn't answer.
     */
    suspend fun answer(message: String, recent: List<Pair<String, String>> = emptyList(), h24: Boolean = false): Reply {
        pleasantry(message)?.let { return Reply.Text(it, by = "rules") }
        WorldClock.answer(message, now(), h24)?.let { return Reply.Text(it.text, by = "clock") }
        return try {
            val live = asksLive(message)
            // The exchange before only for a follow-up, and the date only for a question about time that live data
            // doesn't answer: LFM3 carried both into unrelated answers ("I can tell you that today is Thursday…").
            val prompt = GeneralPrompts.general(message, if (followsOn(message)) history(recent) else "",
                today = today().takeIf { asksTime(message) && !live }, aboutUser = aboutUser(message), live = live,
                health = asksHealth(message))
            val r = ai.onDeviceText(prompt)
            if (r.value.isBlank()) Reply.Failed("The model on this phone didn't answer") else Reply.Text(r.value)
        } catch (e: AiException) { Reply.Failed("The model on this phone is ${e.failure.name.lowercase().replace('_', ' ')} right now") }
    }

    companion object {
        /**
         * The reply to thanks or a bare greeting, without the model: LFM3 answered "Thank you" with an introduction of
         * itself and what it can do, which took half a minute to say in Live.
         *
         * @param message E.g. "Thanks, Nodel!" or "Hello".
         * @return "You're welcome." or "Hi! What can I do for you?"; null for anything more ("Thanks, and what's 2 + 2?").
         */
        fun pleasantry(message: String): String? {
            val m = message.lowercase().replace('’', '\'').trim()
            return when {
                THANKS.matches(m) -> "You're welcome."
                HELLO.matches(m) -> "Hi! What can I do for you?"
                else -> null
            }
        }

        /**
         * Follows on from the exchange before: starts "and", "what about"…, points back ("it", "that", "more"), or is
         * three words or fewer ("And in French?", "What about Chile?", "Make it shorter", "Why?").
         */
        fun followsOn(message: String): Boolean {
            val m = message.lowercase().replace('’', '\'').trim()
            return FOLLOW_START.containsMatchIn(m) || FOLLOW_WORD.containsMatchIn(m) || m.split(Regex("\\s+")).size <= 3
        }

        /** Is about a day, a date or time to or from one ("How many days until Christmas?", "Today is Monday."). */
        fun asksTime(message: String): Boolean = TIME.containsMatchIn(message.lowercase())

        /** Is about the user ("my", "I", "me"): what they do, have or know. */
        fun aboutUser(message: String): Boolean = USER.containsMatchIn(message.lowercase().replace('’', '\''))

        /** Asks for something only live data answers: the weather, a temperature, news, scores, prices, opening hours. */
        fun asksLive(message: String): Boolean =
            app.nodel.agent.RouterRules.webWords(message) || TEMPERATURE.containsMatchIn(message.lowercase())

        /** Is about health, the body or a medicine ("Is it safe to take ibuprofen with paracetamol?", "symptoms of flu"). */
        fun asksHealth(message: String): Boolean = HEALTH.containsMatchIn(message.lowercase().replace('’', '\''))

        private val FOLLOW_START = Regex("^(?:and|but|also|so|then|or|what about|how about|why|same)\\b")
        private val FOLLOW_WORD = Regex("\\b(?:it|its|that|this|these|those|they|them|he|she|him|her|there|more|another|again|" +
            "instead|shorter|longer|simpler|previous|last one)\\b")
        private val TIME = Regex("\\b(?:today|tonight|tomorrow|yesterday|days?|dates?|weeks?|weekend|months?|years?|until|till|ago|since|" +
            "christmas|new year|easter|birthday|monday|tuesday|wednesday|thursday|friday|saturday|sunday|january|february|march|" +
            "april|may|june|july|august|september|october|november|december)\\b")
        private val USER = Regex("\\b(?:i|i'm|i've|i'd|i'll|me|my|mine|myself|we|our|us)\\b")
        private val TEMPERATURE = Regex("\\btemperature (?:of|in|at|outside|today|tomorrow|now)\\b")
        private val HEALTH = Regex("\\b(?:health|healthy|medicines?|medications?|drugs?|tablets?|pills?|doses?|dosage|prescriptions?|" +
            "ibuprofen|paracetamol|acetaminophen|aspirin|antibiotics?|antihistamines?|vitamins?|supplements?|symptoms?|ill|illness|sick|" +
            "flu|colds?|cough|fever|headaches?|migraines?|pain|aches?|sore|rash|allerg(?:y|ies|ic)|infections?|injur(?:y|ies|ed)|" +
            "blood pressure|diabetes|cholesterol|pregnan(?:t|cy)|vaccines?|doctor|gp|pharmacist|hospital|dehydrat\\w*|hydrat\\w*|" +
            "sleep|insomnia|anxiety|depress\\w*|diet|calories|weight)\\b|how much water|drink a day")

        private const val END = "(?:,?\\s*(?:nodel|there|mate))?[\\s.!]*"
        private val THANKS = Regex("(?:thanks|thank you|thank u|cheers|ta|many thanks)(?:\\s+(?:so much|very much|a lot|a million))?$END")
        private val HELLO = Regex("(?:hi|hello|hey|hiya|good (?:morning|afternoon|evening))$END")
    }
}
