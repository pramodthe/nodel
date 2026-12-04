package app.brain2.chat

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.brain2.agent.device.DeviceResult
import app.brain2.agent.device.Understanding
import app.brain2.agent.general.GeneralAgent
import app.brain2.agent.tasks.AgentOutcome
import app.brain2.health.Health
import app.brain2.health.HealthMath
import app.brain2.retrieval.AskOutcome
import java.io.File

/*
 * The conversation's state: one Turn per message, with Brain2's side filled in by whichever agent handled it.
 * Every property is Compose state, so a card redraws as its work finishes.
 */

/** One exchange in the conversation. Brain2's side fills in as the work finishes. */
class Turn(val question: String, photo: String? = null, val at: Long = System.currentTimeMillis()) {
    /** A photo the user added (shown in their bubble); moves with the file when a meal goes to the food folder. */
    var photo by mutableStateOf(photo)
    /** The device agent's question this message answers ("What time?"), if it is a reply to one. */
    var answersQuestion: String? = null
    /** The Home suggestion this turn came from: marked done when the user confirms (Cancel keeps the suggestion). */
    var briefKey: String? = null
    /** Told, not asked: what Brain2 kept. */
    var saved by mutableStateOf<SavedTurn?>(null)
    var choice by mutableStateOf<PhotoChoice?>(null)
    var busy by mutableStateOf(true)
    var status by mutableStateOf("Searching your notes on this phone")
    var outcome by mutableStateOf<AskOutcome?>(null)
    var screen by mutableStateOf<app.brain2.genui.GenUiEngine.Screen?>(null)
    var agent by mutableStateOf<AgentOutcome?>(null)
    var auditId by mutableStateOf<Long?>(null)
    var undone by mutableStateOf(false)
    var done by mutableStateOf<String?>(null)
    /** What memory learned from something the user told Brain2, as sentences ("You work at a construction company"). */
    var learned by mutableStateOf<List<String>>(emptyList())
    /** While memory is still learning from what the user told Brain2, or if it couldn't yet: a line saying so. */
    var learning by mutableStateOf<String?>(null)
    /** True once memory learned from this turn as it was answered (a told turn), so it isn't learned from twice. */
    var learnedFrom = false
    /** Memory's question after this turn: two entities it thinks may be one ("Tom" and "Tom Baker"). */
    var same by mutableStateOf<SameQuestion?>(null)
    /** True once a form in this turn's card was submitted; false again if it failed and came back to fix. */
    var formSent = false
    /** Set when the router sent this turn to the device agent or the general agent. */
    var device by mutableStateOf<DeviceTurn?>(null)
    var general by mutableStateOf<GeneralTurn?>(null)
    var health by mutableStateOf<HealthTurn?>(null)
    /** The second and later steps when one message became several phone commands. */
    val moreDevices = androidx.compose.runtime.mutableStateListOf<DeviceTurn>()
    /** The user's verdict on this answer: "up", "down" or null. */
    var feedback by mutableStateOf<String?>(null)
    /** After a thumbs-down: the stored facts the answer relied on, each with whether it is still current. */
    var factsUsed by mutableStateOf<List<Pair<String, Boolean>>?>(null)
    /** Loaded from the saved conversation: shown as it was, with citations opening their notes. */
    var restored = false
    /** "Asking about: …" — where a note or insight was pinned; drawn as a marker in the stream, not a question. */
    var marker: String? = null
    /** A saved turn's one-line record of what can't come back live (a phone command, a health answer…). */
    var pastReply: String? = null
    var pastFoot: String? = null
    /** Summarise / rewrite / translate / proofread a text (a pinned note, Brain2's last result, or text after a colon). */
    var task by mutableStateOf<TaskTurn?>(null)
    /** Part of the debug catalogue tour ([CatalogTour]): shown, never saved. */
    var tour = false
}

/**
 * A "maybe the same" question: memory kept two entities apart because the evidence was weak, and asks the user.
 *
 * @property pair The pair, as memory flagged it.
 * @property what What both are, e.g. "person" or "place".
 * @property facts What memory knows about each, one line each, e.g. "Tom Baker: works at Acme".
 * @property why Why it asks, e.g. "Both are linked to Acme.".
 */
class SameQuestion(val pair: io.github.pramodthe.relatememory.memory.DuplicatePair, val what: String, val facts: List<String>, val why: String) {
    /** True while the answer is being saved. */
    var working by mutableStateOf(false)
    /** After the answer: what memory did, e.g. "Tom is now part of Tom Baker."; or why it couldn't. */
    var result by mutableStateOf<String?>(null)
}

/** A text task in the conversation: what was asked, on which text, and the result once it's written. */
class TaskTurn(val request: app.brain2.agent.tasks.TextTask.Request, val source: String, val of: String) {
    var result by mutableStateOf<app.brain2.agent.tasks.TextTaskAgent.Result?>(null)
    var working by mutableStateOf(false)
}

/** The one conversation: kept in memory while the app runs and saved on the phone ([ConversationStore]). */
object Conversation { val turns = mutableStateListOf<Turn>() }

/** A device turn in the conversation: what was understood, and what happened. */
class DeviceTurn(val request: String) {
    /** "Step 2 of 3" when one message became several commands. */
    var step by mutableStateOf<String?>(null)
    var understanding by mutableStateOf<Understanding?>(null)
    var result by mutableStateOf<DeviceResult?>(null)
    var auditId by mutableStateOf<Long?>(null)
    var undone by mutableStateOf(false)
    /** Set when Undo couldn't put things back, e.g. Android keeps the alarm volume above a minimum. */
    var undoFailed by mutableStateOf(false)
    var working by mutableStateOf(false)
    var cancelled by mutableStateOf(false)
}

/** A general-agent turn: the on-device answer, and the cloud answer if the user asked for it. */
class GeneralTurn(val message: String) {
    var reply by mutableStateOf<GeneralAgent.Reply?>(null)
    /** The web search's answer (or why it failed), once the user tapped Search. */
    var web by mutableStateOf<GeneralAgent.Reply?>(null)
    var webBusy by mutableStateOf(false)
    /** The search panel is open: it shows exactly what will be searched before anything is sent. */
    var webOpen by mutableStateOf(false)
    /** Names from the user's notes they chose to include in the search (entity ids). */
    var include by mutableStateOf(setOf<Long>())
}

/** Something the user told Brain2 to keep: saved at once as a note, then shown with what Brain2 learned from it. */
class SavedTurn(val noteId: Long, val text: String, val photoPath: String? = null, val sortedBy: String? = null, val reading: Boolean = photoPath != null) {
    var undone by mutableStateOf(false)
}

/** A photo Qwen couldn't sort: the user says what it is. */
class PhotoChoice(val file: File) { var picked by mutableStateOf(false) }

/** A health turn: the answer from the user's own logs, or a meal or weight being logged. */
class HealthTurn(val request: app.brain2.health.HealthRequest) {
    var text by mutableStateOf<String?>(null)
    var day by mutableStateOf<HealthMath.Day?>(null)
    var outcome by mutableStateOf<Health.Outcome?>(null)
    var weightId by mutableStateOf<Long?>(null)
    var undone by mutableStateOf(false)
    var logged by mutableStateOf<String?>(null)
    /** True when Qwen wrote the answer (over the health log); false when code did. */
    var byModel by mutableStateOf(false)
}
