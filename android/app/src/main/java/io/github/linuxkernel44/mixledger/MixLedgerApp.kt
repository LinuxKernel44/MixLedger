package io.github.linuxkernel44.mixledger

import android.app.Application
import android.net.ConnectivityManager
import android.net.Network
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class MixLedgerApp : Application() {
    val container: AppContainer by lazy { AppContainer(this) }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onCreate() {
        super.onCreate()
        // Background check for new client activity, as the user set it.
        container.uiSettings.let { ui ->
            io.github.linuxkernel44.mixledger.notify.StudioAlerts.schedule(this, ui.notify.value, ui.notifyEvery.value)
        }
        // When a connection comes back, send the comments that were written offline and refresh the open player.
        val cm = getSystemService(ConnectivityManager::class.java)
        runCatching {
            cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    scope.launch {
                        if (container.outbox.flush() > 0) container.engine.reloadComments()
                    }
                }
            })
        }
    }
}
