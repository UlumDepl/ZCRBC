package com.pikoforge.vexel.daemon;

/**
 * Kontrak AIDL antara aplikasi dan VexelDaemonService (Shizuku UserService).
 * Semua operasi divalidasi ketat; nol perintah shell bebas.
 */
interface IVexelDaemonService {
    /** Mengambil telemetri cepat dari native engine dalam proses daemon. */
    String sampleTelemetryJson();

    /**
     * Daftar layer SurfaceFlinger yang cocok dengan [targetPackage].
     */
    String listSurfaceFlingerLayers(String targetPackage);

    /**
     * Ambil sampel FPS dari dumpsys SurfaceFlinger --latency <layerName>.
     * [layerName] divalidasi ketat tanpa metakarakter shell.
     */
    String sampleSurfaceFlingerLatency(String layerName);

    /** Aktifkan atau matikan SurfaceFlinger --timestats. */
    void setTimestatsEnabled(boolean enabled);

    /**
     * Eksekusi operasi terbatas yang dikenal oleh [commandKey] dengan [arg] tervalidasi.
     * Hanya kunci allowlist yang diterima (grant_usage_stats, set_game_mode, trim_cache).
     */
    String executeAllowedShell(String commandKey, String arg);

    /** Ambil UID server Shizuku (0 = root, 2000 = shell, -1 = tidak diketahui). */
    int getServerUid();

    /** Pembersih lifecycle Shizuku UserService (kode transaksi wajib 16777114). */
    void destroy() = 16777114;
}
