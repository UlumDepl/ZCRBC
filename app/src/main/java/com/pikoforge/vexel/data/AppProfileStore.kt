package com.pikoforge.vexel.data

import android.content.Context
import com.pikoforge.vexel.core.TweakPreset
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * Helper penulisan file atomik pure Java tanpa dependensi framework Android.
 */
internal fun writeFileAtomically(target: File, content: String) {
    val parent = target.parentFile
    if (parent != null && !parent.exists()) {
        parent.mkdirs()
    }
    val tmp = File(parent ?: File("."), "${target.name}.tmp")
    FileOutputStream(tmp).use { fos ->
        fos.write(content.toByteArray(Charsets.UTF_8))
        fos.flush()
        try {
            fos.fd.sync()
        } catch (e: Exception) {
            System.err.println("writeFileAtomically sync skipped: ${e.message}")
        }
    }
    try {
        Files.move(
            tmp.toPath(),
            target.toPath(),
            StandardCopyOption.REPLACE_EXISTING,
            StandardCopyOption.ATOMIC_MOVE
        )
    } catch (e: AtomicMoveNotSupportedException) {
        System.err.println("Atomic move unsupported, falling back: ${e.message}")
        Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
    } catch (e: Exception) {
        if (!tmp.renameTo(target)) {
            tmp.delete()
            throw e
        }
    }
}

/**
 * Profil game yang dapat di-override pengguna.
 */
@Serializable
data class AppProfile(
    val packageName: String,
    val overrideStatus: OverrideStatus = OverrideStatus.AUTO_DETECTED,
    val preset: String = TweakPreset.Balanced.name,
    val autoTweak: Boolean = false,
    val autoMonitor: Boolean = false,
    val lastUpdatedMillis: Long = System.currentTimeMillis()
)

/**
 * Status override aplikasi.
 */
@Serializable
enum class OverrideStatus {
    AUTO_DETECTED,
    USER_ADDED,
    USER_EXCLUDED,
}

/**
 * Penyimpanan profil game dalam format JSON dengan penulisan atomik.
 * Menyediakan konstruktor berbasis [File] agar unit test JVM tidak membutuhkan Context.
 */
class AppProfileStore(private val profilesFile: File) {

    constructor(context: Context) : this(File(context.filesDir, FILE_NAME))

    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }

    /** Muat semua profil. */
    fun loadProfiles(): Map<String, AppProfile> {
        if (!profilesFile.exists()) {
            return emptyMap()
        }
        return try {
            val content = profilesFile.readText()
            json.decodeFromString<Map<String, AppProfile>>(content)
        } catch (e: Exception) {
            System.err.println("AppProfileStore.loadProfiles failed: ${e.message}")
            emptyMap()
        }
    }

    /** Simpan satu profil secara atomik. */
    fun saveProfile(profile: AppProfile) {
        val updated = loadProfiles() + (profile.packageName to profile)
        try {
            writeFileAtomically(profilesFile, json.encodeToString(updated))
        } catch (e: Exception) {
            System.err.println("AppProfileStore.saveProfile failed: ${e.message}")
        }
    }

    /** Hapus profil secara atomik. */
    fun removeProfile(packageName: String) {
        val mutable = loadProfiles().toMutableMap()
        if (mutable.remove(packageName) == null) return
        try {
            writeFileAtomically(profilesFile, json.encodeToString(mutable))
        } catch (e: Exception) {
            System.err.println("AppProfileStore.removeProfile failed: ${e.message}")
        }
    }

    /** Hapus semua profil. */
    fun clearAll() {
        profilesFile.delete()
    }

    companion object {
        const val FILE_NAME = "game_profiles.json"
    }
}
