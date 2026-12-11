package app.nodel.places

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.util.Log
import app.nodel.AppGraph
import app.nodel.agent.loop.Loop
import app.nodel.core.data.Place
import com.google.android.gms.location.Geofence
import com.google.android.gms.location.GeofencingEvent
import com.google.android.gms.location.GeofencingRequest
import com.google.android.gms.location.LocationServices
import com.google.android.gms.tasks.Tasks
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

/**
 * Place reminders: Google Play Services watches the user's places (geofences) and wakes Nodel when the user has been at
 * one for a minute (not driving past). Check-ins then say what's due there, if anything ([PlaceRules]). Where each
 * place is was learned on the phone ([Place]); the places go to Play Services on the phone only.
 *
 * Off until the user turns it on (You → Places); it needs the location all the time ("Allow all the time").
 */
object PlaceFences {
    const val TAG = "NodelPlaces"
    private const val PREFS = "places"
    /** How long the user stays near a place before it counts as arriving. */
    const val DWELL_MS = 60_000

    /** Whether place reminders are on. */
    fun on(context: Context): Boolean = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("on", false)

    /** Turns place reminders on or off, and watches the places (or stops). */
    suspend fun setOn(context: Context, on: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("on", on).apply()
        sync(context)
    }

    /** Whether Nodel may watch places: the precise location, and in the background. */
    fun permitted(context: Context): Boolean =
        listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_BACKGROUND_LOCATION).all {
            context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED
        }

    /**
     * Watches the saved places, replacing what was watched before; with reminders off, without permission or without
     * places, watches none. Called when places change, when Nodel starts and after the phone restarts.
     *
     * @return How many places are watched.
     */
    @SuppressLint("MissingPermission")
    suspend fun sync(context: Context): Int = withContext(Dispatchers.IO) {
        val client = LocationServices.getGeofencingClient(context)
        runCatching { Tasks.await(client.removeGeofences(intent(context))) }
        val places = AppGraph.get(context).db.places().all()
        if (!on(context) || !permitted(context) || places.isEmpty()) return@withContext 0
        val request = GeofencingRequest.Builder()
            .setInitialTrigger(GeofencingRequest.INITIAL_TRIGGER_DWELL)
            .addGeofences(places.take(MAX).map(::fence))
            .build()
        runCatching { Tasks.await(client.addGeofences(request, intent(context))) }
            .onFailure { Log.w(TAG, "places not watched", it) }
            .fold({ Log.i(TAG, "watching ${places.size.coerceAtMost(MAX)} place(s)"); places.size.coerceAtMost(MAX) }, { 0 })
    }

    /**
     * The user arrived at the place [placeId] (from a geofence, or a debug hook): check-ins look at what's due there.
     * Once a day per place (the event's key has the day).
     */
    suspend fun arrived(context: Context, placeId: Long) {
        Loop.offer(context, "place", "place:$placeId:${LocalDate.now()}", Loop.PLACE, payload = placeId.toString())
        Loop.kick(context)
    }

    private fun fence(p: Place): Geofence = Geofence.Builder()
        .setRequestId(p.id.toString())
        .setCircularRegion(p.lat, p.lon, p.radiusM.toFloat())
        .setExpirationDuration(Geofence.NEVER_EXPIRE)
        .setTransitionTypes(Geofence.GEOFENCE_TRANSITION_DWELL)
        .setLoiteringDelay(DWELL_MS)
        .build()

    private fun intent(context: Context): PendingIntent = PendingIntent.getBroadcast(context, 0, Intent(context, PlaceReceiver::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)

    // Play Services watches at most 100 geofences for an app.
    private const val MAX = 100
}

/** Play Services says the user has stayed at one of their places: check-ins look at what's due there. */
class PlaceReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val event = GeofencingEvent.fromIntent(intent) ?: return
        if (event.hasError()) { Log.w(PlaceFences.TAG, "geofence error ${event.errorCode}"); return }
        val ids = event.triggeringGeofences.orEmpty().mapNotNull { it.requestId.toLongOrNull() }
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try { ids.forEach { PlaceFences.arrived(context.applicationContext, it) } } finally { pending.finish() }
        }
    }
}

/** After the phone restarts, Play Services has forgotten the places: watch them again. */
class PlaceBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch { try { PlaceFences.sync(context.applicationContext) } finally { pending.finish() } }
    }
}
