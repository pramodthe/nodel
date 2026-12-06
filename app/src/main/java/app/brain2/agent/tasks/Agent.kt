package app.brain2.agent.tasks

import androidx.room.withTransaction
import app.brain2.agent.ReminderScheduler
import app.brain2.agent.tasks.AgentCall
import app.brain2.core.ai.AiClient
import app.brain2.core.ai.AiException
import app.brain2.core.data.ActionItem
import app.brain2.core.data.AuditLog
import app.brain2.core.data.Brain2Database
import app.brain2.core.data.Note
import app.brain2.core.data.Reminder
import app.brain2.core.time.DateResolver
import app.brain2.retrieval.HybridRanker
import app.brain2.retrieval.Lexical
import app.brain2.retrieval.Query
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Tool allowlist (design.md §9.1). Anything else the model says is rejected. */
enum class Tool(val id: String, val isWrite: Boolean) {
    CREATE_NOTE("create_note", true), APPEND_TO_NOTE("append_to_note", true), RENAME_NOTE("rename_note", true),
    TRASH_NOTE("trash_note", true), RESTORE_NOTE("restore_note", true), ADD_ACTION("add_action", true),
    COMPLETE_ACTION("complete_action", true), SET_DUE_DATE("set_due_date", true), LIST_ACTIONS("list_actions", false),
    SEARCH("search", false);

    companion object { fun of(id: String) = entries.firstOrNull { it.id == id.trim().lowercase() } }
}

/** Validated, typed arguments — the only thing the executor accepts. */
@Serializable
data class PlanArgs(
    val text: String? = null, val noteId: Long? = null, val actionId: Long? = null, val title: String? = null,
    val dueAt: String? = null, val personEntityId: Long? = null, val personName: String? = null, val sourceFactId: Long? = null,
)

sealed interface AgentOutcome {
    data class Preview(val planId: String, val tool: Tool, val args: PlanArgs, val summary: String, val detail: String?, val source: String) : AgentOutcome
    data class Clarify(val question: String) : AgentOutcome
    data class Navigate(val tool: Tool) : AgentOutcome        // read-only: list_actions / search
    data class Failed(val reason: String) : AgentOutcome
}

@Serializable data class Undo(val tool: String, val noteId: Long? = null, val actionId: Long? = null, val previousText: String? = null,
                              val previousTitle: String? = null, val previousDue: String? = null, val previousStatus: String? = null)

/**
 * On-device agent (R12, design.md §9.2): request → AgentCall (Qwen, ONLY_ON_DEVICE) → validate on-device
 * (allowlist, arguments, local dates, targets exist) → preview → user confirms → transactional execute →
 * audit log with undo payload.
 */
class Agent(
    private val db: Brain2Database,
    private val ai: AiClient,
    private val ranker: HybridRanker,
    private val reminders: ReminderScheduler,
    /** Re-runs extraction/embedding when the agent creates or edits a note. */
    private val onNoteChanged: suspend (Long) -> Unit = {},
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }
    /** Undo for device actions ("device.*" audit entries), set by AppGraph to DeviceAgent.undo. */
    var deviceUndo: (suspend (AuditLog) -> Boolean)? = null
    private val fmt = DateTimeFormatter.ofPattern("EEE d MMM 'at' HH:mm")

    suspend fun plan(request: String, now: LocalDateTime = LocalDateTime.now()): AgentOutcome {
        val r = try { ai.agentCall(request) } catch (e: AiException) {
            // Nano can refuse harmless requests (ErrorCode 11 "policy check" on "I've paid Priya back…", B4 a07).
            // Simple completions have a deterministic on-device fallback; it goes through the same validation + preview.
            ruleBased(request)?.let { return validate(it, now, "ON_DEVICE") }
            return AgentOutcome.Failed("on-device model ${e.failure.name.lowercase().replace('_', ' ')}")
        }
        return validate(r.value, now, r.source.name, request).also {
            android.util.Log.i("Brain2Agent", "request=\"$request\" call=${r.value} → $it (${r.latencyMs} ms)")
        }
    }

    /** design.md §9.2 ToolValidator. Pure with respect to the model: everything here is deterministic. */
    suspend fun validate(c: AgentCall, now: LocalDateTime, source: String = "ON_DEVICE", request: String? = null): AgentOutcome {
        c.clarification?.takeIf { it.isNotBlank() && it.trim().lowercase() != "null" }?.let { return AgentOutcome.Clarify(it) }
        val tool = Tool.of(c.tool) ?: return if (c.tool.trim() == "none") AgentOutcome.Clarify("I'm not sure what to do — could you rephrase?")
            else AgentOutcome.Failed("that isn't something Nodel is allowed to do")
        if (!tool.isWrite) return AgentOutcome.Navigate(tool)
        val plan = UUID.randomUUID().toString()
        fun s(x: String?) = x?.trim()?.takeIf { it.isNotEmpty() && it.lowercase() != "null" }

        return when (tool) {
            Tool.ADD_ACTION -> {
                val proposed = s(c.text) ?: return AgentOutcome.Clarify("What should the reminder say?")
                // Nano sometimes switches writing system mid-phrase ("blood测试"): keep the user's own words instead.
                val text = if (request != null && TextChecks.foreignScript(proposed, request))
                    request.trim().replace(Regex("^(?i)(?:please\\s+)?(?:remind me to|add a to-?do to|add a to-?do:?|to-?do:?|note to self:?)\\s+"), "").trimEnd('.', '!')
                        .replaceFirstChar { it.uppercase() }
                else cleanText(proposed)
                val due = s(c.time)?.let { w ->
                    val d = DateResolver.resolve(w, now) ?: return AgentOutcome.Clarify("When exactly is \"$w\"?")
                    if (!d.at.isAfter(now)) return AgentOutcome.Clarify("That time has already passed — when should it be?")
                    d.at
                }
                AgentOutcome.Preview(plan, tool, PlanArgs(text = text, dueAt = due?.toString(), personName = s(c.person)),
                    "Add to-do: $text", due?.let { "Reminder ${it.format(fmt)}" } ?: "No reminder time", source)
            }
            Tool.COMPLETE_ACTION, Tool.SET_DUE_DATE -> {
                val target = s(c.target) ?: s(c.text) ?: return AgentOutcome.Clarify("Which to-do?")
                val action = findAction(target) ?: return AgentOutcome.Clarify("I couldn't find an open to-do matching \"$target\".")
                if (tool == Tool.COMPLETE_ACTION) AgentOutcome.Preview(plan, tool, PlanArgs(actionId = action.id), "Mark done: ${action.text}", null, source)
                else {
                    val w = s(c.time) ?: return AgentOutcome.Clarify("When should \"${action.text}\" be due?")
                    val d = DateResolver.resolve(w, now)?.at?.takeIf { it.isAfter(now) } ?: return AgentOutcome.Clarify("When exactly is \"$w\"?")
                    AgentOutcome.Preview(plan, tool, PlanArgs(actionId = action.id, dueAt = d.toString()), "Move \"${action.text}\"", "New time ${d.format(fmt)}", source)
                }
            }
            Tool.CREATE_NOTE -> {
                val text = cleanText(s(c.text) ?: return AgentOutcome.Clarify("What should the note say?"))
                if (text.isBlank()) return AgentOutcome.Clarify("What should the note say?")
                AgentOutcome.Preview(plan, tool, PlanArgs(text = text), "Create a note", "“$text”", source)
            }
            Tool.APPEND_TO_NOTE, Tool.RENAME_NOTE, Tool.TRASH_NOTE, Tool.RESTORE_NOTE -> {
                val target = s(c.target) ?: return AgentOutcome.Clarify("Which note?")
                val note = findNote(target, includeTrashed = tool == Tool.RESTORE_NOTE) ?: return AgentOutcome.Clarify("I couldn't find a note about \"$target\".")
                val label = "“${note.text.take(60)}${if (note.text.length > 60) "…" else ""}”"
                when (tool) {
                    Tool.APPEND_TO_NOTE -> s(c.text)?.let { AgentOutcome.Preview(plan, tool, PlanArgs(noteId = note.id, text = it), "Add to note $label", "+ “$it”", source) }
                        ?: AgentOutcome.Clarify("What should I add?")
                    Tool.RENAME_NOTE -> s(c.title)?.let { AgentOutcome.Preview(plan, tool, PlanArgs(noteId = note.id, title = it), "Rename note $label", "Title: $it", source) }
                        ?: AgentOutcome.Clarify("What should the new title be?")
                    Tool.TRASH_NOTE -> AgentOutcome.Preview(plan, tool, PlanArgs(noteId = note.id), "Move note to trash", label, source)
                    else -> AgentOutcome.Preview(plan, tool, PlanArgs(noteId = note.id), "Restore note from trash", label, source)
                }
            }
            else -> AgentOutcome.Failed("that isn't something Nodel can do yet")
        }
    }

    /** Executes a confirmed preview in one transaction and writes the audit entry with its undo payload. Returns the audit id. */
    suspend fun execute(p: AgentOutcome.Preview): Long {
        val a = p.args
        var scheduled: ActionItem? = null
        val auditId = db.withTransaction {
            val undo: Undo = when (p.tool) {
                Tool.ADD_ACTION -> {
                    val id = db.actions().insert(ActionItem(text = a.text!!, dueAt = a.dueAt, personEntityId = a.personEntityId, sourceFactId = a.sourceFactId, createdAt = System.currentTimeMillis()))
                    if (a.dueAt != null) { db.actions().insertReminder(Reminder(actionId = id, triggerAt = epoch(a.dueAt), state = "scheduled")); scheduled = db.actions().get(id) }
                    Undo(p.tool.id, actionId = id)
                }
                Tool.COMPLETE_ACTION -> {
                    val act = db.actions().get(a.actionId!!)!!
                    db.actions().update(act.copy(status = "done")); Undo(p.tool.id, actionId = act.id, previousStatus = act.status)
                }
                Tool.SET_DUE_DATE -> {
                    val act = db.actions().get(a.actionId!!)!!
                    db.actions().update(act.copy(dueAt = a.dueAt)); db.actions().deleteReminders(act.id)
                    db.actions().insertReminder(Reminder(actionId = act.id, triggerAt = epoch(a.dueAt!!), state = "scheduled"))
                    scheduled = act.copy(dueAt = a.dueAt); Undo(p.tool.id, actionId = act.id, previousDue = act.dueAt)
                }
                Tool.CREATE_NOTE -> {
                    val id = db.notes().insert(Note(createdAt = System.currentTimeMillis(), noteDate = LocalDate.now().toString(), kind = Note.Kind.TEXT, text = a.text!!))
                    Undo(p.tool.id, noteId = id)
                }
                Tool.APPEND_TO_NOTE -> {
                    val n = db.notes().get(a.noteId!!)!!
                    db.notes().setText(n.id, n.text.trimEnd() + "\n\n" + a.text); Undo(p.tool.id, noteId = n.id, previousText = n.text)
                }
                Tool.RENAME_NOTE -> {
                    val n = db.notes().get(a.noteId!!)!!
                    db.noteEdits().setTitle(n.id, a.title); Undo(p.tool.id, noteId = n.id, previousTitle = n.title)
                }
                Tool.TRASH_NOTE -> { db.notes().trash(a.noteId!!, System.currentTimeMillis()); Undo(p.tool.id, noteId = a.noteId) }
                Tool.RESTORE_NOTE -> { db.noteEdits().restore(a.noteId!!); Undo(p.tool.id, noteId = a.noteId) }
                else -> error("read-only tool")
            }
            db.audit().insert(AuditLog(at = System.currentTimeMillis(), planId = p.planId, tool = p.tool.id,
                argsJson = json.encodeToString(PlanArgs.serializer(), a), preview = p.summary + (p.detail?.let { " · $it" } ?: ""),
                inferenceSource = p.source, undoJson = json.encodeToString(Undo.serializer(), undo), state = "done"))
        }
        scheduled?.let { reminders.schedule(it) }
        if (p.tool == Tool.CREATE_NOTE || p.tool == Tool.APPEND_TO_NOTE) {
            val id = a.noteId ?: Json.decodeFromString(Undo.serializer(), db.audit().get(auditId)!!.undoJson).noteId
            id?.let { onNoteChanged(it) }
        }
        return auditId
    }

    /** Reverses one audit entry (R12.6). */
    suspend fun undo(auditId: Long): Boolean {
        val entry = db.audit().get(auditId) ?: return false
        if (entry.state != "done") return false
        if (entry.tool.startsWith("device.")) return deviceUndo?.invoke(entry) ?: false
        val u = json.decodeFromString(Undo.serializer(), entry.undoJson)
        var reschedule: ActionItem? = null
        db.withTransaction {
            when (Tool.of(u.tool)) {
                Tool.ADD_ACTION -> { reminders.cancel(u.actionId!!); db.actions().delete(u.actionId) }
                Tool.COMPLETE_ACTION -> db.actions().get(u.actionId!!)?.let { db.actions().update(it.copy(status = u.previousStatus ?: "open")) }
                Tool.SET_DUE_DATE -> db.actions().get(u.actionId!!)?.let {
                    db.actions().update(it.copy(dueAt = u.previousDue)); db.actions().deleteReminders(it.id); reminders.cancel(it.id)
                    if (u.previousDue != null) { db.actions().insertReminder(Reminder(actionId = it.id, triggerAt = epoch(u.previousDue), state = "scheduled")); reschedule = it.copy(dueAt = u.previousDue) }
                }
                Tool.CREATE_NOTE -> db.notes().deleteHard(u.noteId!!)
                Tool.APPEND_TO_NOTE -> db.notes().setText(u.noteId!!, u.previousText!!)
                Tool.RENAME_NOTE -> db.noteEdits().setTitle(u.noteId!!, u.previousTitle)
                Tool.TRASH_NOTE -> db.noteEdits().restore(u.noteId!!)
                Tool.RESTORE_NOTE -> db.notes().trash(u.noteId!!, System.currentTimeMillis())
                else -> {}
            }
            db.audit().setState(auditId, "undone")
        }
        reschedule?.let { reminders.schedule(it) }
        return true
    }

    /** Deterministic parser for the most common completion phrasings. */
    internal fun ruleBased(request: String): AgentCall? {
        val q = request.trim().trimEnd('.', '!')
        Regex("^(?:i've|i have|i) (?:paid|done|finished|called|sent|booked|returned) (.+)$", RegexOption.IGNORE_CASE).find(q)?.let {
            return AgentCall("complete_action", target = q.substringAfter(' ').substringAfter(' '))
        }
        Regex("^(?:mark|tick off) (.+?)(?: as (?:done|complete|completed))?$", RegexOption.IGNORE_CASE).find(q)?.let {
            return AgentCall("complete_action", target = it.groupValues[1])
        }
        return null
    }

    // ---------------------------------------------------------------- resolution helpers

    /** Best open to-do by keyword overlap; ambiguous ties are refused rather than guessed. */
    internal suspend fun findAction(target: String): ActionItem? {
        val kws = Lexical.keywords(target)
        val scored = db.actions().open().map { it to kws.count { k -> it.text.lowercase().contains(k) } }.filter { it.second > 0 }
            .sortedByDescending { it.second }
        if (scored.isEmpty()) return null
        if (scored.size > 1 && scored[0].second == scored[1].second) return null
        return scored[0].first
    }

    private suspend fun findNote(target: String, includeTrashed: Boolean): Note? {
        if (includeTrashed) {
            val kws = Lexical.keywords(target)
            return Lexical.ftsMatch(kws)?.let { m -> db.notes().searchIncludingTrash(m).maxByOrNull { n -> kws.count { n.text.lowercase().contains(it) } } }
        }
        val top = ranker.rank(Query(target), k = 5, signals = HybridRanker.Signals()).firstOrNull() ?: return null
        return db.notes().get(top.noteId)
    }

    private fun epoch(iso: String) = LocalDateTime.parse(iso).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    companion object {
        /** Cheap check before spending a Qwen call: does this read like an instruction rather than a question? */
        private val ACTION_START = Regex("^\\s*(remind me|remember to|don't forget to|add (a |an |another )?(quick )?(to-?do|reminder|task|note)|new (to-?do|reminder|task|note)\\b|(create|take|make|jot down|write) (a |an )?(quick )?note|note that|note to self|jot down|write down|mark|tick off|i've (done|paid|finished|called|sent)|move|reschedule|rename|delete|trash|restore|undelete|append|add to (my|the) note|set (a )?reminder)", RegexOption.IGNORE_CASE)
        fun looksLikeAction(text: String) = ACTION_START.containsMatchIn(text)

        private val COMMAND_WORDS = Regex("^(?:please\\s+)?(?:(?:add|take|make|create|write|jot down|new)\\s+(?:a\\s+|an\\s+|another\\s+)?(?:quick\\s+)?(?:note|to-?do|reminder|task)(?:\\s+(?:to self|for me))?|note to self|note that|jot down|write down|remind me|remember|don't forget)\\s*(?:(?:to|that|saying|about)\\b|[:,-])?\\s*",
            RegexOption.IGNORE_CASE)
        /** The model sometimes copies the whole request: "Add a note to call my parents" is saved as "Call my parents". */
        fun cleanText(text: String): String = text.trim().replace(COMMAND_WORDS, "").trim().trimEnd('.').replaceFirstChar { it.uppercase() }

        private val SAVE_WORDS = Regex("^(?:(?:hey|hi|ok|okay)\\b,?\\s*)?(?:(?:brain2|nodel)\\b,?\\s*)?(?:please\\s+)?(?:remember(?:\\s+that)?|don't forget that|note to self|note(?:\\s+that)?|jot (?:this |that )?down|write (?:this |that )?down|(?:add|take|make|create|write|new)\\s+(?:a |an |another )?(?:quick\\s+)?note(?:\\s+(?:to self|for me))?|save (?:this|that)|keep (?:this|that))\\b\\s*(?:(?:to|that|saying|about)\\b|[:,-])?\\s*",
            RegexOption.IGNORE_CASE)
        /** What to keep when the user says "Remember that Mum's birthday is 3 March": "Mum's birthday is 3 March". */
        fun cleanSave(text: String): String = text.trim().replace(SAVE_WORDS, "").trim().trimEnd('.').replaceFirstChar { it.uppercase() }
    }
}
