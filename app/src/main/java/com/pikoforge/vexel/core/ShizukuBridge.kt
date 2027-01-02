package com.pikoforge.vexel.core

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import android.os.RemoteException
import android.util.Log
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.pikoforge.vexel.BuildConfig
import com.pikoforge.vexel.core.logging.VexelLogManager
import com.pikoforge.vexel.daemon.IVexelDaemonService
import com.pikoforge.vexel.daemon.VexelDaemonService
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import rikka.shizuku.Shizuku
import rikka.shizuku.Shizuku.UserServiceArgs
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Status koneksi ke Shizuku UserService.
 */
sealed class ShizukuConnectionStatus {
    object Unknown : ShizukuConnectionStatus()
    object NotInstalled : ShizukuConnectionStatus()
    object NotEnabled : ShizukuConnectionStatus()
    object ShizukuPermissionDenied : ShizukuConnectionStatus()
    object Binding : ShizukuConnectionStatus()
    data class Connected(val serverUid: Int) : ShizukuConnectionStatus()
    data class Error(val message: String) : ShizukuConnectionStatus()
}

/**
 * Pembungkus lifecycle Shizuku 13.1.5: binding ke VexelDaemonService melalui
 * Shizuku.bindUserService (tidak memakai proses shell bebas).
 */
class ShizukuBridge(private val context: Context) {

    private var serviceArgs: UserServiceArgs? = null
    private var serviceConnection: ServiceConnection? = null
    @Volatile
    private var daemonService: IVexelDaemonService? = null
    @Volatile
    private var currentBinder: IBinder? = null
    private val statusListeners = CopyOnWriteArrayList<(ShizukuConnectionStatus) -> Unit>()
    private val pendingWaiters = CopyOnWriteArrayList<CompletableDeferred<IVexelDaemonService?>>()
    @Volatile
    private var isBound = false
    @Volatile
    private var isBinding = false

    private val deathRecipient = IBinder.DeathRecipient {
        Log.w(TAG, "Shizuku daemon binder died")
        currentBinder = null
        daemonService = null
        isBound = false
        isBinding = false
        completeWaiters(null)
        updateStatus(ShizukuConnectionStatus.NotEnabled)
    }

    private fun completeWaiters(svc: IVexelDaemonService?) {
        val snapshot = pendingWaiters.toList()
        pendingWaiters.clear()
        snapshot.forEach { it.complete(svc) }
    }

    private val permissionListener =
        Shizuku.OnRequestPermissionResultListener { _, grantResult ->
            if (grantResult == PackageManager.PERMISSION_GRANTED) {
                refreshStatus()
                bindDaemon(version = BuildConfig.VERSION_CODE)
            } else {
                updateStatus(ShizukuConnectionStatus.ShizukuPermissionDenied)
            }
        }

    var connectionStatus: ShizukuConnectionStatus = ShizukuConnectionStatus.Unknown
        private set

    init {
        try {
            Shizuku.addRequestPermissionResultListener(permissionListener)
        } catch (e: Exception) {
            Log.w(TAG, "Unable to register Shizuku permission listener", e)
        }
    }

    fun setStatusCallback(callback: (ShizukuConnectionStatus) -> Unit) {
        statusListeners.add(callback)
        callback(connectionStatus)
    }

    private fun updateStatus(status: ShizukuConnectionStatus) {
        val changed = connectionStatus != status
        connectionStatus = status
        if (!changed) return
        VexelLogManager.event(TAG, "Shizuku status: ${status::class.java.simpleName}")
        statusListeners.forEach { it(status) }
    }

    /** Memeriksa ketersediaan binder Shizuku dan status izin aplikasi. */
    fun refreshStatus() {
        val binderAlive = try {
            Shizuku.pingBinder()
        } catch (e: Exception) {
            Log.w(TAG, "Shizuku.pingBinder failed", e)
            false
        }
        if (!binderAlive) {
            updateStatus(ShizukuConnectionStatus.NotEnabled)
            return
        }
        val granted = try {
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        } catch (e: Exception) {
            Log.w(TAG, "Shizuku.checkSelfPermission failed", e)
            false
        }
        if (!granted) {
            updateStatus(ShizukuConnectionStatus.ShizukuPermissionDenied)
            return
        }
        if (isDaemonBound()) {
            val uid = readRemoteUid()
            updateStatus(ShizukuConnectionStatus.Connected(uid))
        } else {
            val uid = getVerifiedServerUidOrNull()
            if (uid != null) {
                bindDaemon(version = BuildConfig.VERSION_CODE)
                updateStatus(ShizukuConnectionStatus.Connected(uid))
            } else {
                updateStatus(ShizukuConnectionStatus.NotEnabled)
            }
        }
    }

    /** Meminta izin Shizuku (satu ketuk). */
    fun requestPermission(requestCode: Int = REQUEST_CODE_SHIZUKU) {
        try {
            if (!Shizuku.pingBinder()) {
                updateStatus(ShizukuConnectionStatus.NotEnabled)
                return
            }
            if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
                refreshStatus()
                bindDaemon(version = BuildConfig.VERSION_CODE)
                return
            }
            Shizuku.requestPermission(requestCode)
        } catch (e: Exception) {
            updateStatus(ShizukuConnectionStatus.Error(e.message ?: "permission_request_failed"))
        }
    }

    /** Bind ke VexelDaemonService via Shizuku UserService dengan DeathRecipient & auto-rebind. */
    fun bindDaemon(
        tag: String = DAEMON_TAG,
        version: Int,
        processNameSuffix: String = DAEMON_PROCESS_SUFFIX,
        daemon: Boolean = false
    ) {
        if (isDaemonBound()) return
        if (isBinding) return

        val component = ComponentName(context.packageName, VexelDaemonService::class.java.name)
        val args = UserServiceArgs(component)
            .tag(tag)
            .version(version)
            .processNameSuffix(processNameSuffix)
            .debuggable(BuildConfig.DEBUG)
            .daemon(daemon)

        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, binder: IBinder?) {
                isBinding = false
                if (binder == null || !binder.pingBinder()) {
                    completeWaiters(null)
                    updateStatus(ShizukuConnectionStatus.Error("invalid_binder"))
                    return
                }
                try {
                    currentBinder?.unlinkToDeath(deathRecipient, 0)
                } catch (_: Exception) {
                    // Ignore stale binder unlink
                }
                try {
                    binder.linkToDeath(deathRecipient, 0)
                } catch (e: Exception) {
                    Log.w(TAG, "Unable to linkToDeath on daemon binder", e)
                }
                currentBinder = binder
                val svc = IVexelDaemonService.Stub.asInterface(binder)
                daemonService = svc
                isBound = true
                completeWaiters(svc)
                val remoteUid = readRemoteUid()
                updateStatus(ShizukuConnectionStatus.Connected(remoteUid))
            }

            override fun onServiceDisconnected(name: ComponentName) {
                isBinding = false
                try {
                    currentBinder?.unlinkToDeath(deathRecipient, 0)
                } catch (_: Exception) {
                    // Ignore stale binder unlink
                }
                currentBinder = null
                daemonService = null
                isBound = false
                completeWaiters(null)
                updateStatus(ShizukuConnectionStatus.NotEnabled)
            }
        }

        serviceArgs = args
        serviceConnection = connection
        isBinding = true
        try {
            val existingVersion = Shizuku.peekUserService(args, connection)
            Log.d(TAG, "peekUserService returned $existingVersion")
            Shizuku.bindUserService(args, connection)
            updateStatus(ShizukuConnectionStatus.Binding)
        } catch (e: Exception) {
            isBinding = false
            completeWaiters(null)
            VexelLogManager.warn(TAG, "Shizuku bindUserService failed", e)
            updateStatus(ShizukuConnectionStatus.Error(e.message ?: "bind_failed"))
        }
    }

    /** Ensure VexelDaemonService is bound and alive, suspending without busy loops or sleep(). */
    suspend fun ensureDaemonBound(timeoutMs: Long = 3_000L): IVexelDaemonService? {
        daemonService?.let { svc ->
            if (isBound && svc.asBinder().isBinderAlive) return svc
        }
        val alive = try {
            Shizuku.pingBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        } catch (_: Exception) {
            false
        }
        if (!alive) return null

        val waiter = CompletableDeferred<IVexelDaemonService?>()
        pendingWaiters.add(waiter)
        bindDaemon(version = BuildConfig.VERSION_CODE)
        daemonService?.let { svc ->
            if (isBound && svc.asBinder().isBinderAlive) {
                pendingWaiters.remove(waiter)
                return svc
            }
        }
        val result = withTimeoutOrNull(timeoutMs) { waiter.await() }
        pendingWaiters.remove(waiter)
        return result ?: daemonService?.takeIf { isBound && it.asBinder().isBinderAlive }
    }

    private fun readRemoteUid(): Int {
        return try {
            daemonService?.serverUid ?: Shizuku.getUid()
        } catch (e: RemoteException) {
            Log.w(TAG, "Failed to read remote daemon serverUid", e)
            -1
        } catch (e: Exception) {
            Log.w(TAG, "Failed to read Shizuku uid", e)
            -1
        }
    }

    /** Unbind dari daemon Shizuku. */
    fun unbindDaemon(remove: Boolean = true) {
        try {
            currentBinder?.unlinkToDeath(deathRecipient, 0)
        } catch (_: Exception) {
            // Ignore
        }
        currentBinder = null
        val args = serviceArgs
        val conn = serviceConnection
        if (args != null && conn != null) {
            try {
                Shizuku.unbindUserService(args, conn, remove)
            } catch (e: Exception) {
                Log.w(TAG, "unbindUserService failed", e)
            }
        }
        daemonService = null
        serviceConnection = null
        serviceArgs = null
        isBound = false
        isBinding = false
        completeWaiters(null)
        updateStatus(ShizukuConnectionStatus.NotEnabled)
    }

    /** Perintah destroy pada daemon (tutup FD pool + akhiri proses). */
    fun destroyDaemon() {
        try {
            daemonService?.destroy()
        } catch (e: RemoteException) {
            Log.d(TAG, "Daemon terminated during destroy: ${e.message}")
        } finally {
            unbindDaemon(remove = true)
        }
    }

    fun release() {
        try {
            Shizuku.removeRequestPermissionResultListener(permissionListener)
        } catch (e: Exception) {
            Log.w(TAG, "Unable to remove Shizuku permission listener", e)
        }
        unbindDaemon(remove = true)
        statusListeners.clear()
    }

    /** Ambil instance daemon service (null jika belum terbind). */
    fun getDaemonService(): IVexelDaemonService? = daemonService

    /** Apakah saat ini terbind ke daemon yang hidup. */
    fun isDaemonBound(): Boolean = isBound && daemonService?.asBinder()?.isBinderAlive == true

    /** Cek status langsung Shizuku binder + permission (tidak menunggu daemon bind selesai). */
    fun getVerifiedServerUidOrNull(): Int? {
        return try {
            if (!Shizuku.pingBinder()) return null
            if (Shizuku.checkSelfPermission() != android.content.pm.PackageManager.PERMISSION_GRANTED) return null
            daemonService?.serverUid ?: Shizuku.getUid()
        } catch (_: Exception) {
            null
        }
    }

    /** Jalankan perintah allowlist melalui daemon Shizuku jika terbind. */
    fun runAllowedDaemonCommand(commandKey: String, arg: String = "ok"): String? {
        return try {
            val svc = daemonService?.takeIf { isBound && it.asBinder().isBinderAlive } ?: return null
            svc.executeAllowedShell(commandKey, arg)
        } catch (e: Exception) {
            Log.w(TAG, "runAllowedDaemonCommand($commandKey) failed", e)
            null
        }
    }

    /** Ensure daemon is bound, then run an allowlisted daemon command. */
    suspend fun runAllowedDaemonCommandSuspend(
        commandKey: String,
        arg: String = "ok",
        timeoutMs: Long = 3_000L
    ): String? {
        val svc = ensureDaemonBound(timeoutMs) ?: return null
        return try {
            svc.executeAllowedShell(commandKey, arg)
        } catch (e: Exception) {
            Log.w(TAG, "runAllowedDaemonCommandSuspend($commandKey) failed", e)
            null
        }
    }

    companion object {
        private const val TAG = "VexelShizukuBridge"
        const val DAEMON_TAG = "vexel_daemon"
        const val DAEMON_PROCESS_SUFFIX = "daemon"
        const val REQUEST_CODE_SHIZUKU = 1001
    }
}

/**
 * Observasi lifecycle proses untuk mengontrol jeda polling telemetri.
 */
class ScreenLifecycleObserver(
    private val onScreenOff: () -> Unit,
    private val onScreenOn: () -> Unit
) : DefaultLifecycleObserver {

    override fun onStop(owner: LifecycleOwner) {
        onScreenOff.invoke()
    }

    override fun onStart(owner: LifecycleOwner) {
        onScreenOn.invoke()
    }

    companion object {
        fun attach(onScreenOff: () -> Unit, onScreenOn: () -> Unit) {
            ProcessLifecycleOwner.get().lifecycle.addObserver(
                ScreenLifecycleObserver(onScreenOff, onScreenOn)
            )
        }
    }
}
