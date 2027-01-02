package com.pikoforge.vexel.core.telemetry

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.TrafficStats
import android.net.wifi.WifiManager
import android.os.Build
import android.os.SystemClock
import android.telephony.TelephonyManager
import com.pikoforge.vexel.core.logging.VexelLogManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

data class LiveNetworkState(
    val connectionType: String = "Offline",
    val networkName: String? = null,
    val isConnected: Boolean = false,
    val rxBytesPerSec: Long = 0L,
    val txBytesPerSec: Long = 0L,
    val linkCapacityMbps: Int? = null,
    val signalDbm: Int? = null
)

/**
 * Monitor jaringan reaktif berbasis ConnectivityManager.NetworkCallback
 * dan delta TrafficStats / waktu monotonik SystemClock.elapsedRealtime()
 * (fallback /proc/net/dev mengabaikan interface lo).
 */
class NetworkMonitor(private val context: Context) {

    private val lock = ReentrantLock()
    private val _stateFlow = MutableStateFlow(LiveNetworkState())
    val stateFlow: StateFlow<LiveNetworkState> = _stateFlow.asStateFlow()

    val throughputBuffer = FloatRingBuffer(48)
    private val _samplesFlow = MutableStateFlow<List<Float>>(emptyList())
    val samplesFlow: StateFlow<List<Float>> = _samplesFlow.asStateFlow()

    private var registered = false
    private var prevRx = -1L
    private var prevTx = -1L
    private var prevMs = 0L
    private var lastTransport: String = ""

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            refreshMeta()
        }

        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
            updateFromCapabilities(caps)
        }

        override fun onLost(network: Network) {
            refreshMeta()
        }
    }

    fun start() {
        if (registered) return
        try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            cm.registerDefaultNetworkCallback(callback)
            registered = true
            VexelLogManager.event("NetworkMonitor", "NetworkCallback terdaftar")
        } catch (e: SecurityException) {
            VexelLogManager.warn("NetworkMonitor", "Izin akses jaringan dibatasi saat registerDefaultNetworkCallback", e)
        } catch (e: Exception) {
            VexelLogManager.warn("NetworkMonitor", "registerDefaultNetworkCallback gagal", e)
        }
        refreshMeta()
    }

    fun stop() {
        if (!registered) return
        try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            cm.unregisterNetworkCallback(callback)
        } catch (_: Exception) {
            // Already unregistered
        }
        registered = false
    }

    fun refreshMeta() {
        try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val network = cm.activeNetwork
            val caps = if (network != null) cm.getNetworkCapabilities(network) else null
            updateFromCapabilities(caps)
        } catch (_: SecurityException) {
            _stateFlow.value = _stateFlow.value.copy(connectionType = "Terbatas Izin", isConnected = false)
        } catch (_: Exception) {
            _stateFlow.value = _stateFlow.value.copy(connectionType = "Offline", isConnected = false)
        }
    }

    private fun updateFromCapabilities(caps: NetworkCapabilities?) {
        if (caps == null || !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
            _stateFlow.value = _stateFlow.value.copy(
                connectionType = "Offline",
                networkName = null,
                isConnected = false,
                linkCapacityMbps = null,
                signalDbm = null
            )
            return
        }
        val transport = when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Seluler"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
            else -> "Terhubung"
        }
        val capacityMbps = if (caps.linkDownstreamBandwidthKbps > 0) {
            caps.linkDownstreamBandwidthKbps / 1000
        } else {
            null
        }
        val signalDbm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val s = caps.signalStrength
            if (s != Int.MIN_VALUE && s != NetworkCapabilities.SIGNAL_STRENGTH_UNSPECIFIED) s else null
        } else {
            null
        }
        val name = resolveNetworkName(transport)

        lock.withLock {
            if (lastTransport != transport) {
                lastTransport = transport
                prevRx = -1L
                prevTx = -1L
                prevMs = 0L
                VexelLogManager.event("NetworkMonitor", "Transport aktif: $transport")
            }
        }

        _stateFlow.value = _stateFlow.value.copy(
            connectionType = transport,
            networkName = name,
            isConnected = true,
            linkCapacityMbps = capacityMbps,
            signalDbm = signalDbm
        )
    }

    private fun resolveNetworkName(transport: String): String? {
        return when (transport) {
            "Seluler" -> runCatching {
                val tm = context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
                tm?.networkOperatorName?.takeIf { it.isNotBlank() }
            }.getOrNull()
            "Wi-Fi" -> runCatching {
                val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                @Suppress("DEPRECATION")
                val ssid = wm?.connectionInfo?.ssid?.removeSurrounding("\"")
                if (!ssid.isNullOrBlank() && ssid != "<unknown ssid>") ssid else null
            }.getOrNull()
            else -> null
        }
    }

    /** Sample throughput delta in bytes/sec (called on Dispatchers.IO). */
    fun sampleThroughput() {
        val (rx, tx) = readTotalRxTxBytes()
        val nowMs = SystemClock.elapsedRealtime()
        val (rxRate, txRate) = lock.withLock {
            if (rx < 0L || tx < 0L) {
                return@withLock 0L to 0L
            }
            if (prevRx < 0L || prevTx < 0L || prevMs <= 0L) {
                prevRx = rx
                prevTx = tx
                prevMs = nowMs
                return@withLock 0L to 0L
            }
            val dtMs = nowMs - prevMs
            if (dtMs < 200L) {
                return@withLock _stateFlow.value.rxBytesPerSec to _stateFlow.value.txBytesPerSec
            }
            if (rx < prevRx || tx < prevTx) {
                // Reset counter on interface switch
                prevRx = rx
                prevTx = tx
                prevMs = nowMs
                return@withLock 0L to 0L
            }
            val dtSec = dtMs / 1000.0
            val drx = ((rx - prevRx) / dtSec).toLong().coerceAtLeast(0L)
            val dtx = ((tx - prevTx) / dtSec).toLong().coerceAtLeast(0L)
            prevRx = rx
            prevTx = tx
            prevMs = nowMs
            drx to dtx
        }

        _stateFlow.value = _stateFlow.value.copy(
            rxBytesPerSec = rxRate,
            txBytesPerSec = txRate
        )
        val totalKbPerSec = ((rxRate + txRate) / 1000f).coerceAtLeast(0f)
        throughputBuffer.push(totalKbPerSec)
        _samplesFlow.value = throughputBuffer.snapshot()
    }

    private fun readTotalRxTxBytes(): Pair<Long, Long> {
        val rx = TrafficStats.getTotalRxBytes()
        val tx = TrafficStats.getTotalTxBytes()
        if (rx != TrafficStats.UNSUPPORTED.toLong() && tx != TrafficStats.UNSUPPORTED.toLong() && rx >= 0L && tx >= 0L) {
            return rx to tx
        }
        // Fallback /proc/net/dev (abaikan interface lo)
        return try {
            var sumRx = 0L
            var sumTx = 0L
            File("/proc/net/dev").bufferedReader().useLines { lines ->
                lines.drop(2).forEach { line ->
                    val colon = line.indexOf(':')
                    if (colon <= 0) return@forEach
                    val iface = line.substring(0, colon).trim()
                    if (iface == "lo" || iface.startsWith("dummy")) return@forEach
                    val cols = line.substring(colon + 1).trim().split(Regex("\\s+"))
                    if (cols.size >= 9) {
                        sumRx += cols[0].toLongOrNull() ?: 0L
                        sumTx += cols[8].toLongOrNull() ?: 0L
                    }
                }
            }
            sumRx to sumTx
        } catch (_: Exception) {
            -1L to -1L
        }
    }
}
