package app.brain2.capture

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.RemoteViews
import app.brain2.MainActivity
import app.brain2.R

/**
 * Brain2 from anywhere on the phone, not only inside the app: launcher shortcuts (res/xml/shortcuts.xml), a home-screen
 * widget, a Quick Settings tile, and the phone's assistant gesture once the user picks Brain2 as their digital
 * assistant app (MainActivity handles ACTION_ASSIST). Each one opens the same front door: type, speak or snap.
 */
object Everywhere {
    /** The extra every entry point sets on MainActivity. */
    const val EXTRA = "brain2_action"
    const val ASK = "ask"; const val LISTEN = "listen"; const val CAMERA = "camera"

    fun intent(context: Context, action: String): Intent = Intent(context, MainActivity::class.java)
        .putExtra(EXTRA, action)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)

    fun pending(context: Context, action: String, code: Int): PendingIntent =
        PendingIntent.getActivity(context, code, intent(context, action), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
}

/** Home-screen widget: Brain2's box on the launcher. */
class TellWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val views = RemoteViews(context.packageName, R.layout.widget_tell).apply {
            setOnClickPendingIntent(R.id.widget_box, Everywhere.pending(context, Everywhere.ASK, 10))
            setOnClickPendingIntent(R.id.widget_camera, Everywhere.pending(context, Everywhere.CAMERA, 11))
            setOnClickPendingIntent(R.id.widget_mic, Everywhere.pending(context, Everywhere.LISTEN, 12))
        }
        ids.forEach { manager.updateAppWidget(it, views) }
    }
}

/** Quick Settings tile: pull down, tap, speak. Works from any app; asks to unlock first when the phone is locked. */
class AskTileService : TileService() {
    override fun onStartListening() {
        qsTile?.apply {
            state = Tile.STATE_INACTIVE
            label = getString(R.string.tile_label)
            subtitle = "Speak to Brain2"
            updateTile()
        }
    }

    override fun onClick() {
        val open = {
            if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(Everywhere.pending(this, Everywhere.LISTEN, 13))
            else @Suppress("DEPRECATION") startActivityAndCollapse(Everywhere.intent(this, Everywhere.LISTEN))
        }
        if (isLocked) unlockAndRun { open() } else open()
    }
}
