package com.pikoforge.vexel.ui.monitor

import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pikoforge.vexel.core.capability.CapabilityRepository
import com.pikoforge.vexel.core.memory.MemoryOverviewSnapshot
import com.pikoforge.vexel.core.memory.MemoryTuningController
import com.pikoforge.vexel.core.power.PowerStatsStore
import com.pikoforge.vexel.core.telemetry.AvailabilityStatus
import com.pikoforge.vexel.core.telemetry.BatterySnapshot
import com.pikoforge.vexel.core.telemetry.CpuDetailSnapshot
import com.pikoforge.vexel.core.telemetry.DeviceIdentitySnapshot
import com.pikoforge.vexel.core.telemetry.FloatRingBuffer
import com.pikoforge.vexel.core.telemetry.GpuDisplaySnapshot
import com.pikoforge.vexel.core.telemetry.NetworkMonitor
import com.pikoforge.vexel.core.telemetry.StorageSnapshot
import com.pikoforge.vexel.core.telemetry.TelemetryRepository
import com.pikoforge.vexel.core.telemetry.ThermalOverviewSnapshot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Pemilik tunggal lifecycle polling untuk halaman Monitor.
 * - Tidak ada lock global: tiap domain (direct cepat, CPU/termal/memori, penyimpanan) berjalan independen.
 * - Menahan snapshot valid terakhir di StateFlow sehingga pindah tab tidak mengosongkan layar.
 * - Idempoten startPolling()/stopPolling() mengikuti ON_START / ON_STOP.
 */
class MonitorViewModel(
    private val telemetryRepository: TelemetryRepository,
    private val memoryTuningController: MemoryTuningController,
    private val networkMonitor: NetworkMonitor,
    private val capabilityRepository: CapabilityRepository,
    private val powerStatsStore: PowerStatsStore
) : ViewModel() {

    private val _cpuDetail = MutableStateFlow<CpuDetailSnapshot?>(null)
    val cpuDetail: StateFlow<CpuDetailSnapshot?> = _cpuDetail.asStateFlow()

    private val _cpuHistory = MutableStateFlow<List<Float>>(emptyList())
    val cpuHistory: StateFlow<List<Float>> = _cpuHistory.asStateFlow()

    private val _thermal = MutableStateFlow<ThermalOverviewSnapshot?>(null)
    val thermal: StateFlow<ThermalOverviewSnapshot?> = _thermal.asStateFlow()

    private val _gpuDisplay = MutableStateFlow<GpuDisplaySnapshot?>(null)
    val gpuDisplay: StateFlow<GpuDisplaySnapshot?> = _gpuDisplay.asStateFlow()

    private val _gpuHistory = MutableStateFlow<List<Float>>(emptyList())
    val gpuHistory: StateFlow<List<Float>> = _gpuHistory.asStateFlow()

    private val _battery = MutableStateFlow<BatterySnapshot?>(null)
    val battery: StateFlow<BatterySnapshot?> = _battery.asStateFlow()

    private val _memory = MutableStateFlow<MemoryOverviewSnapshot?>(null)
    val memory: StateFlow<MemoryOverviewSnapshot?> = _memory.asStateFlow()

    val storage: StateFlow<StorageSnapshot?> = telemetryRepository.storageFlow

    private val _deviceInfo = MutableStateFlow<DeviceIdentitySnapshot?>(null)
    val deviceInfo: StateFlow<DeviceIdentitySnapshot?> = _deviceInfo.asStateFlow()

    val networkState = networkMonitor.stateFlow
    val networkSamples = networkMonitor.samplesFlow

    private val cpuRing = FloatRingBuffer(48)
    private val gpuRing = FloatRingBuffer(48)
    private var emaCpuValue: Double? = null
    private var emaCpuNs: Long = 0L
    private var emaCpuFromStat: Boolean? = null

    private var directFastJob: Job? = null
    private var cpuJob: Job? = null
    private var thermalGpuJob: Job? = null
    private var memoryJob: Job? = null
    private var storageJob: Job? = null

    fun startPolling() {
        networkMonitor.start()

        // Jalur 1: direct cepat (<100ms, nol shell Root)
        directFastJob?.cancel()
        directFastJob = viewModelScope.launch(Dispatchers.IO) {
            while (true) {
                try {
                    val bat = telemetryRepository.sampleBattery()
                    _battery.value = bat
                    powerStatsStore.recordSample(bat)
                    _deviceInfo.value = telemetryRepository.sampleDeviceIdentity(_cpuDetail.value?.socName)
                    networkMonitor.sampleThroughput()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // Retain last snapshot
                }
                delay(1000L)
            }
        }

        // Jalur 2: CPU & /proc/stat independen
        cpuJob?.cancel()
        cpuJob = viewModelScope.launch(Dispatchers.IO) {
            while (true) {
                try {
                    val detail = telemetryRepository.sampleCpuDetail()
                    _cpuDetail.value = detail
                    val util = detail.totalUtilization.value
                    val isFromStat = detail.totalUtilization.status == AvailabilityStatus.OK
                    // Only compute frequency-scale fallback when /proc/stat is truly unavailable (NOT when awaiting delta #2)
                    val rawSample: Double? = when {
                        util != null -> util.coerceIn(0.0, 100.0)
                        isFromStat -> emaCpuValue // Keep smooth waveform while priming /proc/stat delta
                        else -> {
                            val ratios = detail.cores.filter { it.isOnline }.mapNotNull { c ->
                                val cur = c.currentFreqKhz
                                val max = c.maxFreqKhz
                                val min = c.minFreqKhz ?: 0L
                                if (cur != null && max != null && max > min) {
                                    (((cur - min).toDouble() / (max - min).toDouble()) * 100.0).coerceIn(0.0, 100.0)
                                } else null
                            }
                            if (ratios.isNotEmpty()) ratios.average() else emaCpuValue
                        }
                    }
                    if (rawSample != null) {
                        val nowNs = SystemClock.elapsedRealtimeNanos()
                        if (emaCpuValue == null || emaCpuNs <= 0L) {
                            emaCpuFromStat = isFromStat
                            emaCpuValue = rawSample
                        } else if (emaCpuFromStat != isFromStat && util != null) {
                            // Genuine mode transition only when new /proc/stat reading actually arrived
                            emaCpuFromStat = isFromStat
                            emaCpuValue = rawSample
                        } else {
                            val dtSec = ((nowNs - emaCpuNs) / 1_000_000_000.0).coerceIn(0.05, 5.0)
                            val alpha = (1.0 - kotlin.math.exp(-dtSec / 0.6)).coerceIn(0.05, 1.0)
                            emaCpuValue = emaCpuValue!! + alpha * (rawSample - emaCpuValue!!)
                        }
                        emaCpuNs = nowNs
                        cpuRing.push(emaCpuValue!!.toFloat().coerceIn(0f, 100f))
                        _cpuHistory.value = cpuRing.snapshot()
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // Retain last snapshot
                }
                delay(1000L)
            }
        }

        // Jalur 3: Termal & GPU/Display independen (2000ms healthy interval)
        thermalGpuJob?.cancel()
        thermalGpuJob = viewModelScope.launch(Dispatchers.IO) {
            while (true) {
                try {
                    _thermal.value = telemetryRepository.sampleThermal()
                    val g = telemetryRepository.sampleGpuDisplay()
                    _gpuDisplay.value = g
                    if (g.gpuLoadAvailable && g.gpuLoadPercent != null) {
                        gpuRing.push(g.gpuLoadPercent.toFloat().coerceIn(0f, 100f))
                        _gpuHistory.value = gpuRing.snapshot()
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // Retain last snapshot
                }
                delay(2000L)
            }
        }

        // Jalur 4: Memori (RAM/ZRAM/Swap) independen (2500ms healthy interval)
        memoryJob?.cancel()
        memoryJob = viewModelScope.launch(Dispatchers.IO) {
            while (true) {
                try {
                    _memory.value = memoryTuningController.refreshNow()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // Retain last snapshot
                }
                delay(2500L)
            }
        }

        // Jalur 5: Penyimpanan lambat (30s) sesuai pola polling adaptif
        storageJob?.cancel()
        storageJob = viewModelScope.launch(Dispatchers.IO) {
            while (true) {
                try {
                    telemetryRepository.refreshStorageSnapshot()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // Retain last snapshot
                }
                delay(30_000L)
            }
        }
    }

    fun stopPolling() {
        directFastJob?.cancel()
        cpuJob?.cancel()
        thermalGpuJob?.cancel()
        memoryJob?.cancel()
        storageJob?.cancel()
        networkMonitor.stop()
    }

    fun refreshStorageNow() {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                telemetryRepository.refreshStorageSnapshot()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Retain last snapshot
            }
        }
    }

    fun refreshMemoryNow() {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                _memory.value = memoryTuningController.refreshNow()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Retain last snapshot
            }
        }
    }

    fun recheckCapabilities() {
        capabilityRepository.refresh()
    }

    override fun onCleared() {
        stopPolling()
        super.onCleared()
    }
}
