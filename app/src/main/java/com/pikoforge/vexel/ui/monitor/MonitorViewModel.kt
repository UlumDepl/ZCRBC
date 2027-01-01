package com.pikoforge.vexel.ui.monitor

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pikoforge.vexel.core.capability.CapabilityRepository
import com.pikoforge.vexel.core.memory.MemoryOverviewSnapshot
import com.pikoforge.vexel.core.memory.MemoryTuningController
import com.pikoforge.vexel.core.power.PowerStatsStore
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

    private val _storage = MutableStateFlow<StorageSnapshot?>(null)
    val storage: StateFlow<StorageSnapshot?> = _storage.asStateFlow()

    private val _deviceInfo = MutableStateFlow<DeviceIdentitySnapshot?>(null)
    val deviceInfo: StateFlow<DeviceIdentitySnapshot?> = _deviceInfo.asStateFlow()

    val networkState = networkMonitor.stateFlow
    val networkSamples = networkMonitor.samplesFlow

    private val cpuRing = FloatRingBuffer(48)
    private val gpuRing = FloatRingBuffer(48)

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
                    if (util != null) {
                        cpuRing.push(util.toFloat().coerceIn(0f, 100f))
                        _cpuHistory.value = cpuRing.snapshot()
                    } else {
                        // Track real scaled frequency average only for waveform history when /proc/stat blocked
                        val ratios = detail.cores.filter { it.isOnline }.mapNotNull { c ->
                            val cur = c.currentFreqKhz
                            val max = c.maxFreqKhz
                            val min = c.minFreqKhz ?: 0L
                            if (cur != null && max != null && max > min) {
                                (((cur - min).toFloat() / (max - min).toFloat()) * 100f).coerceIn(0f, 100f)
                            } else null
                        }
                        if (ratios.isNotEmpty()) {
                            cpuRing.push(ratios.average().toFloat())
                            _cpuHistory.value = cpuRing.snapshot()
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // Retain last snapshot
                }
                delay(1000L)
            }
        }

        // Jalur 3: Termal & GPU/Display independen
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
                delay(1200L)
            }
        }

        // Jalur 4: Memori (RAM/ZRAM/Swap) independen
        memoryJob?.cancel()
        memoryJob = viewModelScope.launch(Dispatchers.IO) {
            while (true) {
                try {
                    _memory.value = memoryTuningController.sample()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // Retain last snapshot
                }
                delay(1500L)
            }
        }

        // Jalur 5: Penyimpanan lambat (15s) agar tidak bergetar
        storageJob?.cancel()
        storageJob = viewModelScope.launch(Dispatchers.IO) {
            while (true) {
                try {
                    _storage.value = telemetryRepository.sampleStorageSnapshot()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // Retain last snapshot
                }
                delay(15_000L)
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
                _storage.value = telemetryRepository.sampleStorageSnapshot()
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
                _memory.value = memoryTuningController.sample()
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
