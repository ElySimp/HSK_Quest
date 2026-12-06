package com.faldo.hsk_quest.util

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Observes device network connectivity and exposes synchronous checks plus a reactive [StateFlow]
 * so Splash/Login can prompt offline users and background sync can auto-flush on reconnect.
 */
class NetworkMonitor(context: Context) {

    private val connectivityManager =
        context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager

    private val _isOnlineFlow = MutableStateFlow(checkCurrentConnectivity())
    val isOnlineFlow: StateFlow<Boolean> = _isOnlineFlow.asStateFlow()

    init {
        registerCallback()
    }

    fun isOnline(): Boolean {
        val current = checkCurrentConnectivity()
        _isOnlineFlow.value = current
        return current
    }

    private fun checkCurrentConnectivity(): Boolean {
        val cm = connectivityManager ?: return true
        return runCatching {
            val activeNetwork = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(activeNetwork) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        }.getOrDefault(false)
    }

    private fun registerCallback() {
        val cm = connectivityManager ?: return
        runCatching {
            cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    _isOnlineFlow.value = true
                }

                override fun onCapabilitiesChanged(
                    network: Network,
                    networkCapabilities: NetworkCapabilities,
                ) {
                    val hasInternet = networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    _isOnlineFlow.value = hasInternet
                }

                override fun onLost(network: Network) {
                    _isOnlineFlow.value = checkCurrentConnectivity()
                }
            })
        }
    }
}
