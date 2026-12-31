package com.pikoforge.vexel.data

import android.content.Context
import com.pikoforge.vexel.core.TweakPreset
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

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
    AUTO_DETECTED,   // Terdeteksi otomatis sebagai game
    USER_ADDED,      // Ditambahkan paksa oleh pengguna sebagai game
    USER_EXCLUDED,   // Dikeluarkan paksa oleh pengguna
}

/**
 * Penyimpanan profil game dalam format JSON.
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

    /** Simpan satu profil. */
    fun saveProfile(profile: AppProfile) {
        val updated = loadProfiles() + (profile.packageName to profile)
        try {
            profilesFile.parentFile?.mkdirs()
            profilesFile.writeText(json.encodeToString(updated))
        } catch (e: Exception) {
            System.err.println("AppProfileStore.saveProfile failed: ${e.message}")
        }
    }

    /** Hapus profil. */
    fun removeProfile(packageName: String) {
        val mutable = loadProfiles().toMutableMap()
        if (mutable.remove(packageName) == null) return
        try {
            profilesFile.parentFile?.mkdirs()
            profilesFile.writeText(json.encodeToString(mutable))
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
