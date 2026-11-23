package app.brain2.privacy

import app.brain2.ai.AiClient
import app.brain2.ai.AiException
import app.brain2.ai.Prompts
import app.brain2.data.FactSource
import app.brain2.data.Brain2Database
import app.brain2.data.LedgerItem
import java.time.LocalDate
import java.time.temporal.IsoFields

/** What the user sees before anything leaves the phone (R8.3, R17.2). */
data class ConsentPreview(
    val outcome: CloudPayload.Outcome,
    val summary: String,
    val factIds: Map<String, Long> = emptyMap(),   // "f12" → fact id (Reflect)
) {
    val payloadText get() = when (outcome) { is CloudPayload.Outcome.Sealed -> outcome.payload.text; is CloudPayload.Outcome.Blocked -> outcome.redactedPreview }
    val blocked get() = outcome is CloudPayload.Outcome.Blocked
}

data class ReflectClaim(val text: String, val facts: List<FactSource>)

sealed interface CloudResult {
    data class Reflection(val claims: List<ReflectClaim>) : CloudResult
    data class Text(val text: String) : CloudResult
    data class Failed(val reason: String, val offline: Boolean) : CloudResult
}

/**
 * Reflect (R8) and Deep look (R17): the only features that deliberately use the cloud. Both build a
 * redacted payload, show it for consent, write the ledger *before* sending, and restore names on-device.
 */
class CloudFeatures(private val db: Brain2Database, private val ai: AiClient) {

    enum class Category { HEALTH, MONEY }

    // ------------------------------------------------------------------ Reflect

    /** 16.1: accepted facts in the window, grouped by ISO week — summaries and types only, never quotes or note text. */
    suspend fun prepareReflect(question: String, start: LocalDate, end: LocalDate, exclude: Set<Category>): ConsentPreview {
        val facts = db.retrieval().factsInRange(start.toString(), end.toString())
        val ents = db.retrieval().entitiesForFacts(facts.map { it.id }).groupBy { it.factId }
        val retained = facts.filter { f ->
            val types = ents[f.id].orEmpty().map { it.type }
            !(Category.HEALTH in exclude && ("health" in types || HEALTH_WORDS.containsMatchIn(f.summary.lowercase()))) &&
                !(Category.MONEY in exclude && (f.type == "Purchase" || f.summary.contains('£')))
        }
        val refs = LinkedHashMap<String, Long>()
        val outline = retained.groupBy { isoWeek(f = it) }.toSortedMap().entries.joinToString("\n") { (week, fs) ->
            "Week $week\n" + fs.joinToString("\n") { f ->
                val ref = "f${f.id}"; refs[ref] = f.id
                "- $ref ${f.type}: ${safeSummary(f, ents[f.id].orEmpty().map { it.name })}"
            }
        }
        val window = "${start} to ${end}"
        val prompt = Prompts.reflect(question, window, outline.ifBlank { "(no facts in this window)" })
        val scope = Redactor.scopeFrom(db.retrieval().aliases())
        val quotes = facts.map { it.quote }
        val outcome = CloudPayload.seal(prompt, scope, ConsentLevel.STRUCTURE, quotes)
        val weeks = retained.map { isoWeek(it) }.distinct().size
        val people = retained.flatMap { ents[it.id].orEmpty() }.filter { it.type == "person" }.map { it.entityId }.distinct().size
        val summary = "${retained.size} memories across $weeks weeks · $people people shown only as tokens · no quotes or note text" +
            (if (exclude.isNotEmpty()) " · excluded: ${exclude.joinToString { it.name.lowercase() }}" else "")
        return ConsentPreview(outcome, summary, refs)
    }

    suspend fun sendReflect(preview: ConsentPreview): CloudResult {
        val payload = (preview.outcome as? CloudPayload.Outcome.Sealed)?.payload ?: return blocked(preview, "reflect")
        val ledgerId = ledgerPending("reflect", "structure", payload)
        return try {
            val r = ai.reflect(payload)
            db.ledger().finalize(ledgerId, "sent", payload.text, r.value.claims.sumOf { it.text.length }, ai.lastCloudModel)
            val claims = r.value.claims.map { c ->
                val ids = c.factRefs.mapNotNull { preview.factIds[it.trim()] }
                ReflectClaim(Rehydrator.apply(c.text, payload.map), db.retrieval().facts(ids))
            }
            CloudResult.Reflection(claims)
        } catch (e: AiException) {
            db.ledger().finalize(ledgerId, "failed", "", 0, ai.cloudModel)
            CloudResult.Failed(e.failure.name.lowercase().replace('_', ' '), offline = e.failure == app.brain2.ai.AiFailure.CLOUD_UNAVAILABLE)
        }
    }

    // ------------------------------------------------------------------ Deep look

    /** 17.1: one note, redacted; [extraRedactions] are words the user tapped as "possible name". */
    suspend fun prepareDeepLook(noteText: String, question: String, extraRedactions: Set<String>): ConsentPreview {
        val scope = Redactor.scopeFrom(db.retrieval().aliases()) +
            extraRedactions.mapIndexed { i, w -> ScopeEntity(-1L - i, "thing", w, listOf(w)) }
        val prompt = Prompts.deepLook(question, noteText)
        val outcome = CloudPayload.seal(prompt, scope, ConsentLevel.ONE_ITEM)
        val tokens = Regex("\\[(PERSON|PLACE|ORG|PROJECT|HEALTH|THING)_\\d+]").findAll(outcome.let {
            if (it is CloudPayload.Outcome.Sealed) it.payload.text else (it as CloudPayload.Outcome.Blocked).redactedPreview
        }).map { it.value }.distinct().count()
        return ConsentPreview(outcome, "This one item, with $tokens names/places replaced by tokens and contact details removed")
    }

    suspend fun sendDeepLook(preview: ConsentPreview): CloudResult {
        val payload = (preview.outcome as? CloudPayload.Outcome.Sealed)?.payload ?: return blocked(preview, "deep_look")
        val ledgerId = ledgerPending("deep_look", "one_item", payload)
        return try {
            val r = ai.deepLook(payload)
            db.ledger().finalize(ledgerId, "sent", payload.text, r.value.length, ai.lastCloudModel)
            CloudResult.Text(Rehydrator.apply(r.value, payload.map))
        } catch (e: AiException) {
            db.ledger().finalize(ledgerId, "failed", "", 0, ai.cloudModel)
            CloudResult.Failed(e.failure.name.lowercase().replace('_', ' '), offline = e.failure == app.brain2.ai.AiFailure.CLOUD_UNAVAILABLE)
        }
    }

    /** Capitalised words that are not known entities and not sentence starts — shown as "possible name — tap to redact". */
    suspend fun possibleNames(text: String): List<String> {
        val known = db.retrieval().aliases().map { it.alias.lowercase() }.toSet()
        return Regex("(?<![.!?]\\s)(?<!^)\\b[A-Z][a-z]{2,}\\b").findAll(text).map { it.value }
            .filter { it.lowercase() !in known && it.lowercase() !in COMMON }.distinct().toList()
    }

    // ------------------------------------------------------------------ helpers

    private suspend fun ledgerPending(feature: String, consent: String, p: CloudPayload) = db.ledger().insert(
        LedgerItem(at = System.currentTimeMillis(), feature = feature, consentLevel = consent, model = ai.cloudModel,
            payloadText = p.text, payloadBytes = p.text.length, responseBytes = 0, assertionReportJson = p.report.toJson(), status = "pending"))

    private suspend fun blocked(preview: ConsentPreview, feature: String): CloudResult {
        val b = preview.outcome as CloudPayload.Outcome.Blocked
        db.ledger().insert(LedgerItem(at = System.currentTimeMillis(), feature = feature, consentLevel = "-", model = ai.cloudModel,
            payloadText = "", payloadBytes = b.redactedPreview.length, responseBytes = 0, assertionReportJson = b.report.toJson(), status = "blocked"))
        return CloudResult.Failed("blocked: ${b.report.failures.joinToString()}", offline = false)
    }

    /**
     * Reflect sends structure, not words (R8, assertion A2): a summary that repeats 8+ consecutive words of the
     * note is replaced by a structure-only line. Found on-device when A2 blocked a real Reflect payload (Day 6).
     */
    internal fun safeSummary(f: FactSource, entityNames: List<String>): String {
        fun words(s: String) = s.lowercase().replace(Regex("[^\\p{L}\\p{N} ]"), " ").split(Regex("\\s+")).filter { it.isNotEmpty() }
        val q = words(f.quote)
        val grams = if (q.size >= 8) (0..q.size - 8).map { q.subList(it, it + 8).joinToString(" ") }.toSet() else emptySet()
        val sw = words(f.summary)
        val overlaps = sw.size >= 8 && (0..sw.size - 8).any { sw.subList(it, it + 8).joinToString(" ") in grams }
        return if (!overlaps) f.summary
        else "details withheld" + (entityNames.takeIf { it.isNotEmpty() }?.joinToString(", ", " (involves ", ")") ?: "")
    }

    private fun isoWeek(f: FactSource): String {
        val d = runCatching { LocalDate.parse((f.factDate ?: f.noteDate).take(10)) }.getOrElse { LocalDate.parse(f.noteDate) }
        return "%d-W%02d".format(d.get(IsoFields.WEEK_BASED_YEAR), d.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR))
    }

    companion object {
        private val HEALTH_WORDS = Regex("\\b(seizure|medication|dose|doctor|neurolog|keppra|hospital|clinic|blood test|gp|symptom|aura)")
        private val COMMON = setOf("the", "this", "that", "then", "there", "they", "monday", "tuesday", "wednesday", "thursday", "friday",
            "saturday", "sunday", "january", "february", "march", "april", "may", "june", "july", "august", "september", "october",
            "november", "december", "today", "tomorrow", "yesterday", "and", "but", "also", "just", "still", "maybe")
    }
}
