package com.pikoforge.vexel.data

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
data class GameSessionSummary(
    val packageName: String = "",
    val durationSeconds: Int = 0,
    val presetName: String = "",
    val avgFps: Double = 0.0,
    val low1PercentFps: Double = 0.0,
    val avgPowerMw: Double = 0.0,
    val fpsPerWatt: Double = 0.0,
    val peakTempC: Double = 0.0,
    val endTimestampMillis: Long = 0L,
    val fpsMethod: String = "IDLE"
) {
    /** Delta pembanding terhadap sesi lain. */
    fun deltaVs(other: GameSessionSummary): SessionDelta {
        return SessionDelta(
            fpsDelta = avgFps - other.avgFps,
            low1PercentDelta = low1PercentFps - other.low1PercentFps,
            powerDeltaMw = avgPowerMw - other.avgPowerMw,
            fpsPerWattDelta = fpsPerWatt - other.fpsPerWatt
        )
    }
}

@Serializable
data class SessionDelta(
    val fpsDelta: Double = 0.0,
    val low1PercentDelta: Double = 0.0,
    val powerDeltaMw: Double = 0.0,
    val fpsPerWattDelta: Double = 0.0
)

/**
 * Penyimpanan ringkas sesi game dalam format JSON dengan batas 20 entri terbaru.
 */
class GameSessionStore(private val sessionsFile: File) {

    constructor(context: Context) : this(File(context.filesDir, FILE_NAME))

    private val json = Json { ignoreUnknownKeys = true }

    /** Muat semua sesi yang tersimpan urut terbaru dulu. */
    fun loadSessions(): List<GameSessionSummary> {
        if (!sessionsFile.exists()) {
            return emptyList()
        }
        return try {
            val content = sessionsFile.readText()
            json.decodeFromString<List<GameSessionSummary>>(content)
                .sortedByDescending { it.endTimestampMillis }
        } catch (e: Exception) {
            System.err.println("GameSessionStore.loadSessions failed: ${e.message}")
            emptyList()
        }
    }

    /** Simpan satu sesi, batasi maksimal 20 entri terbaru. */
    fun saveSession(session: GameSessionSummary) {
        val updated = (listOf(session) + loadSessions()).take(MAX_SESSIONS)
        try {
            sessionsFile.parentFile?.mkdirs()
            sessionsFile.writeText(json.encodeToString(updated))
        } catch (e: Exception) {
            System.err.println("GameSessionStore.saveSession failed: ${e.message}")
        }
    }

    /** Hapus semua sesi. */
    fun clearSessions() {
        sessionsFile.delete()
    }

    companion object {
        const val FILE_NAME = "game_sessions.json"
        const val MAX_SESSIONS = 20
    }
}
