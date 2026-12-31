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
import com.pikoforge.vexel.core.detector.ForegroundDetector
import com.pikoforge.vexel.core.detector.GameSessionState
import com.pikoforge.vexel.core.detector.GameSessionStateMachine
import com.pikoforge.vexel.core.detector.InstalledAppsRepository
import com.pikoforge.vexel.data.AppProfileStore
import com.pikoforge.vexel.data.BaselineSnapshotStore
import com.pikoforge.vexel.data.GameSessionStore
import com.pikoforge.vexel.data.GameSessionTracker
import com.pikoforge.vexel.data.SettingsStore

/** Main application class. Inisialisasi libsu, Shizuku, telemetri, dan deteksi game. */
class VexelApplication : Application() {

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

    override fun onCreate() {
        super.onCreate()
        instance = this

        settings = SettingsStore(this)
        rootShell = RootShell(verbose = BuildConfig.DEBUG)
        nativeEngine = NativeEngine()
        shizukuBridge = ShizukuBridge(this)
        privilegeManager = PrivilegeManager(
            context = this,
            rootShell = rootShell,
            shizukuBridge = shizukuBridge
        )
        PrivilegeManager.init(this, rootShell, shizukuBridge)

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
                    telemetryCoordinator.setGameInForeground(true)
                    gameSessionTracker.maybeStartSession(transition.packageName, settings.getActivePreset())
                } else if (transition?.to == GameSessionState.RESTORING) {
                    telemetryCoordinator.setGameInForeground(false)
                    gameSessionTracker.endCurrentSession()
                    tweakEngine.restoreDefaults()
                    stateMachine.restoreComplete()
                }
            }
        )

        gameSessionTracker = GameSessionTracker(
            context = this,
            store = gameSessionStore,
            nativeEngine = nativeEngine,
            privilegeManager = privilegeManager,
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
        telemetryCoordinator.start(settings.getPollingInterval() * 1000L)

        if (settings.isMonitoringEnabled()) {
            foregroundDetector.start()
        }
        installedAppsRepository.loadApps()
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
        foregroundDetector.release()
        gameSessionTracker.release()
        telemetryCoordinator.shutdown()
        shizukuBridge.release()
        installedAppsRepository.release()
        tweakEngine.release()
    }

    companion object {
        private const val TAG = "VexelApplication"

        @JvmStatic
        lateinit var instance: VexelApplication
            private set
    }
}
