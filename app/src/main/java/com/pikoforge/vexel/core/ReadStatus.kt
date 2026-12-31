package com.pikoforge.vexel.core

/**
 * Klasifikasi status baca node sysfs/proc yang selaras dengan C++ `ReadStatusToString()`.
 */
enum class ReadStatus(val wireValue: String) {
    OK("ok"),
    UNSUPPORTED("unsupported"),
    DENIED("denied"),
    IO_ERROR("io_error");

    companion object {
        fun fromWire(raw: String?): ReadStatus = when (raw?.trim()?.lowercase()) {
            "ok" -> OK
            "unsupported", "not_found" -> UNSUPPORTED
            "denied" -> DENIED
            else -> IO_ERROR
        }

        fun fromErrno(errno: Int): ReadStatus = when (errno) {
            2, 20 -> UNSUPPORTED  // ENOENT, ENOTDIR
            1, 13 -> DENIED       // EPERM, EACCES
            else -> IO_ERROR
        }
    }
}
