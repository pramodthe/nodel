package app.nodel.chat

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.nodel.agent.device.DeviceResult
import app.nodel.agent.device.Understanding
import app.nodel.agent.general.GeneralAgent
import app.nodel.agent.tasks.AgentOutcome
import app.nodel.health.Health
import app.nodel.health.HealthMath
import app.nodel.retrieval.AskOutcome
import java.io.File

/*
 * The conversation's state: one Turn per message, with Nodel's side filled in by whichever agent handled it.
 * Every property is Compose state, so a card redraws as its work finishes.
 */

/** One exchange in the conversation. Nodel's side fills in as the work finishes. */
class Turn(val question: String, photo: String? = null, val at: Long = System.currentTimeMillis()) {
    /** A photo the user added (shown in their bubble); moves with the file when a meal goes to the food folder. */
    var photo by mutableStateOf(photo)
    /** The device agent's question this message answers ("What time?"), if it is a reply to one. */
    var answersQuestion: String? = null
    /** The Home suggestion this turn came from: marked done when the user confirms (Cancel keeps the suggestion). */
    var briefKey: String? = null
    /** Told, not asked: what Nodel kept. */
    var saved by mutableStateOf<SavedTurn?>(null)
    var choice by mutableStateOf<PhotoChoice?>(null)
    var busy by mutableStateOf(true)
    /** How long the answer took on the phone, in milliseconds; null while working, and for a turn from the saved conversation. */
    var took by mutableStateOf<Long?>(null)
    var status by mutableStateOf("Searching your notes on this phone")
    var outcome by mutableStateOf<AskOutcome?>(null)
    var screen by mutableStateOf<app.nodel.genui.GenUiEngine.Screen?>(null)
    var agent by mutableStateOf<AgentOutcome?>(null)
    var auditId by mutableStateOf<Long?>(null)
    var undone by mutableStateOf(false)
    var done by mutableStateOf<String?>(null)
    /** What memory learned from something the user told Nodel, as sentences ("You work at a construction company"). */
    var learned by mutableStateOf<List<String>>(emptyList())
    /** While memory is still learning from what the user told Nodel, or if it couldn't yet: a line saying so. */
    var learning by mutableStateOf<String?>(null)
    /** True once memory learned from this turn as it was answered (a told turn), so it isn't learned from twice. */
    var learnedFrom = false
    /** Memory's question after this turn: two entities it thinks may be one ("Tom" and "Tom Baker"). */
    var same by mutableStateOf<SameQuestion?>(null)
    /** True once a form in this turn's card was submitted; false again if it failed and came back to fix. */
    var formSent = false
    /** Where the router sent this turn, who chose it and d1's probability; null if it skipped the router. */
    var route: Triple<app.nodel.agent.RouteMemory.Route, String, Double?>? = null
    /** Set when the router sent this turn to the device agent or the general agent. */
    var device by mutableStateOf<DeviceTurn?>(null)
    var general by mutableStateOf<GeneralTurn?>(null)
    var health by mutableStateOf<HealthTurn?>(null)
    /** The second and later steps when one message became several phone commands. */
    val moreDevices = androidx.compose.runtime.mutableStateListOf<DeviceTurn>()
    /** The user's verdict on this answer: "up", "down" or null. */
    var feedback by mutableStateOf<String?>(null)
    /** The step that answered, e.g. "notes", "plans", "general" or "device" (steps in [AnswerVerdicts.NOT_ANSWERS] don't answer). */
    var by: String? = null
    /** Memory's record of the user's verdict on this answer ([app.nodel.memory.AnswerMemory]); null until one is given. */
    var answerTrace: String? = null
    /** What Nodel did with the user's earlier verdict on a question like this one, shown under the answer. */
    var verdictNote by mutableStateOf<String?>(null)
    /** After a thumbs-down: the stored facts the answer relied on, each with whether it is still current. */
    var factsUsed by mutableStateOf<List<Pair<String, Boolean>>?>(null)
    /** Loaded from the saved conversation: shown as it was, with citations opening their notes. */
    var restored = false
    /** "Asking about: …" — where a note or insight was pinned; drawn as a marker in the stream, not a question. */
    var marker: String? = null
    /** A "near" answer's places (maps/NearbyAsk), shown as a card with a small map. */
    var nearby by mutableStateOf<app.nodel.maps.Maps.Focus?>(null)
    /** The places a near answer (or a follow-up to one) is about, for the next message's follow-up; not saved. */
    var places: app.nodel.maps.PlacesContext? = null
    /** What Plans answered on this turn, for the next message's follow-up ("And Tom?"); not saved. */
    var plansAsked: app.nodel.plans.PlansFollow.Asked? = null
    /**
     * The reply as one text, and a saved turn's one-line record of what can't come back live (a phone command, a health
     * answer…). Watched, so a reply that arrives after the answer is first drawn (one a model writes) appears at once.
     */
    var pastReply by mutableStateOf<String?>(null)
    var pastFoot by mutableStateOf<String?>(null)
    /** What a graph agent's query found, before the agent wrote its reply for the question (agent/AgentReplyModel). */
    var found: String? = null
    /** The same as labelled facts, one a line: what the agent's reply is written from. */
    var facts: String? = null
    /** An ID number or a password in the reply: Live puts it on the screen instead of reading it aloud. */
    var sensitive = false
    /** Summarise / rewrite / translate / proofread a text (a pinned note, Nodel's last result, or text after a colon). */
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
class TaskTurn(val request: app.nodel.agent.tasks.TextTask.Request, val source: String, val of: String) {
    var result by mutableStateOf<app.nodel.agent.tasks.TextTaskAgent.Result?>(null)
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

/** A general-agent turn: the on-device answer. */
class GeneralTurn(val message: String) {
    var reply by mutableStateOf<GeneralAgent.Reply?>(null)
}

/** Something the user told Nodel to keep: saved at once as a note, then shown with what Nodel learned from it. */
class SavedTurn(val noteId: Long, val text: String, val photoPath: String? = null, val sortedBy: String? = null, val reading: Boolean = photoPath != null) {
    var undone by mutableStateOf(false)
}

/** A photo the phone couldn't sort: the user says what it is. */
class PhotoChoice(val file: File) { var picked by mutableStateOf(false) }

/** A health turn: the answer from the user's own logs, or a meal or weight being logged. */
class HealthTurn(val request: app.nodel.health.HealthRequest) {
    var text by mutableStateOf<String?>(null)
    var day by mutableStateOf<HealthMath.Day?>(null)
    var outcome by mutableStateOf<Health.Outcome?>(null)
    var weightId by mutableStateOf<Long?>(null)
    var undone by mutableStateOf(false)
    var logged by mutableStateOf<String?>(null)
    /** True when the phone's model wrote the answer (over the health log); false when code did. */
    var byModel by mutableStateOf(false)
}
