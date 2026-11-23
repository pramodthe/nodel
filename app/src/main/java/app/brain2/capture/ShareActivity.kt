package app.brain2.capture

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import app.brain2.AppGraph
import app.brain2.data.Note
import kotlinx.coroutines.launch
import java.time.LocalDate

/** Receives shared text (a "shared" note with its source app, R1.4), images (photo notes) and PDFs (document notes). */
class ShareActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Images and PDFs (one or several): stored as photo / document notes, read and organised on the phone.
        val streams: List<android.net.Uri> = when (intent?.action) {
            Intent.ACTION_SEND -> listOfNotNull(intent.getParcelableExtra(Intent.EXTRA_STREAM, android.net.Uri::class.java))
            Intent.ACTION_SEND_MULTIPLE -> intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, android.net.Uri::class.java).orEmpty()
            else -> emptyList()
        }
        if (streams.isNotEmpty()) {
            val g = AppGraph.get(this)
            val items = streams.map { it to contentResolver.getType(it) }
            g.scope.launch { items.forEach { (uri, mime) -> runCatching { g.notes.addFile(uri, mime, LocalDate.now()) } } }
            val n = streams.size
            Toast.makeText(this, if (n == 1) "Saved to Brain2. Reading it on this phone." else "Saved $n items to Brain2. Reading them on this phone.", Toast.LENGTH_SHORT).show()
            finish(); return
        }
        val text = intent?.takeIf { it.action == Intent.ACTION_SEND }?.let {
            listOfNotNull(it.getStringExtra(Intent.EXTRA_SUBJECT), it.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString())
                .joinToString("\n\n").trim()
        }
        if (text.isNullOrBlank()) { finish(); return }
        val source = referrer?.host?.let { pkg ->
            runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg)
        }
        val g = AppGraph.get(this)
        g.scope.launch { g.notes.addText(text, LocalDate.now(), kind = Note.Kind.SHARED, sourceApp = source) }
        Toast.makeText(this, "Saved to Brain2. It'll be organised next time you open Brain2.", Toast.LENGTH_SHORT).show()
        finish()
    }
}
