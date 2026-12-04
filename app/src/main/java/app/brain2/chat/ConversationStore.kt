package app.brain2.chat

import android.content.Context
import android.util.Log
import androidx.compose.runtime.snapshotFlow
import app.brain2.agent.device.DeviceResult
import app.brain2.agent.device.Understanding
import app.brain2.agent.general.GeneralAgent
import app.brain2.agent.tasks.AgentOutcome
import app.brain2.core.ai.Source
import app.brain2.core.privacy.HealthWords
import app.brain2.retrieval.AskOutcome
import app.brain2.retrieval.Citation
import app.brain2.retrieval.DocQuery
import app.brain2.retrieval.FoundDoc
import app.brain2.retrieval.RankedResult
import app.brain2.retrieval.RetrievalTrace
import app.brain2.retrieval.SourceRef
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * The assistant's one conversation, kept on this phone (`conversation.json` in the app's private files), so it's still
 * there when Brain2 opens again. There are no sessions: like a messaging thread, it just keeps going, and you scroll up
 * for the past. Clear it from Ask's menu; Delete everything removes it too.
 *
 * What comes back: your words and photos, Brain2's answers with their citations and found documents, the screens it
 * designed, notes it kept, and a one-line record of anything else (a phone command, a health answer, a reminder
 * offered). A reminder or phone command you never confirmed comes back as that record, not as live buttons.
 */
object ConversationStore {
    private const val FILE = "conversation.json"
    /** The most turns kept: older ones drop off the top. */
    private const val MAX_TURNS = 300
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }
    @Volatile private var started = false
    /** "[3]": a citation number in an answer, meaningless outside the turn it was shown in. */
    private val CITE_MARK = Regex("\\s?\\[\\d{1,2}]")

    @Serializable data class Cite(val n: Int, val noteId: Long, val date: String? = null, val line: String = "")
    @Serializable data class Doc(val noteId: Long, val kind: String, val type: String? = null, val title: String, val date: String,
                                 val mediaPath: String? = null, val merchant: String? = null, val total: String? = null,
                                 val appointmentAt: String? = null, val appointmentWhat: String? = null,
                                 val matched: List<String> = emptyList(), val snippet: String = "", val why: String = "")
    @Serializable data class Stored(
        val question: String, val at: Long, val photo: String? = null,
        /** The subject pinned at this point ("Lunch with Tom at Bincho"): shown as a marker in the stream. */
        val marker: String? = null,
        val answer: String? = null, val source: String? = null, val cites: List<Cite> = emptyList(), val cited: List<Int> = emptyList(),
        val notFound: Boolean = false, val found: Boolean = false,
        val docs: List<Doc>? = null, val docLabel: String? = null, val docNewest: Boolean = false, val docAbout: List<String> = emptyList(),
        val screen: List<String>? = null,
        /** Who laid out [screen]: "phone", or "cloud" (the cloud model, from the data's shape). Null in older saves: the phone. */
        val screenBy: String? = null,
        val savedNoteId: Long? = null, val savedText: String? = null, val savedPhoto: String? = null, val savedUndone: Boolean = false,
        /** Anything else, as one line: a phone command's result, a health answer, a general answer, an offered reminder. */
        val reply: String? = null, val replyFoot: String? = null,
        /** Memory's record of an answer and the user's verdict on it ("up" or "down"). */
        val trace: String? = null, val feedback: String? = null,
        /** The memory tools the agent called for the answer, and how long it took. */
        val calls: List<app.brain2.retrieval.ToolUse> = emptyList(), val seconds: Double? = null,
        /**
         * Answered from the user's own records, drawn as a card (health, lab, medicine, or a person from memory), or
         * about health: kept out of memory's chat, so memory never learns its own answer back.
         */
        val health: Boolean = false,
        /** A phone command ("vibrate", "battery level"): kept out of memory's chat, as its result is only true for a moment. */
        val device: Boolean = false,
        /** What memory learned from something the user told Brain2, as sentences. */
        val learned: List<String> = emptyList(),
    )

    private fun file(c: Context) = File(c.filesDir, FILE)

    /**
     * Loads the saved conversation into [Conversation.turns] (once per process), then saves it again whenever a turn
     * finishes or changes. Call from the Ask screen; later calls do nothing.
     */
    @OptIn(FlowPreview::class)
    fun start(context: Context, scope: CoroutineScope) {
        if (started) return
        started = true
        val app = context.applicationContext
        scope.launch(Dispatchers.Main) {
            val loaded = withContext(Dispatchers.IO) {
                runCatching { json.decodeFromString<List<Stored>>(file(app).readText()) }.getOrDefault(emptyList())
            }
            if (loaded.isNotEmpty()) {
                // Anything asked before loading finished stays after the restored past.
                val now = Conversation.turns.toList()
                Conversation.turns.clear()
                Conversation.turns.addAll(loaded.map(::restore) + now)
            }
            snapshotFlow { Conversation.turns.filter { !it.busy && !it.tour }.takeLast(MAX_TURNS).map(::store) }
                .distinctUntilChanged()
                .debounce(600)
                .collect { list -> withContext(Dispatchers.IO) { write(app, list) } }
        }
    }

    /** Clears the conversation on screen and on disk. */
    fun clear(context: Context) {
        Conversation.turns.clear()
        runCatching { file(context).delete() }
    }

    private fun write(c: Context, list: List<Stored>) {
        runCatching {
            val f = file(c); val tmp = File(c.filesDir, "$FILE.tmp")
            tmp.writeText(json.encodeToString(list))
            if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
        }.onFailure { Log.w("Brain2Chat", "couldn't save the conversation", it) }
    }

    // ---------------------------------------------------------------- turn → stored

    private fun cite(c: Citation) = Cite(c.n, c.result.noteId, c.result.date?.toString(), c.line)

    internal fun store(t: Turn): Stored {
        val o = t.outcome
        val docs = (o as? AskOutcome.Documents)
        val screen = t.screen
        return Stored(
            question = t.question, at = t.at, photo = t.photo, marker = t.marker,
            answer = (o as? AskOutcome.Answer)?.text, source = (o as? AskOutcome.Answer)?.source?.name,
            cites = o?.citations.orEmpty().takeIf { o is AskOutcome.Answer || o is AskOutcome.Found }.orEmpty().map(::cite),
            cited = (o as? AskOutcome.Answer)?.cited.orEmpty().toList(),
            notFound = o is AskOutcome.NotFound && screen == null, found = o is AskOutcome.Found,
            docs = docs?.docs?.map { d -> Doc(d.noteId, d.kind, d.type, d.title, d.date, d.mediaPath, d.merchant, d.total, d.appointmentAt?.toString(),
                d.appointmentWhat, d.matched, d.snippet, d.why) },
            docLabel = docs?.query?.label, docNewest = docs?.query?.newest ?: false, docAbout = docs?.query?.about.orEmpty(),
            screen = screen?.messages, screenBy = screen?.by,
            savedNoteId = t.saved?.noteId, savedText = t.saved?.text, savedPhoto = t.saved?.photoPath, savedUndone = t.saved?.undone ?: false,
            reply = t.pastReply ?: summary(t) ?: "Offered a form; it wasn't submitted.".takeIf { screen != null && app.brain2.genui.GenCatalog.hasForm(screen.messages) },
            replyFoot = t.pastFoot ?: summaryFoot(t),
            trace = (o as? AskOutcome.Answer)?.traceId, feedback = t.feedback,
            calls = (o as? AskOutcome.Answer)?.calls.orEmpty(), seconds = (o as? AskOutcome.Answer)?.seconds,
            health = t.health != null || t.screen != null || HealthWords.matches(t.question),
            device = t.device != null,
            learned = t.learned,
        )
    }

    /** One readable line for the parts of a turn that can't come back live. */
    private fun summary(t: Turn): String? {
        val lines = mutableListOf<String>()
        (listOfNotNull(t.device) + t.moreDevices).forEach { d ->
            when (val r = d.result) {
                is DeviceResult.Done -> lines += r.message + if (d.undone) " (undone)" else ""
                is DeviceResult.Opened -> lines += r.message
                is DeviceResult.Failed -> lines += r.reason
                is DeviceResult.NeedsPermission -> lines += r.why
                is DeviceResult.NeedsAccess -> lines += r.why
                DeviceResult.OpenCamera -> lines += "Opened the camera"
                null -> when (val u = d.understanding) {
                    is Understanding.Ready -> lines += "Offered: ${u.plan.summary}" + if (d.cancelled) " (cancelled)" else " (not confirmed)"
                    is Understanding.Clarify -> lines += u.question
                    is Understanding.NotUnderstood -> lines += u.reason
                    null -> {}
                }
            }
        }
        t.general?.let { g ->
            // A Google Search answer may only be shown with its sources and Search suggestions, which aren't saved: the
            // saved conversation says that a search was done, not what it found.
            (g.web as? GeneralAgent.Reply.Web)?.let { lines += "Searched with Google (the answer was shown with its sources then; ask again to see it)." } ?: when (val r = g.reply) {
                is GeneralAgent.Reply.Text -> lines += r.text
                is GeneralAgent.Reply.Failed -> lines += r.reason
                GeneralAgent.Reply.NeedsWeb -> lines += "That needed a web search."
                else -> {}
            }
        }
        t.health?.let { h -> (h.text ?: h.logged)?.let { lines += it } }
        (t.task?.result as? app.brain2.agent.tasks.TextTaskAgent.Result.Done)?.let { lines += it.text }
        when (val a = t.agent) {
            is AgentOutcome.Preview -> lines += if (t.auditId != null) "Done: ${a.summary}" + if (t.undone) " (undone)" else "" else "Offered: ${a.summary} (not confirmed)"
            is AgentOutcome.Clarify -> lines += a.question
            is AgentOutcome.Failed -> lines += a.reason
            else -> {}
        }
        t.done?.let { lines += it }
        (t.outcome as? AskOutcome.Failed)?.let { lines += "Couldn't answer: ${it.message}" }
        (t.outcome as? AskOutcome.Blocked)?.let { lines += "Brain2 stopped this before sending: ${it.reasons.joinToString()}" }
        return lines.filter { it.isNotBlank() }.distinct().joinToString("\n").ifBlank { null }
    }

    private fun summaryFoot(t: Turn): String? = when {
        t.task?.result is app.brain2.agent.tasks.TextTaskAgent.Result.Done -> (t.task!!.result as app.brain2.agent.tasks.TextTaskAgent.Result.Done).let {
            "${t.task!!.request.label}, " + if (it.cloud) "written by the cloud model with names hidden" else "written on this phone" }
        t.device != null -> "Phone command"
        t.general?.web is GeneralAgent.Reply.Web -> "Searched the web in the cloud"
        (t.general?.reply as? GeneralAgent.Reply.Text)?.by == "clock" -> "From this phone's clock"
        (t.general?.reply as? GeneralAgent.Reply.Text)?.by == "agenda" -> "From your to-dos and documents, on this phone"
        (t.general?.reply as? GeneralAgent.Reply.Text)?.by == "memory" -> "From your memory, on this phone"
        (t.general?.reply as? GeneralAgent.Reply.Text)?.by == "lookahead" -> "Looked up on the web"
        (t.general?.reply as? GeneralAgent.Reply.Text)?.by == "thinkahead" -> "Thought ahead by the cloud model with your memory"
        t.general != null -> "Answered on this phone"
        t.health != null -> "From your own logs, on this phone"
        t.agent != null -> "Notes and to-dos"
        else -> null
    }

    // ---------------------------------------------------------------- stored → turn

    private val TRACE = RetrievalTrace(emptyMap(), 0.0)

    private fun citation(c: Cite) = Citation(c.n, RankedResult(SourceRef(SourceRef.Kind.CHUNK, 0), c.noteId,
        c.date?.let { runCatching { LocalDate.parse(it) }.getOrNull() }, app.brain2.core.data.ChunkSource(0, c.noteId, c.line, c.date.orEmpty()), TRACE), c.line)

    /**
     * Tells whether a saved card can still be drawn.
     *
     * @param messages The card's A2UI messages, as saved.
     * @param names The component names the catalogue has now, e.g. setOf("Column", "LabReport").
     * @return True if every component the card uses is in [names]. False for an unknown component or unreadable JSON.
     */
    internal fun drawable(messages: List<String>, names: Set<String>): Boolean = runCatching {
        messages.all { m ->
            val components = Json.parseToJsonElement(m).jsonObject["updateComponents"]?.jsonObject?.get("components")?.jsonArray.orEmpty()
            components.all { c -> c.jsonObject["component"]?.jsonPrimitive?.content in names }
        }
    }.getOrDefault(false)

    internal fun restore(s: Stored): Turn = Turn(s.question, s.photo, s.at).apply {
        busy = false
        restored = true
        learned = s.learned
        marker = s.marker
        outcome = when {
            s.answer != null -> AskOutcome.Answer(s.answer, runCatching { Source.valueOf(s.source ?: "") }.getOrDefault(Source.ON_DEVICE),
                s.cites.map(::citation), s.cited.toSet(), emptyMap(), 0, traceId = s.trace, calls = s.calls, seconds = s.seconds)
            s.found -> AskOutcome.Found(s.cites.map(::citation), emptyMap())
            s.docs != null -> AskOutcome.Documents(DocQuery(about = s.docAbout, label = s.docLabel ?: "item", newest = s.docNewest),
                s.docs.map { d -> FoundDoc(d.noteId, d.kind, d.type, d.title, d.date, d.mediaPath, d.merchant, d.total,
                    d.appointmentAt?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() }, d.appointmentWhat, d.matched, d.snippet, d.why) },
                emptyList(), emptyMap())
            s.notFound -> AskOutcome.NotFound(emptyList(), emptyMap())
            else -> null
        }
        // A card saved by an earlier version may use a component that is gone: the turn then comes back without it.
        // A form comes back as its record (what was done, or that it wasn't), never as live buttons to tap again.
        screen = s.screen?.takeIf { drawable(it, app.brain2.genui.Brain2Catalog.names) && !app.brain2.genui.GenCatalog.hasForm(it) }
            ?.let { app.brain2.genui.GenUiEngine.Screen(it, s.screenBy ?: "phone") }
        saved = s.savedNoteId?.let { SavedTurn(it, s.savedText.orEmpty(), s.savedPhoto, reading = false).also { sv -> sv.undone = s.savedUndone } }
        pastReply = s.reply
        pastFoot = s.replyFoot
        feedback = s.feedback
    }
}
