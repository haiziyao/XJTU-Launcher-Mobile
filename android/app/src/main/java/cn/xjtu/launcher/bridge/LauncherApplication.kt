package cn.xjtu.launcher

import android.app.Application
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch

class LauncherApplication : Application() {
    internal lateinit var feedback: cn.xjtu.launcher.diagnostics.FeedbackGate
        private set
    override fun onCreate() {
        super.onCreate()
        feedback = cn.xjtu.launcher.diagnostics.installFeedback(this)
        val manager = getSystemService(ConnectivityManager::class.java) ?: return
        // One observer per process, matching the lifetime of the native session.
        val changes = Channel<Unit>(Channel.CONFLATED)
        val observer = object : ConnectivityManager.NetworkCallback() {
            private val route = DefaultRoute { changes.trySend(Unit) }

            override fun onAvailable(network: Network) = route.available(network.networkHandle)
            override fun onLost(network: Network) = route.lost(network.networkHandle)
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                route.validation(network.networkHandle, caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED))
            }
        }
        try {
            manager.registerDefaultNetworkCallback(observer)
        } catch (_: RuntimeException) {
            // Android may refuse callback registration. Core route preferences still expire.
            return
        }
        CoroutineScope(Dispatchers.IO).launch {
            for (change in changes) LiveBridge.request("""{"op":"networkChanged"}""")
        }
    }
}

// ConnectivityManager delivers these callbacks serially. Validation after a
// captive portal may change without replacing the underlying network.
internal class DefaultRoute(private val changed: () -> Unit) {
    private var current: Long? = null
    private var validated: Boolean? = null

    fun available(handle: Long) {
        if (handle == current) return
        current = handle
        validated = null
        changed()
    }

    fun lost(handle: Long) {
        if (handle != current) return
        current = null
        validated = null
        changed()
    }

    fun validation(handle: Long, ready: Boolean) {
        if (handle != current) return
        val previous = validated
        validated = ready
        if (previous != null && previous != ready) changed()
    }
}
