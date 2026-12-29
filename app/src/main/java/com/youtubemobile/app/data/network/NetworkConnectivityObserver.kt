package com.youtubemobile.app.data.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import com.youtubemobile.app.domain.model.NetworkStatus
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Monitors Wi-Fi and cellular (4G/5G) transitions in real time without polling.
 * Notifies UI and video player immediately on network loss, handoff, or recovery.
 */
@Singleton
class NetworkConnectivityObserver @Inject constructor(
    @ApplicationContext context: Context
) {
    private val connectivityManager =
        context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    private val _status = MutableStateFlow(readCurrentStatus())
    val status: StateFlow<NetworkStatus> = _status.asStateFlow()

    init {
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()

        runCatching {
            connectivityManager.registerNetworkCallback(
                request,
                object : ConnectivityManager.NetworkCallback() {
                    override fun onAvailable(network: Network) {
                        _status.value = readCurrentStatus()
                    }

                    override fun onCapabilitiesChanged(
                        network: Network,
                        networkCapabilities: NetworkCapabilities
                    ) {
                        _status.value = parseCapabilities(networkCapabilities)
                    }

                    override fun onLost(network: Network) {
                        _status.value = readCurrentStatus()
                    }
                }
            )
        }
    }

    fun readCurrentStatus(): NetworkStatus {
        val activeNetwork = connectivityManager.activeNetwork
            ?: return NetworkStatus(
                isConnected = false,
                isWifi = false,
                isCellular = false,
                isMetered = false,
                transportLabel = "Offline"
            )
        val caps = connectivityManager.getNetworkCapabilities(activeNetwork)
            ?: return NetworkStatus(
                isConnected = false,
                isWifi = false,
                isCellular = false,
                isMetered = false,
                transportLabel = "Offline"
            )
        return parseCapabilities(caps)
    }

    private fun parseCapabilities(caps: NetworkCapabilities): NetworkStatus {
        val hasInternet = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        val isWifi = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
        val isCellular = caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
        val isMetered = !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
        val label = when {
            !hasInternet -> "Offline"
            isWifi -> "Wi-Fi"
            isCellular -> "4G / 5G"
            else -> "Online"
        }
        return NetworkStatus(
            isConnected = hasInternet,
            isWifi = isWifi,
            isCellular = isCellular,
            isMetered = isMetered,
            transportLabel = label
        )
    }
}
