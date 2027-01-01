package com.jamonete.coquus.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** La red del dispositivo. Que la haya no quiere decir que se llegue al servidor. */
class DeviceNetwork(context: Context) {
    private val manager = context.getSystemService(ConnectivityManager::class.java)
    private val _connected = MutableStateFlow(manager.activeNetwork != null)
    val connected: StateFlow<Boolean> = _connected.asStateFlow()

    /** Se paga por lo que se usa. */
    val isMetered: Boolean get() = manager.isActiveNetworkMetered

    init {
        manager.registerDefaultNetworkCallback(
            object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    _connected.value = true
                }

                override fun onLost(network: Network) {
                    _connected.value = false
                }
            }
        )
    }
}
