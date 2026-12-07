package app.nodel.spike

import android.content.Context
import android.os.SystemClock
import app.nodel.AppGraph
import kotlinx.coroutines.flow.first

/**
 * Debug builds only: what GLiNER2.5 marks in Maya's notes and documents with personal-detail labels (numbers, codes,
 * addresses, contact details), to see whether it finds exact values before Personal's graph relies on it. Started with
 * `--es spike personal-probe`; results in logcat, tag Nodel.
 */
class PersonalProbe(private val context: Context, private val log: (String) -> Unit) {
    suspend fun run() {
        val g = AppGraph.get(context)
        val gliner = g.ai.gliner
        log("[probe] installed: ${gliner.isInstalled()}")
        val labels = linkedMapOf(
            "ID_NUMBER" to "An identification or reference number, e.g. an NHS number, a policy number, a patient number, a serial number",
            "SECRET" to "A password, PIN, lock combination or access code",
            "PHONE" to "A telephone number",
            "EMAIL" to "An email address",
            "ADDRESS" to "A postal address of a home or building",
            "NETWORK" to "The name of a Wi-Fi network",
            "BLOOD_GROUP" to "A blood group, e.g. O negative",
            "ALLERGY" to "Something a person is allergic to",
        )
        val docs = g.db.docs().stored().map { "doc ${it.title}" to it.text }
        val notes = g.db.notes().timeline().first().filter { n -> docs.none { false } }.map { "note ${it.noteDate}" to it.text }
        val texts = (notes + docs).filter { (_, t) -> Regex("\\d{3}|@|password|combination|allergic|negative|positive|address|until|key").containsMatchIn(t) }
        val t0 = SystemClock.elapsedRealtime()
        for ((name, text) in texts) {
            val spans = gliner.entities(text, labels, 0.4f)
            if (spans.isNotEmpty()) log("  [probe] $name: " + spans.joinToString(" · ") { "${it.label}=\"${it.text}\" %.2f".format(it.confidence) })
        }
        log("[probe] ${texts.size} texts in ${SystemClock.elapsedRealtime() - t0} ms")
        log("[probe] done")
    }
}
