package app.nodel.link

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.util.Log
import app.nodel.AppGraph
import app.nodel.InternalIntent
import app.nodel.MainActivity
import app.nodel.agent.device.DevicePlan
import app.nodel.chat.Attach
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.concurrent.TimeUnit

/**
 * The link to the Nodel device: the small desk board that talks to the hub on the user's computer (Muse's companion
 * server with MUSE_CHARACTER=nodel, `companion/muse_phone.py`). While linked, this foreground service keeps a websocket
 * to the hub open, with a quiet notification, and does what the hub asks: one phone action at a time, decided by
 * [LinkActions]. It sends back only what happened ("Ringing for 30 seconds", "It's on the phone: tap the
 * notification…"), never the calendar, contacts or notes.
 *
 * Linked with [Link.set] (debug: `--es hub_link "ws://<computer>:8765/phone|<code>"`), on the same WiFi as the hub. The
 * code is the hub's NODEL_PHONE_TOKEN, so another computer on the network can't send this phone actions. Limits: the
 * link is plain ws on the home network (the code travels in the clear there), and ColorOS may still stop the service
 * when the phone sleeps for long; it connects again when Nodel is opened.
 */
class LinkService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val client = OkHttpClient.Builder().pingInterval(20, TimeUnit.SECONDS).readTimeout(0, TimeUnit.MILLISECONDS).build()
    private var socket: WebSocket? = null
    private var reconnect: Job? = null
    private var wait = 2_000L
    @Volatile private var running = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_UNLINK) {
            Link.clear(this)
            stopSelf()
            return START_NOT_STICKY
        }
        startForeground(NOTE_ID, status(false), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        if (!running) {
            running = true
            connect()
        } else if (Link.state.value != "linked") {
            // Started again (Nodel came to the screen, perhaps with the permission just allowed): try now.
            reconnect?.cancel()
            wait = 2_000L
            connect()
        }
        return START_STICKY
    }

    override fun onDestroy() {
        running = false
        reconnect?.cancel()
        socket?.close(1000, "unlinked")
        scope.cancel()
        Link.state.value = "off"
        super.onDestroy()
    }

    private fun connect() {
        val (url, code) = Link.target(this) ?: run { stopSelf(); return }
        if (!Link.canReach(this)) return lost("Nodel may not reach devices on your WiFi: allow it in Nodel")
        socket?.cancel()
        Link.state.value = "connecting"
        val request = Request.Builder().url(url).header("Authorization", "Bearer $code").build()
        socket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                wait = 2_000L
                Link.state.value = "linked"
                Log.i(TAG, "linked to the hub")
                webSocket.send(buildJsonObject { put("type", "hello"); put("app", "Nodel") }.toString())
                notifyStatus(true)
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                val msg = runCatching { Json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return
                if (msg["type"]?.jsonPrimitive?.contentOrNull == "action") scope.launch { act(webSocket, msg) }
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) = lost("closed ($code)")

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) =
                lost(if (response?.code == 401) "the hub refused the code" else (t.message ?: t.javaClass.simpleName))
        })
    }

    // Try again a little later each time (2 s, 4 s … a minute) while linked.
    private fun lost(why: String) {
        if (!running) return
        Link.state.value = "waiting"
        Log.i(TAG, "link lost: $why; trying again in ${wait / 1000} s")
        notifyStatus(false)
        reconnect?.cancel()
        reconnect = scope.launch {
            delay(wait)
            wait = (wait * 2).coerceAtMost(60_000L)
            if (running) connect()
        }
    }

    private suspend fun act(webSocket: WebSocket, msg: JsonObject) {
        val id = msg["id"]?.jsonPrimitive?.contentOrNull ?: return
        val toolId = msg["action"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val args = (msg["args"] as? JsonObject)?.mapValues { it.value.jsonPrimitive.contentOrNull.orEmpty() }.orEmpty()
        val said = msg["said"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val (state, text) = try {
            when (val d = LinkActions.decide(toolId, args)) {
                is LinkActions.Decision.Run -> LinkActions.reply(AppGraph.get(applicationContext).device.run(d.plan).first)
                is LinkActions.Decision.Tap ->
                    if (notifyTap(id, said, toolId, args, d.plan)) "tap" to LinkActions.tapText(d.plan)
                    else "failed" to "Nodel can't show notifications on the phone: open Nodel there to allow them."
                is LinkActions.Decision.Say -> d.state to d.text
                LinkActions.Decision.Form -> app.nodel.form.FormService.request()
            }
        } catch (e: Exception) {
            Log.w(TAG, "linked action failed", e)
            "failed" to "Nodel couldn't do that on the phone just now."
        }
        // The action's name and outcome only: its details can be a message's words.
        Log.i(TAG, "the device asked for $toolId: $state")
        webSocket.send(buildJsonObject { put("type", "result"); put("id", id); put("state", state); put("text", text) }.toString())
    }

    // A notification with the action: a tap opens Ask with its card (Attach.Device), confirmed there as usual.
    private fun notifyTap(id: String, said: String, toolId: String, args: Map<String, String>, plan: DevicePlan): Boolean {
        val nm = getSystemService(NotificationManager::class.java)
        if (!nm.areNotificationsEnabled()) return false
        channels(nm)
        val call = Link.callJson(said.ifBlank { plan.summary }, toolId, args)
        val open = PendingIntent.getActivity(this, id.hashCode(),
            Intent(this, MainActivity::class.java).putExtra(Link.EXTRA_CALL, call).putExtra(InternalIntent.EXTRA, InternalIntent.token)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        nm.notify(TAP_BASE + (id.hashCode() and 0xFFFF), Notification.Builder(this, CHANNEL_TAP)
            .setSmallIcon(android.R.drawable.ic_menu_send)
            .setContentTitle("From your Nodel device")
            .setContentText(plan.summary.replace(" · ", " ") + (plan.detail?.let { " · $it" } ?: ""))
            .setContentIntent(open).setAutoCancel(true).build())
        return true
    }

    private fun status(linked: Boolean): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        channels(nm)
        val unlink = PendingIntent.getService(this, 1, Intent(this, LinkService::class.java).setAction(ACTION_UNLINK), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, CHANNEL_STATUS)
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentTitle(if (linked) "Linked to your Nodel device" else "Looking for your Nodel device")
            .setContentText(if (linked) "Ask it to ring your phone, turn on the flashlight or pause the music." else "On the same WiFi as the computer it talks to.")
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, "Unlink", unlink).build())
            .build()
    }

    private fun notifyStatus(linked: Boolean) = getSystemService(NotificationManager::class.java).notify(NOTE_ID, status(linked))

    private fun channels(nm: NotificationManager) {
        if (nm.getNotificationChannel(CHANNEL_STATUS) == null)
            nm.createNotificationChannel(NotificationChannel(CHANNEL_STATUS, "Nodel device link", NotificationManager.IMPORTANCE_MIN))
        if (nm.getNotificationChannel(CHANNEL_TAP) == null)
            nm.createNotificationChannel(NotificationChannel(CHANNEL_TAP, "Actions from your Nodel device", NotificationManager.IMPORTANCE_HIGH))
    }

    companion object {
        const val TAG = "NodelLink"
        const val ACTION_UNLINK = "app.nodel.link.UNLINK"
        private const val NOTE_ID = 4410
        private const val TAP_BASE = 4411
        private const val CHANNEL_STATUS = "nodel_link"
        private const val CHANNEL_TAP = "nodel_link_actions"
    }
}

/** Whether the phone is linked to a hub, and where: kept in Nodel's own preferences. */
object Link {
    /** MainActivity's extra for an action tapped in a notification: [callJson]. */
    const val EXTRA_CALL = "device_call"

    /** Android 17's permission to reach devices on the home network, which the link needs (a runtime permission). */
    const val LOCAL_NETWORK = "android.permission.ACCESS_LOCAL_NETWORK"

    /** True when Nodel may reach the home network (always before Android 17). */
    fun canReach(c: Context): Boolean = android.os.Build.VERSION.SDK_INT < 37 ||
        c.checkSelfPermission(LOCAL_NETWORK) == android.content.pm.PackageManager.PERMISSION_GRANTED

    /** "off", "connecting", "linked" or "waiting", for the log and a later settings row. */
    val state = kotlinx.coroutines.flow.MutableStateFlow("off")

    private fun prefs(c: Context) = c.getSharedPreferences("link", Context.MODE_PRIVATE)

    /**
     * Returns the hub's address and code while linked.
     *
     * @return E.g. ("ws://192.168.0.96:8765/phone", "k3Jd9…"); null when not linked.
     */
    fun target(c: Context): Pair<String, String>? {
        val p = prefs(c)
        val url = p.getString("url", null) ?: return null
        val code = p.getString("code", null) ?: return null
        return url to code
    }

    /**
     * Links the phone to the hub at [url] with [code] and starts the link. Call it while Nodel is on screen: Android
     * doesn't let an app start a foreground service from the background.
     */
    fun set(c: Context, url: String, code: String) {
        prefs(c).edit().putString("url", url).putString("code", code).apply()
        c.stopService(Intent(c, LinkService::class.java))
        c.startForegroundService(Intent(c, LinkService::class.java))
    }

    /** Unlinks: forgets the hub and stops the link. */
    fun clear(c: Context) {
        prefs(c).edit().clear().apply()
        c.stopService(Intent(c, LinkService::class.java))
    }

    /** Starts the link if the phone is linked, e.g. when Nodel comes to the screen; does nothing otherwise. */
    fun startIfLinked(c: Context) {
        if (target(c) == null) return
        runCatching { c.startForegroundService(Intent(c, LinkService::class.java)) }
            .onFailure { Log.w(LinkService.TAG, "couldn't start the link: ${it.message}") }
    }

    /** The JSON a tapped notification carries: what was said, the action's id and its details. */
    fun callJson(said: String, toolId: String, args: Map<String, String>): String = buildJsonObject {
        put("said", said); put("tool", toolId)
        put("args", buildJsonObject { args.forEach { (k, v) -> put(k, v) } })
    }.toString()

    /**
     * Reads [callJson] back as Ask's request.
     *
     * @return The request; null if [raw] isn't one.
     */
    fun attachOf(raw: String): Attach.Device? = runCatching {
        val o = Json.parseToJsonElement(raw).jsonObject
        Attach.Device(o["said"]!!.jsonPrimitive.content, o["tool"]!!.jsonPrimitive.content,
            (o["args"] as? JsonObject)?.mapValues { it.value.jsonPrimitive.content }.orEmpty())
    }.getOrNull()
}
