package com.pikoforge.vexel.data

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Ringkasan snapshot nilai baseline sebelum modifikasi tweak pertama.
 */
@Serializable
data class BaselineSnapshot(
    val packageName: String = "",
    val nodeValues: Map<String, String> = emptyMap(),
    val snapshotMillis: Long = 0L,
    val preset: String = ""
)

/**
 * Penyimpanan snapshot baseline untuk rollback aman saat restore.
 */
class BaselineSnapshotStore(private val snapshotFile: File) {

    constructor(context: Context) : this(File(context.filesDir, FILE_NAME))

    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }

    /** Muat snapshot baseline yang tersimpan. */
    fun loadSnapshot(): BaselineSnapshot? {
        if (!snapshotFile.exists()) {
            return null
        }
        return try {
            val content = snapshotFile.readText()
            json.decodeFromString<BaselineSnapshot>(content)
        } catch (e: Exception) {
            System.err.println("BaselineSnapshotStore.loadSnapshot failed: ${e.message}")
            null
        }
    }

    /** Simpan snapshot baseline sebelum modifikasi pertama. */
    fun saveSnapshot(snapshot: BaselineSnapshot) {
        try {
            snapshotFile.parentFile?.mkdirs()
            snapshotFile.writeText(json.encodeToString(snapshot))
        } catch (e: Exception) {
            System.err.println("BaselineSnapshotStore.saveSnapshot failed: ${e.message}")
        }
    }

    /** Hapus snapshot. */
    fun clearSnapshot() {
        snapshotFile.delete()
    }

    /** Apakah snapshot sudah tersimpan. */
    fun hasSnapshot(): Boolean = snapshotFile.exists()

    companion object {
        const val FILE_NAME = "baseline_snapshot.json"
    }
}
