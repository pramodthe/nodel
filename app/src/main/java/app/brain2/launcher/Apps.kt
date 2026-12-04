package app.brain2.launcher

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.graphics.Rect
import android.net.Uri
import android.os.Process
import android.provider.MediaStore
import android.provider.Telephony
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** One launchable app, as Brain2 Home shows it. */
data class App(val label: String, val component: ComponentName, val icon: ImageBitmap) {
    val key get() = component.flattenToString()
}

/**
 * The apps on the phone (Android's LauncherApps, so work-profile badges and disabled apps are handled by the system),
 * the dock the user pins, and opening an app. Nothing here leaves the phone.
 */
class Apps(private val context: Context) {
    private val launcher = context.getSystemService(LauncherApps::class.java)
    private val prefs = context.getSharedPreferences("brain2_home", Context.MODE_PRIVATE)

    /** Every launchable app except Brain2 Home itself, sorted by name. Icons are drawn once, here, off the main thread. */
    suspend fun load(iconPx: Int = 144): List<App> = withContext(Dispatchers.IO) {
        launcher.getActivityList(null, Process.myUserHandle())
            .filterNot { it.componentName.className == HomeActivity::class.java.name }
            .map { a ->
                val icon = runCatching { a.getBadgedIcon(0).toBitmap(iconPx, iconPx).asImageBitmap() }
                    .getOrElse { context.packageManager.defaultActivityIcon.toBitmap(iconPx, iconPx).asImageBitmap() }
                App(a.label.toString(), a.componentName, icon)
            }
            .sortedBy { it.label.lowercase() }
    }

    fun open(app: App, bounds: Rect? = null) {
        runCatching { launcher.startMainActivity(app.component, Process.myUserHandle(), bounds, null) }
            .onFailure { context.packageManager.getLaunchIntentForPackage(app.component.packageName)?.let { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
    }

    fun info(app: App) = runCatching {
        launcher.startAppDetailsActivity(app.component, Process.myUserHandle(), null, null)
    }

    /**
     * The dock: what the user pinned, or else the phone's own defaults for calls, messages, the camera and the browser.
     */
    fun dock(all: List<App>): List<App> {
        val pinned = prefs.getString(DOCK, null)?.split('\n')?.filter { it.isNotBlank() }
        val byKey = all.associateBy { it.key }
        if (pinned != null) return pinned.mapNotNull { byKey[it] }
        fun pkg(i: Intent) = context.packageManager.resolveActivity(i, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
            ?.takeUnless { it == "android" }
        val packages = listOfNotNull(
            pkg(Intent(Intent.ACTION_DIAL)),
            runCatching { Telephony.Sms.getDefaultSmsPackage(context) }.getOrNull(),
            pkg(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)),
            pkg(Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com"))),
        ).distinct()
        return packages.mapNotNull { p -> all.firstOrNull { it.component.packageName == p } }
    }

    fun inDock(all: List<App>, app: App) = dock(all).any { it.key == app.key }

    fun pin(all: List<App>, app: App, on: Boolean) {
        val now = dock(all).map { it.key }.toMutableList()
        if (on && app.key !in now && now.size < MAX_DOCK) now += app.key
        if (!on) now -= app.key
        prefs.edit().putString(DOCK, now.joinToString("\n")).apply()
    }

    companion object {
        private const val DOCK = "dock"
        const val MAX_DOCK = 5

        /** Apps matching what's typed: names that start with it first, then names containing it. */
        fun <T> search(all: List<T>, query: String, max: Int = 8, label: (T) -> String): List<T> {
            val q = query.trim().lowercase()
            if (q.isEmpty()) return emptyList()
            val name = { a: T -> label(a).lowercase() }
            val first = all.filter { name(it).startsWith(q) }
            val word = all.filter { it !in first && name(it).split(' ', '-', '.').any { w -> w.startsWith(q) } }
            val contains = all.filter { it !in first && it !in word && q in name(it) }
            return (first + word + contains).take(max)
        }
    }
}
