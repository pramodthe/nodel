package app.brain2.core.ai

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities

/** Whether a cloud call can reach the internet right now, so Brain2 can go straight to the phone's model when it can't. */
object Online {
    /**
     * Returns true if the phone has a network that Android has checked reaches the internet.
     *
     * Cheap (no network request). Without it, a cloud call offline waits for a connection timeout (about 20 seconds)
     * before the phone answers. A VPN counts only with a real network under it: a VPN app can stay "connected" and
     * "validated" with Wi-Fi and mobile data off.
     *
     * @return False when offline or on a network without internet (e.g. a Wi-Fi login page); true if it can't be told.
     */
    fun now(context: Context): Boolean = runCatching {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return true
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) return false
        if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        @Suppress("DEPRECATION")
        cm.allNetworks.any { n ->
            cm.getNetworkCapabilities(n)?.let { c ->
                !c.hasTransport(NetworkCapabilities.TRANSPORT_VPN) && c.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                    c.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            } == true
        }
    }.getOrDefault(true)
}
