package com.pikoforge.vexel

import android.app.Application
import android.os.RemoteException
import android.util.Log
import com.pikoforge.vexel.core.NativeEngine
import com.pikoforge.vexel.core.PrivilegeManager
import com.pikoforge.vexel.core.RootShell
import com.pikoforge.vexel.core.ShizukuBridge
import com.pikoforge.vexel.core.SurfaceFlingerParser
import com.pikoforge.vexel.core.TelemetryCoordinator
import com.pikoforge.vexel.core.TweakEngine
import com.pikoforge.vexel.core.TweakPreset
import com.pikoforge.vexel.core.capability.CapabilityRepository
import com.pikoforge.vexel.core.detector.ForegroundDetector
import com.pikoforge.vexel.core.detector.GameSessionState
import com.pikoforge.vexel.core.detector.GameSessionStateMachine
import com.pikoforge.vexel.core.detector.InstalledAppsRepository
import com.pikoforge.vexel.core.logging.VexelLogManager
import com.pikoforge.vexel.core.memory.MemoryTuningController
import com.pikoforge.vexel.core.power.PowerActionController
import com.pikoforge.vexel.core.power.PowerStatsStore
import com.pikoforge.vexel.core.profile.ProfilerConfigStore
import com.pikoforge.vexel.core.telemetry.NetworkMonitor
import com.pikoforge.vexel.core.telemetry.TelemetryRepository
import com.pikoforge.vexel.data.AppProfileStore
import com.pikoforge.vexel.data.BaselineSnapshotStore
import com.pikoforge.vexel.data.GameSessionStore
import com.pikoforge.vexel.data.GameSessionTracker
import com.pikoforge.vexel.data.SettingsStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** Main application class. Inisialisasi libsu, Shizuku, telemetri, dan deteksi game. */
class VexelApplication : Application() {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    lateinit var settings: SettingsStore
        private set

    lateinit var rootShell: RootShell
        private set

    lateinit var nativeEngine: NativeEngine
        private set

    lateinit var shizukuBridge: ShizukuBridge
        private set

    lateinit var privilegeManager: PrivilegeManager
        private set

    lateinit var appProfileStore: AppProfileStore
        private set

    lateinit var gameSessionStore: GameSessionStore
        private set

    lateinit var gameSessionTracker: GameSessionTracker
        private set

    lateinit var telemetryCoordinator: TelemetryCoordinator
        private set

    lateinit var baselineStore: BaselineSnapshotStore
        private set

    lateinit var stateMachine: GameSessionStateMachine
        private set

    lateinit var foregroundDetector: ForegroundDetector
        private set

    lateinit var installedAppsRepository: InstalledAppsRepository
        private set

    lateinit var tweakEngine: TweakEngine
        private set

    lateinit var capabilityRepository: CapabilityRepository
        private set

    lateinit var telemetryRepository: TelemetryRepository
        private set

    lateinit var powerActionController: PowerActionController
        private set

    lateinit var powerStatsStore: PowerStatsStore
        private set

    lateinit var memoryTuningController: MemoryTuningController
        private set

    lateinit var networkMonitor: NetworkMonitor
        private set

    lateinit var profilerConfigStore: ProfilerConfigStore
        private set

    override fun onCreate() {
        super.onCreate()
        instance = this
        // Pasang crash handler paling awal sebelum komponen apa pun dibuat.
        VexelLogManager.init(this)

        settings = SettingsStore(this)
        rootShell = RootShell(verbose = BuildConfig.DEBUG)
        nativeEngine = NativeEngine()
        shizukuBridge = ShizukuBridge(this)
        privilegeManager = PrivilegeManager.init(
            context = this,
            rootShell = rootShell,
            shizukuBridge = shizukuBridge,
            settings = settings
        )
        capabilityRepository = CapabilityRepository(
            rootShell = rootShell,
            shizukuBridge = shizukuBridge
        )
        VexelLogManager.bindProviders(
            debugEnabled = { settings.isDebugLogEnabled() },
            capabilities = { capabilityRepository.current },
            rootServiceStatus = {
                if (capabilityRepository.current.level == com.pikoforge.vexel.core.capability.CapabilityLevel.ROOT_READY) {
                    "Shell.cmd (uid=0)"
                } else if (shizukuBridge.isDaemonBound()) {
                    "Shizuku UserService"
                } else {
                    "Direct (Tanpa Root)"
                }
            },
            activeLanguageProvider = { settings.getLanguageMode().name },
            activeThemeProvider = { settings.getThemeMode().name }
        )
        VexelLogManager.event(TAG, "VexelApplication.onCreate selesai inisialisasi dasar")
        telemetryRepository = TelemetryRepository(
            context = this,
            rootShell = rootShell,
            shizukuBridge = shizukuBridge,
            capabilityRepository = capabilityRepository
        )
        powerActionController = PowerActionController(
            rootShell = rootShell,
            shizukuBridge = shizukuBridge,
            capabilityRepository = capabilityRepository
        )
        powerStatsStore = PowerStatsStore(
            context = this,
            capabilityRepository = capabilityRepository,
            rootShell = rootShell,
            shizukuBridge = shizukuBridge
        )
        memoryTuningController = MemoryTuningController(
            rootShell = rootShell,
            shizukuBridge = shizukuBridge,
            capabilityRepository = capabilityRepository
        )
        networkMonitor = NetworkMonitor(this)
        profilerConfigStore = ProfilerConfigStore(this)

        appProfileStore = AppProfileStore(this)
        gameSessionStore = GameSessionStore(this)
        baselineStore = BaselineSnapshotStore(this)

        stateMachine = GameSessionStateMachine(
            debounceMillis = settings.getDebounceMillis().toLong(),
            graceMillis = settings.getGraceMillis().toLong()
        )
        installedAppsRepository = InstalledAppsRepository(
            context = this,
            profileStore = appProfileStore
        )

        foregroundDetector = ForegroundDetector(
            context = this,
            onForegroundChanged = { packageName, isTransient ->
                val transition = stateMachine.onForegroundPackageChanged(packageName, isTransient)
                if (transition?.to == GameSessionState.ACTIVE && transition.packageName != null) {
                    handleGameSessionActive(transition.packageName)
                } else if (transition?.to == GameSessionState.RESTORING) {
                    handleGameSessionRestoring()
                }
            }
        )

        gameSessionTracker = GameSessionTracker(
            context = this,
            store = gameSessionStore,
            nativeEngine = nativeEngine,
            privilegeManager = privilegeManager,
            shizukuBridge = shizukuBridge,
            fpsCollector = { pkg, lastCursorNs ->
                collectSurfaceFlingerLatency(pkg, lastCursorNs)
            }
        )

        tweakEngine = TweakEngine(
            nativeEngine = nativeEngine,
            rootShell = rootShell,
            settings = settings,
            baselineStore = baselineStore,
            gameSessionStore = gameSessionStore,
            profileStore = appProfileStore,
            stateMachine = stateMachine
        )

        telemetryCoordinator = TelemetryCoordinator(
            context = this,
            shizukuBridge = shizukuBridge,
            nativeEngine = nativeEngine,
            privilegeManager = privilegeManager,
            gameSessionTracker = gameSessionTracker
        )
        com.pikoforge.vexel.service.VexelAccessibilityService.setOnPowerForegroundChanged { pkg ->
            powerStatsStore.onAccessibilityForegroundPackage(pkg)
        }

        if (settings.isMonitoringEnabled()) {
            telemetryCoordinator.start(settings.getPollingInterval() * 1000L)
            foregroundDetector.start()
        }
        installedAppsRepository.loadApps()
    }

    private fun handleGameSessionActive(packageName: String) {
        telemetryCoordinator.setGameInForeground(true)
        val fallbackPreset = settings.getActivePreset()
        gameSessionTracker.maybeStartSession(packageName, fallbackPreset)

        if (!settings.isAutoTweakGameEnabled()) {
            return
        }
        appScope.launch {
            try {
                val profile = appProfileStore.loadProfiles()[packageName]
                val shouldApply = profile?.autoTweak ?: true
                if (!shouldApply) {
                    return@launch
                }
                val targetPreset = profile?.preset?.let { TweakPreset.fromString(it) } ?: fallbackPreset
                val result = tweakEngine.applyPreset(targetPreset)
                Log.i(TAG, "Auto-tweak untuk $packageName selesai: $result")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Auto-tweak gagal untuk $packageName", e)
            }
        }
    }

    private fun handleGameSessionRestoring() {
        telemetryCoordinator.setGameInForeground(false)
        gameSessionTracker.endCurrentSession()
        appScope.launch {
            try {
                val result = tweakEngine.restoreDefaults()
                Log.i(TAG, "Restore baseline selesai: $result")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Restore baseline gagal", e)
            } finally {
                stateMachine.restoreComplete()
            }
        }
    }

    private fun collectSurfaceFlingerLatency(pkg: String, lastCursorNs: Long) = try {
        val daemon = shizukuBridge.getDaemonService()
        if (daemon == null) {
            null
        } else {
            val layerList = daemon.listSurfaceFlingerLayers(pkg)
            val topLayer = SurfaceFlingerParser.rankCandidateLayers(layerList, pkg).firstOrNull()
            if (topLayer == null) {
                null
            } else {
                val rawDump = daemon.sampleSurfaceFlingerLatency(topLayer)
                if (rawDump.startsWith("error=")) {
                    null
                } else {
                    SurfaceFlingerParser.parseLatencyBuffer(rawDump, lastCursorNs, topLayer)
                }
            }
        }
    } catch (e: RemoteException) {
        Log.w(TAG, "SurfaceFlinger latency collection failed", e)
        null
    }

    override fun onTerminate() {
        super.onTerminate()
        com.pikoforge.vexel.service.VexelAccessibilityService.setOnPowerForegroundChanged(null)
        foregroundDetector.release()
        gameSessionTracker.release()
        telemetryCoordinator.shutdown()
        shizukuBridge.release()
        privilegeManager.release()
        installedAppsRepository.release()
        tweakEngine.release()
        networkMonitor.stop()
        capabilityRepository.release()
        appScope.cancel()
    }

    fun isSettingsReady(): Boolean = ::settings.isInitialized

    companion object {
        private const val TAG = "VexelApplication"

        @JvmStatic
        lateinit var instance: VexelApplication
            private set
    }
}
