package app.brain2.memory.adk

import app.brain2.core.data.Brain2Database
import app.brain2.core.data.NoteDoc
import app.brain2.retrieval.DocFinder
import app.brain2.retrieval.DocQuery
import com.google.adk.kt.tools.BaseTool
import com.google.adk.kt.tools.ToolContext
import com.google.adk.kt.types.FunctionDeclaration
import com.google.adk.kt.types.Schema
import com.google.adk.kt.types.Type

/**
 * Brain2's own tool for the memory agent: finds the documents the user kept (receipts, tickets, letters, warranties) by
 * type, words and date, with the fields the document reader found (shop, total, date).
 *
 * Read-only. Medical letters and prescriptions are left out, because tool results go to the cloud model.
 *
 * @param db Brain2's database, where documents and their fields are.
 */
class FindDocumentsTool(private val db: Brain2Database) : BaseTool(NAME, DESCRIPTION) {
    override fun declaration() = FunctionDeclaration(NAME, DESCRIPTION, parameters = Schema(
        type = Type.OBJECT,
        properties = mapOf("request" to Schema(type = Type.STRING,
            description = "What to find, in the user's words, e.g. \"my latest receipt from Argos\" or \"the train ticket for Friday\".")),
        required = listOf("request"),
    ))

    override suspend fun run(context: ToolContext, args: Map<String, Any?>): Any {
        val request = args["request"]?.toString()?.trim().orEmpty()
        if (request.isEmpty()) return "Error: say what to find."
        // A request that names no type ("the Argos one") searches every document by its words.
        val query = DocQuery.parse(request) ?: DocQuery(about = request.lowercase().split(Regex("\\W+")).filter { it.length > 2 })
        val found = DocFinder(db).find(query, rankedNoteIds = emptyList(), limit = 6).filter { it.type !in HEALTH }
        if (found.isEmpty()) return "No matching documents."
        return found.joinToString("\n") { d ->
            "- ${d.title} (" + listOfNotNull(d.type ?: d.kind, d.date.take(10), d.merchant, d.total).joinToString(", ") + ")"
        }
    }

    private companion object {
        const val NAME = "find_documents"
        const val DESCRIPTION = "Find documents the user kept (receipts, invoices, tickets, letters, warranties, IDs) by type, " +
            "words and date. Returns each with its type, date, shop and total. Use it when the user asks for a document or " +
            "for a detail printed on one."
        val HEALTH = setOf(NoteDoc.Type.MEDICAL, NoteDoc.Type.PRESCRIPTION)
    }
}
