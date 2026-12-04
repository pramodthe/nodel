package app.brain2.genui

import android.content.Context
import app.brain2.AppGraph
import app.brain2.chat.Conversation
import app.brain2.chat.Turn
import app.brain2.genui.Dataset
import app.brain2.genui.GenUiEngine
import app.brain2.genui.Part
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Debug builds only: every component in Brain2's A2UI catalogue, one message each, in the Ask conversation, filled
 * from the notes on this phone, so the whole catalogue can be looked over in place. Each message is labelled with
 * its component and the question its data came from. The tour's messages are never saved, so they are gone when
 * Brain2 restarts. Started with `adb shell am start -n app.brain2/.MainActivity --es screen ask --ez catalog_tour true`.
 */
object CatalogTour {
    suspend fun run(graph: AppGraph, context: Context) {
        val today = LocalDate.now()
        add("Catalogue tour: ${app.brain2.genui.Brain2Catalog.names.size} components", "Each message below is one component from Brain2's A2UI " +
            "catalogue, filled from your notes and memory. These messages aren't saved: they're gone when Brain2 restarts.")
        // Column is the root of every screen below; Heading is a part with a title and no data.
        add("Column + Heading", screen = GenUiEngine.compile(listOf(Part("h", "Heading", null, "This is a Heading")), Dataset(kotlinx.serialization.json.buildJsonObject {})))
        // DailyBrief is Home's list of suggestions, built the same way Home builds it.
        val brief = runCatching { app.brain2.genui.Brief(graph, context).messages(today) }.getOrDefault(emptyList())
        if (brief.isNotEmpty()) add("DailyBrief", "Home's suggestions", screen = brief) else add("DailyBrief", "Not shown: Home has nothing to suggest today.")

        memoryCards(graph)
        health(graph, today)
        val labs = runCatching { graph.labs.all() }.getOrDefault(emptyList())
        val labNote = "Data from your lab reports in Documents. Laid out on this phone only."
        app.brain2.genui.LabSurface.reportMessages(labs)?.let { add("LabReport", labNote, screen = it) } ?: add("LabReport", "Not shown: no lab report on this phone.")
        labs.lastOrNull()?.results?.firstOrNull { it.status != app.brain2.health.LabParser.Status.IN_RANGE }?.let { r ->
            app.brain2.genui.LabSurface.testMessages(labs, r.key)?.let { add("LabTest", labNote, screen = it) }
        } ?: add("LabTest", "Not shown: no lab report on this phone.")
        val meds = runCatching { graph.medicines.current() }.getOrDefault(emptyList())
        app.brain2.genui.MedSurface.messages(meds)?.let { add("MedicineList", "Data from your prescriptions in Documents. Laid out on this phone only.", screen = it) }
            ?: add("MedicineList", "Not shown: no prescription on this phone.")
    }

    /**
     * The components fed by memory and Brain2's records, each from the question Ask would gather it for: people,
     * how two people connect, promises, money, what happened, a decision, and the four forms.
     */
    private suspend fun memoryCards(graph: AppGraph) {
        val gatherer = app.brain2.genui.Gatherer(graph)
        val mg = graph.noteMemory.graph()
        suspend fun show(component: String, question: String, path: String) {
            val d = runCatching { gatherer.gather(question, mg = mg).first }.getOrNull()
            if (d?.resolve(path) == null) { add(component, "Not shown: nothing for “$question” on this phone."); return }
            add(component, "For “$question”", screen = GenUiEngine.compile(listOf(Part("p0", component, path, null)), d))
        }
        val person = mg?.people?.maxByOrNull { mg.factsOf(it).size }?.let { mg.display(it) }
        if (person != null) {
            val q = "Tell me about $person"
            show("PersonCard", q, "d.person"); show("PersonHeader", q, "d.person"); show("RelationChips", q, "d.person.relations")
            show("QuoteCard", q, "d.person.quotes"); show("FactList", q, "d.person.recent")
        } else listOf("PersonCard", "PersonHeader", "RelationChips", "QuoteCard", "FactList").forEach { add(it, "Not shown: memory knows no one yet.") }
        // Two people memory connects, for PathView.
        val pair = mg?.people?.let { ps -> ps.asSequence().flatMap { a -> ps.asSequence().filter { it != a }.map { a to it } }
            .firstOrNull { (a, b) -> (mg.path(a, b)?.size ?: 0) >= 3 } }
        if (pair != null) show("PathView", "How is ${mg.display(pair.first)} connected to ${mg.display(pair.second)}?", "d.path")
        else add("PathView", "Not shown: memory doesn't connect two people through someone else.")
        show("PeopleTable", "Who do I know?", "d.people")
        show("Timeline", "What happened in the last 120 days?", "d.timeline")
        show("PromiseList", "What do I need to do?", "d.promises")
        show("MoneySummary", "What did I spend?", "d.money")
        show("StatTiles", "What did I spend?", "d.money.stats")
        show("BarChart", "What did I spend?", "d.money.byWeek")
        show("PurchaseList", "What did I spend?", "d.money.purchases")
        // A decision: a note that says what was decided, asked about in its own words.
        val decided = graph.db.notes().between(LocalDate.now().minusYears(2).toString(), LocalDate.now().toString())
            .firstOrNull { Regex("(?i)\\b(decided|chose|went with|switched to)\\b").containsMatchIn(it.text) }
        if (decided != null) show("DecisionCard", "Why did I " + decided.text.substringAfter("decided").substringAfter("chose").take(60).trim().trimEnd('.'), "d.decision")
        else add("DecisionCard", "Not shown: no note says what you decided.")
        show("ReminderForm", "Remind me to call $person tomorrow at 6pm".replace("call null", "call the bank"), "d.draft.reminder")
        show("EventForm", "Plan dinner${person?.let { " with $it" }.orEmpty()} on Friday at Bond Street café", "d.draft.event")
        show("NoteForm", "Make a note that the boiler code is 4471", "d.draft.note")
        show("ExpenseForm", "Log £12.50 for lunch", "d.draft.expense")
    }

    /** Health components: laid out on the phone from the log, as Ask does for a health question. Meals from the last day with any. */
    private val HEALTH = listOf("HealthToday", "MealList", "Macros", "HealthWeek", "WeightTrend")

    private suspend fun health(graph: AppGraph, today: LocalDate) {
        val mealDay = app.brain2.genui.HealthSurface.lastDayWithMeals(graph, today) ?: today
        for (c in HEALTH) {
            val day = if (c == "MealList" || c == "Macros" || c == "HealthToday") mealDay else today
            val msgs = runCatching { app.brain2.genui.HealthSurface.messages(graph, c, day, today) }.getOrNull()
            val when_ = when (day) { today -> "today"; today.minusDays(1) -> "yesterday"; else -> day.format(java.time.format.DateTimeFormatter.ofPattern("d MMM", java.util.Locale.UK)) }
            if (msgs != null) add(c, "Data from your health log, $when_. Laid out on this phone only.", screen = msgs)
            else add(c, "Not shown: couldn't read the health log.")
        }
    }

    private suspend fun add(label: String, note: String? = null, screen: List<String>? = null) = withContext(Dispatchers.Main) {
        Conversation.turns += Turn(label).apply {
            busy = false; tour = true
            pastReply = note
            pastFoot = if (screen != null) "Catalogue tour" else null
            screen?.let { this.screen = GenUiEngine.Screen(it) }
        }
    }
}
