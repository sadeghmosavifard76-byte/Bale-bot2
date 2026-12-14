package com.example.service

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import android.util.Log
import com.example.BuildConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

private const val TAG = "NetworkConnectivityMon"

/**
 * Monitors real device internet availability via Android [ConnectivityManager.NetworkCallback]
 * so [BalePollingService] stays alive during network drops, avoids battery-draining tight loops,
 * and resumes immediately when connectivity returns.
 */
class NetworkConnectivityMonitor(
    context: Context
) {
    private val connectivityManager =
        context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager

    private val _isOnline = MutableStateFlow(checkCurrentlyOnline())
    val isOnline: StateFlow<Boolean> = _isOnline.asStateFlow()

    private var registeredCallback: ConnectivityManager.NetworkCallback? = null

    fun start() {
        val cm = connectivityManager ?: return
        if (registeredCallback != null) return
        _isOnline.value = checkCurrentlyOnline()

        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                _isOnline.value = checkCurrentlyOnline() || true
            }

            override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                val hasInternet = networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                val validated = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                } else {
                    true
                }
                _isOnline.value = hasInternet && validated
            }

            override fun onLost(network: Network) {
                _isOnline.value = checkCurrentlyOnline()
            }

            override fun onUnavailable() {
                _isOnline.value = false
            }
        }

        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                cm.registerDefaultNetworkCallback(callback)
                registeredCallback = callback
            }
        }.onFailure { err ->
            if (BuildConfig.DEBUG) Log.w(TAG, "Failed to register network callback: ${err.message}")
        }
    }

    fun stop() {
        val cm = connectivityManager ?: return
        val cb = registeredCallback ?: return
        registeredCallback = null
        runCatching { cm.unregisterNetworkCallback(cb) }
    }

    fun refreshNow(): Boolean {
        val online = checkCurrentlyOnline()
        _isOnline.value = online
        return online
    }

    /**
     * Suspends cleanly until internet connectivity is reported available again.
     */
    suspend fun awaitOnline() {
        if (refreshNow()) return
        _isOnline.first { it }
    }

    /**
     * Waits up to [delayMs] for reconnect backoff, returning early if the device transitions
     * from offline back to online so recovery starts immediately.
     */
    suspend fun awaitReconnectDelayOrNetworkReturn(delayMs: Long) {
        if (delayMs <= 0L) return
        val wasOffline = !refreshNow()
        if (wasOffline) {
            withTimeoutOrNull(delayMs) {
                _isOnline.first { it }
            }
        } else {
            kotlinx.coroutines.delay(delayMs)
        }
    }

    private fun checkCurrentlyOnline(): Boolean {
        val cm = connectivityManager ?: return true
        return runCatching {
            val active = cm.activeNetwork ?: return@runCatching false
            val caps = cm.getNetworkCapabilities(active) ?: return@runCatching false
            val hasInternet = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            val validated = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) ||
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ||
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
            } else {
                true
            }
            hasInternet && validated
        }.getOrDefault(true)
    }

    companion object {
        const val DEFAULT_BASE_BACKOFF_MS = 2_000L
        const val DEFAULT_MAX_BACKOFF_MS = 60_000L

        /**
         * Exponential reconnect backoff: 2s -> 4s -> 8s -> 16s -> 32s -> 60s (capped).
         */
        fun computeReconnectBackoffMs(
            consecutiveFailures: Int,
            baseMs: Long = DEFAULT_BASE_BACKOFF_MS,
            maxMs: Long = DEFAULT_MAX_BACKOFF_MS
        ): Long {
            if (consecutiveFailures <= 0) return 0L
            val shift = (consecutiveFailures - 1).coerceIn(0, 10)
            val computed = baseMs * (1L shl shift)
            return computed.coerceIn(baseMs, maxMs)
        }
    }
}
