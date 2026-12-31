#ifndef VEXEL_CORE_SYSFS_READER_HPP
#define VEXEL_CORE_SYSFS_READER_HPP

#include <cstdint>
#include <string>
#include <vector>

#include "core/proc_stat_reader.hpp"
#include "core/thermal_reader.hpp"
#include "utils/file_fd.hpp"

namespace vexel::core {

// Informasi satu cluster CPU.
struct CpuClusterInfo {
    std::vector<int> cpus;
    std::string governor;
    std::vector<std::string> available_governors;
    int64_t cur_freq_khz = 0;
    int64_t min_freq_khz = 0;
    int64_t max_freq_khz = 0;
    std::vector<int64_t> available_freqs_khz;
};

// Informasi GPU multi-vendor.
struct GpuInfo {
    bool detected = false;
    std::string device;
    std::string source;  // kgsl, ged_hal, mali0, exynos_gpu, devfreq, gpufreqv2, gpufreq, none
    double busy_percent = 0.0;
    double clock_mhz = 0.0;
    utils::ReadStatus util_status = utils::ReadStatus::IO_ERROR;
    utils::ReadStatus freq_status = utils::ReadStatus::IO_ERROR;
};

// Informasi baterai/daya.
struct BatteryInfo {
    int64_t voltage_uv = 0;
    int64_t current_ua = 0;
    int64_t power_mw = 0;
    int64_t capacity_percent = 0;
    int64_t temp_tenths_c = 0;
    std::string status;
    utils::ReadStatus status_read = utils::ReadStatus::IO_ERROR;
};

// Informasi I/O scheduler.
struct IoSchedulerInfo {
    std::string device;
    std::string current_scheduler;
    std::vector<std::string> available_schedulers;
};

// Hasil probing GPU multi-vendor.
struct GpuProbeResult {
    bool detected = false;
    std::string device;
    std::string source;
    double busy_percent = 0.0;
    double clock_mhz = 0.0;
    utils::ReadStatus util_status = utils::ReadStatus::IO_ERROR;
    utils::ReadStatus freq_status = utils::ReadStatus::IO_ERROR;
};

// Hasil fast telemetry & snapshot sistem.
struct FastTelemetry {
    int64_t timestamp_ms = 0;
    std::string kernel_release;
    double load_avg_1min = 0.0;
    double load_avg_5min = 0.0;
    double load_avg_15min = 0.0;
    CpuLoadInfo cpu_load;
    std::vector<CpuClusterInfo> cpu_clusters;
    GpuInfo gpu;
    BatteryInfo battery;
    std::vector<ThermalInfo> thermal_zones;
    std::vector<ThermalZoneInfo> thermal_raw_zones;
    std::vector<IoSchedulerInfo> io_schedulers;
    int64_t mem_total_kb = 0;
    int64_t mem_available_kb = 0;
    int64_t mem_used_kb = 0;
    int64_t swap_total_kb = 0;
    int64_t swap_free_kb = 0;
    utils::ReadStatus cpu_load_status = utils::ReadStatus::IO_ERROR;
    utils::ReadStatus thermal_status = utils::ReadStatus::IO_ERROR;
};

// Baca node tunggal sebagai string.
std::string ReadNodeValue(const std::string& path);

// Baca CPU cluster dari /sys/devices/system/cpu/cpu*/cpufreq/.
std::vector<CpuClusterInfo> DiscoverCpuClusters();

// Baca I/O scheduler dari /sys/block/*/queue/scheduler.
std::vector<IoSchedulerInfo> DiscoverIoSchedulers();

// Probing GPU lintas vendor.
GpuProbeResult ProbeGpu(utils::PersistentFdPool& fd_pool);

// Baca informasi baterai.
BatteryInfo ReadBatteryInfo();

// Kumpulkan satu sampel telemetri cepat lengkap.
FastTelemetry ProbeFastTelemetry(utils::PersistentFdPool& fd_pool);

// Tutup semua FD pool.
void CloseFdPool(utils::PersistentFdPool& fd_pool);

}  // namespace vexel::core

#endif  // VEXEL_CORE_SYSFS_READER_HPP
