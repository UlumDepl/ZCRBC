package com.pikoforge.vexel.daemon;

/**
 * Kontrak AIDL antara aplikasi dan VexelDaemonService.
 * Semua operasi divalidasi ketat; nol perintah shell bebas.
 * Seluruh metode diberi ID transaksi eksplisit agar tidak tercampur.
 */
interface IVexelDaemonService {
    /** Mengambil telemetri cepat dari native engine dalam proses daemon. */
    String sampleTelemetryJson() = 0;

    /** Daftar layer SurfaceFlinger yang cocok dengan targetPackage. */
    String listSurfaceFlingerLayers(String targetPackage) = 1;

    /** Ambil sampel FPS dari dumpsys SurfaceFlinger --latency untuk layerName. */
    String sampleSurfaceFlingerLatency(String layerName) = 2;

    /** Aktifkan atau matikan SurfaceFlinger --timestats. */
    void setTimestatsEnabled(boolean enabled) = 3;

    /** Eksekusi operasi terbatas yang dikenal oleh commandKey dengan arg tervalidasi. */
    String executeAllowedShell(String commandKey, String arg) = 4;

    /** Ambil UID server Shizuku. */
    int getServerUid() = 5;

    /** Pembersih lifecycle Shizuku UserService dengan kode transaksi wajib 16777114. */
    void destroy() = 16777114;
}
