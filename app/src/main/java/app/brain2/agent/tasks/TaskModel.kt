package app.brain2.agent.tasks

import app.brain2.core.ai.AiClient
import app.brain2.core.ai.AiResult
import app.brain2.core.ai.fillPrompt
import app.brain2.core.ai.Generable
import app.brain2.core.ai.Guide
import kotlinx.serialization.Serializable

// What the to-do and notes agent sends to the phone's model.

/** The tasks agent's prompt, versioned. */
object TaskPrompts {
    const val ACTION_VERSION = "action.v2"

    /** Action (design.md §9): the model only picks a tool and copies phrases; validation and dates happen on-device. */
    fun action(request: String): String = fillPrompt("""
        You turn the user's request into ONE action in their private notes app. Choose the tool:
        - add_action: a to-do or reminder. "Remind me to call Daniel Thursday at 6" -> text "Call Daniel", time "Thursday at 6", person "Daniel"
        - complete_action: mark a to-do done. "I've paid Priya back" -> target "pay Priya back"
        - set_due_date: change when a to-do is due. "Move the deck to Friday" -> target "deck", time "Friday"
        - create_note: write a new note. "Note that the boiler was serviced" -> text "The boiler was serviced"
        - append_to_note: add to an existing note. target = which note, text = what to add
        - rename_note: target = which note, title = new title
        - trash_note / restore_note: target = which note
        - list_actions: show to-dos.  - search: the user is asking a question, not requesting an action
        - none: nothing to do
        Copy phrases from the request; never invent details. Copy time phrases exactly as said into "time".
        Keep every name from the request in "text" (e.g. "Send Carol the money", not "Send the money").

        Request: {{request}}
    """, "request" to request)
}

@Serializable
@Generable(description = "One action the user asked Nodel to take on their notes or to-dos")
data class AgentCall(
    @Guide(description = "One of: create_note, append_to_note, rename_note, trash_note, restore_note, add_action, complete_action, set_due_date, list_actions, search, none")
    val tool: String,
    @Guide(description = "Text to write: the note text, the text to append, or the to-do itself (e.g. 'Call Daniel'). Null if not needed.")
    val text: String? = null,
    @Guide(description = "Words identifying the EXISTING note or to-do this acts on (e.g. 'the Leeds note', 'call Daniel'). Null if not needed.")
    val target: String? = null,
    @Guide(description = "When, copied exactly as the user said it (e.g. 'Thursday at 6', 'tomorrow'). Never compute a date. Null if none.")
    val time: String? = null,
    @Guide(description = "A person named in the request, exactly as written, or null")
    val person: String? = null,
    @Guide(description = "New title for rename_note, else null")
    val title: String? = null,
    @Guide(description = "If the request is unclear, a short question to ask the user; else null")
    val clarification: String? = null,
) {
    companion object
}

/** Action request → AgentCall. Raw request text, so on the phone only (design.md §9.2). */
suspend fun AiClient.agentCall(request: String): AiResult<AgentCall> =
    onDeviceObject(AgentCall.serializer(), TaskPrompts.action(request), maxTokens = 200)
