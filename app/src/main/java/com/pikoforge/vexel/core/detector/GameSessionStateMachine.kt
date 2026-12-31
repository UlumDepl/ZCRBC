package com.pikoforge.vexel.core.detector

import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * Status mesin sesi game.
 */
enum class GameSessionState {
    IDLE,           // Tidak ada game di foreground
    DEBOUNCING,     // Game masuk foreground, menunggu konfirmasi debounce
    ACTIVE,         // Game terkonfirmasi, tweak diterapkan
    GRACE,          // Game keluar foreground, menunggu grace sebelum restore
    RESTORING,      // Memulihkan nilai baseline
}

/**
 * Hasil transisi state machine.
 */
data class GameSessionTransition(
    val from: GameSessionState,
    val to: GameSessionState,
    val packageName: String?,
    val timestampMillis: Long
)

/**
 * Mesin status sesi game dengan hysteresis deterministik.
 * Mendukung injeksi clock [nowMs] agar pengujian JVM tidak memakai Thread.sleep.
 */
class GameSessionStateMachine(
    private val debounceMillis: Long = 300L,
    private val graceMillis: Long = 2000L,
    private val nowMs: () -> Long = { System.currentTimeMillis() }
) {

    private val lock = ReentrantLock()
    private var currentState: GameSessionState = GameSessionState.IDLE
    private var currentPackage: String? = null
    private var stateEntryTime: Long = nowMs()
    private val transitions = mutableListOf<GameSessionTransition>()

    /** Status saat ini. */
    fun getState(): GameSessionState = lock.withLock { currentState }

    /** Paket game saat ini. */
    fun getCurrentPackage(): String? = lock.withLock { currentPackage }

    /** Waktu entri status saat ini. */
    fun getStateEntryTime(): Long = lock.withLock { stateEntryTime }

    /** Semua transisi yang tercatat secara berurutan. */
    fun getTransitions(): List<GameSessionTransition> = lock.withLock { transitions.toList() }

    /**
     * Evaluasi transisi berbasis waktu untuk DEBOUNCING -> ACTIVE atau GRACE -> RESTORING.
     */
    fun tick(): GameSessionTransition? = lock.withLock {
        val now = nowMs()
        when (currentState) {
            GameSessionState.DEBOUNCING -> {
                if (currentPackage != null && now - stateEntryTime >= debounceMillis) {
                    transitionTo(GameSessionState.ACTIVE, currentPackage, now)
                } else {
                    null
                }
            }
            GameSessionState.GRACE -> {
                if (now - stateEntryTime >= graceMillis) {
                    transitionTo(GameSessionState.RESTORING, null, now)
                } else {
                    null
                }
            }
            else -> null
        }
    }

    /**
     * Panggil setiap kali ada perubahan paket foreground.
     * Mengembalikan transisi jika status berubah.
     */
    fun onForegroundPackageChanged(
        packageName: String?,
        isTransientSystem: Boolean
    ): GameSessionTransition? = lock.withLock {
        val now = nowMs()
        val effectiveTransient = isTransientSystem ||
            (packageName != null && isTransientSystem(packageName))

        if (packageName != null && effectiveTransient) {
            return@withLock when (currentState) {
                GameSessionState.ACTIVE -> transitionTo(GameSessionState.GRACE, currentPackage, now)
                else -> null
            }
        }

        when (currentState) {
            GameSessionState.IDLE -> {
                if (packageName != null) {
                    transitionTo(GameSessionState.DEBOUNCING, packageName, now)
                } else {
                    null
                }
            }
            GameSessionState.DEBOUNCING -> {
                when {
                    packageName == null -> transitionTo(GameSessionState.IDLE, null, now)
                    packageName != currentPackage -> transitionTo(GameSessionState.DEBOUNCING, packageName, now)
                    now - stateEntryTime >= debounceMillis -> transitionTo(GameSessionState.ACTIVE, packageName, now)
                    else -> null
                }
            }
            GameSessionState.ACTIVE -> {
                when {
                    packageName == null -> transitionTo(GameSessionState.GRACE, currentPackage, now)
                    packageName != currentPackage -> {
                        val prev = currentState
                        currentPackage = packageName
                        stateEntryTime = now
                        recordTransition(prev, currentState, packageName, now)
                    }
                    else -> null
                }
            }
            GameSessionState.GRACE -> {
                when {
                    packageName != null && packageName == currentPackage -> {
                        transitionTo(GameSessionState.ACTIVE, packageName, now)
                    }
                    now - stateEntryTime >= graceMillis -> {
                        transitionTo(GameSessionState.RESTORING, null, now)
                    }
                    else -> null
                }
            }
            GameSessionState.RESTORING -> {
                transitionTo(GameSessionState.IDLE, null, now)
            }
        }
    }

    /** Tandai selesai restore, kembali ke IDLE. */
    fun restoreComplete() {
        lock.withLock {
            transitionTo(GameSessionState.IDLE, null, nowMs())
        }
    }

    /** Paket yang dianggap transient sistem. */
    fun isTransientSystem(packageName: String): Boolean {
        return packageName.startsWith("com.android.systemui") ||
            packageName.startsWith("com.android.server") ||
            packageName == "com.android.settings" ||
            packageName.startsWith("com.android.packageinstaller") ||
            packageName == "com.pikoforge.vexel"
    }

    private fun transitionTo(
        newState: GameSessionState,
        pkg: String?,
        timestamp: Long
    ): GameSessionTransition {
        val from = currentState
        currentState = newState
        currentPackage = pkg
        stateEntryTime = timestamp
        return recordTransition(from, newState, pkg, timestamp)
    }

    private fun recordTransition(
        from: GameSessionState,
        to: GameSessionState,
        pkg: String?,
        timestamp: Long
    ): GameSessionTransition {
        val transition = GameSessionTransition(from, to, pkg, timestamp)
        transitions.add(transition)
        return transition
    }

    fun reset() {
        lock.withLock {
            currentState = GameSessionState.IDLE
            currentPackage = null
            stateEntryTime = nowMs()
            transitions.clear()
        }
    }
}
