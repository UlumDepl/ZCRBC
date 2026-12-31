package com.pikoforge.vexel.core

/**
 * Tiga backend kerja eksplisit. Dasar tidak pernah menebak akses root/Shizuku,
 * Shizuku hanya dipakai saat mode terpilih, dan Root memakai su langsung
 * dengan verifikasi uid=0 plus probe baca-tulis.
 */
enum class PrivilegeMode(val wireValue: String) {
    BASIC("basic"),
    SHIZUKU("shizuku"),
    ROOT("root");

    val displayName: String
        get() = when (this) {
            BASIC -> "Dasar"
            SHIZUKU -> "Shizuku"
            ROOT -> "Root"
        }
}
