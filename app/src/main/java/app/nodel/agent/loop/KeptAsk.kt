package app.nodel.agent.loop

import app.nodel.memory.NodelMemory
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate

/**
 * Ask's step for "Did I keep my promises?" and "Did I send Tom the Leeds deck?": reads Follow-ups' part of the memory
 * graph (the Outcome nodes [OutcomesGraph] keeps) with Cypher, and answers by rule ([KeptRules]) in its own sentences.
 * Answers only questions about an outcome; anything else goes on to the other agents as before.
 */
class KeptAsk(private val memory: NodelMemory, private val graph: OutcomesGraph) {
    /**
     * The answer to [question], or null when it isn't about the user's outcomes.
     *
     * @param money Answer only questions about paying (true; Finance has had its turn) or only the others (false).
     */
    suspend fun answer(question: String, money: Boolean, today: LocalDate = LocalDate.now()): KeptRules.Answer? {
        if (KeptRules.money(question) != money) return null
        val outcomes = graph.lock.withLock {
            memory.use { m ->
                m.client.db.runRaw("""
                    MATCH (o:Outcome)
                    OPTIONAL MATCH (o)-[:CONCERNS]->(e:Entity)
                    RETURN o.task AS task, o.sentence AS sentence, toString(o.written) AS written, toString(o.due) AS due,
                           toString(o.ask_on) AS askOn, o.asks AS asks, o.answer AS answer, toString(o.answered_on) AS answeredOn,
                           o.how AS how, o.evidence AS evidence, coalesce(o.person, e.name, '') AS person
                """.trimIndent(), emptyMap())
            }
        }.mapNotNull { r ->
            fun day(k: String) = (r[k] as? String)?.let { runCatching { LocalDate.parse(it.take(10)) }.getOrNull() }
            KeptRules.Kept(r["task"] as? String ?: return@mapNotNull null, (r["sentence"] as? String).orEmpty(), day("written") ?: return@mapNotNull null,
                day("due"), day("askOn") ?: return@mapNotNull null, (r["asks"] as? Number)?.toInt() ?: 0, r["answer"] as? String, day("answeredOn"),
                r["how"] as? String, r["evidence"] as? String, (r["person"] as? String).orEmpty())
        }
        return KeptRules.answer(question, outcomes, today)
    }
}
