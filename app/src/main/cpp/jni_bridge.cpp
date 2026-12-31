#include "core/proc_stat_reader.hpp"
#include "core/sysfs_reader.hpp"
#include "core/thermal_reader.hpp"
#include "utils/file_fd.hpp"

#include <jni.h>
#include <mutex>
#include <string>

namespace {

std::mutex g_pool_mutex;
vexel::utils::PersistentFdPool* g_fd_pool = nullptr;

vexel::utils::PersistentFdPool& FdPool() {
    std::lock_guard<std::mutex> lock(g_pool_mutex);
    if (g_fd_pool == nullptr) {
        g_fd_pool = new vexel::utils::PersistentFdPool();
    }
    return *g_fd_pool;
}

// Sanitasi string ke byte UTF-8 aman untuk NewStringUTF tanpa abort CheckJNI.
std::string SanitizeForJniUtf8(const std::string& input) {
    std::string out;
    out.reserve(input.size());
    for (unsigned char c : input) {
        if (c == '\n' || c == '\r' || c == '\t' || (c >= 0x20 && c <= 0x7E)) {
            out.push_back(static_cast<char>(c));
        } else {
            out.push_back('?');
        }
    }
    return out;
}

jstring SafeNewStringUTF(JNIEnv* env, const std::string& raw) {
    std::string safe = SanitizeForJniUtf8(raw);
    return env->NewStringUTF(safe.c_str());
}

std::string JoinInts(const std::vector<int>& values) {
    std::string out;
    for (size_t i = 0; i < values.size(); ++i) {
        if (i > 0) out += ",";
        out += std::to_string(values[i]);
    }
    return out;
}

std::string JoinInt64s(const std::vector<int64_t>& values) {
    std::string out;
    for (size_t i = 0; i < values.size(); ++i) {
        if (i > 0) out += ",";
        out += std::to_string(values[i]);
    }
    return out;
}

std::string JoinDoubles(const std::vector<double>& values) {
    std::string out;
    for (size_t i = 0; i < values.size(); ++i) {
        if (i > 0) out += ",";
        out += std::to_string(values[i]);
    }
    return out;
}

std::string JoinStrings(const std::vector<std::string>& values) {
    std::string out;
    for (size_t i = 0; i < values.size(); ++i) {
        if (i > 0) out += ",";
        out += values[i];
    }
    return out;
}

std::string SerializeClusters(const std::vector<vexel::core::CpuClusterInfo>& clusters) {
    std::string out;
    out += "cluster_count=" + std::to_string(clusters.size()) + "\n";
    for (size_t i = 0; i < clusters.size(); ++i) {
        const auto& c = clusters[i];
        std::string prefix = "cluster_" + std::to_string(i) + "_";
        out += prefix + "governor=" + c.governor + "\n";
        out += prefix + "cur_freq_khz=" + std::to_string(c.cur_freq_khz) + "\n";
        out += prefix + "min_freq_khz=" + std::to_string(c.min_freq_khz) + "\n";
        out += prefix + "max_freq_khz=" + std::to_string(c.max_freq_khz) + "\n";
        out += prefix + "cpus=" + JoinInts(c.cpus) + "\n";
        out += prefix + "available_governors=" + JoinStrings(c.available_governors) + "\n";
        out += prefix + "available_freqs_khz=" + JoinInt64s(c.available_freqs_khz) + "\n";
    }
    return out;
}

std::string SerializeRawThermalZones(const std::vector<vexel::core::ThermalZoneInfo>& zones) {
    std::string out;
    out += "zone_count=" + std::to_string(zones.size()) + "\n";
    for (size_t i = 0; i < zones.size(); ++i) {
        const auto& z = zones[i];
        std::string prefix = "zone_" + std::to_string(i) + "_";
        out += prefix + "id=" + std::to_string(z.id) + "\n";
        out += prefix + "type=" + z.type + "\n";
        out += prefix + "temp_millic=" + std::to_string(z.temp_millic) + "\n";
        out += prefix + "has_temp=" + std::string(z.has_temp ? "1" : "0") + "\n";
    }
    return out;
}

std::string SerializeIoSchedulers(const std::vector<vexel::core::IoSchedulerInfo>& schedulers) {
    std::string out;
    out += "scheduler_count=" + std::to_string(schedulers.size()) + "\n";
    for (size_t i = 0; i < schedulers.size(); ++i) {
        const auto& io = schedulers[i];
        std::string prefix = "scheduler_" + std::to_string(i) + "_";
        out += prefix + "device=" + io.device + "\n";
        out += prefix + "current=" + io.current_scheduler + "\n";
        out += prefix + "available=" + JoinStrings(io.available_schedulers) + "\n";
    }
    return out;
}

// Format ber-header untuk NativeEngine.getDeviceSnapshot().
std::string SerializeDeviceSnapshot(const vexel::core::FastTelemetry& t) {
    std::string out;
    out += "kernel_release=" + t.kernel_release + "\n";
    out += "mem_total_kb=" + std::to_string(t.mem_total_kb) + "\n";
    out += "mem_available_kb=" + std::to_string(t.mem_available_kb) + "\n";
    out += "swap_total_kb=" + std::to_string(t.swap_total_kb) + "\n";
    out += "swap_free_kb=" + std::to_string(t.swap_free_kb) + "\n";
    out += "load_avg_1min=" + std::to_string(t.load_avg_1min) + "\n";
    out += "load_avg_5min=" + std::to_string(t.load_avg_5min) + "\n";
    out += "load_avg_15min=" + std::to_string(t.load_avg_15min) + "\n";
    out += "gpu_detected=" + std::string(t.gpu.detected ? "1" : "0") + "\n";
    out += "gpu_device=" + t.gpu.device + "\n";
    out += "CPU_CLUSTERS\n";
    out += SerializeClusters(t.cpu_clusters);
    out += "THERMAL_ZONES\n";
    out += SerializeRawThermalZones(t.thermal_raw_zones);
    out += "IO_SCHEDULERS\n";
    out += SerializeIoSchedulers(t.io_schedulers);
    return out;
}

// Format key=value datar untuk TelemetryCoordinator dan GameSessionTracker.
std::string SerializeFastTelemetry(const vexel::core::FastTelemetry& t) {
    std::string out;
    out += "timestamp_ms=" + std::to_string(t.timestamp_ms) + "\n";
    out += "cpu_load_total_percent=" + std::to_string(t.cpu_load.total_load_percent) + "\n";
    out += "cpu_load_status=" + std::string(vexel::utils::ReadStatusToString(t.cpu_load.status)) + "\n";
    out += "cpu_load_per_core=" + JoinDoubles(t.cpu_load.per_core_load_percent) + "\n";

    out += SerializeClusters(t.cpu_clusters);

    out += "gpu_detected=" + std::string(t.gpu.detected ? "1" : "0") + "\n";
    out += "gpu_device=" + t.gpu.device + "\n";
    out += "gpu_source=" + t.gpu.source + "\n";
    out += "gpu_busy_percent=" + std::to_string(t.gpu.busy_percent) + "\n";
    out += "gpu_clock_mhz=" + std::to_string(t.gpu.clock_mhz) + "\n";
    out += "gpu_util_status=" + std::string(vexel::utils::ReadStatusToString(t.gpu.util_status)) + "\n";
    out += "gpu_freq_status=" + std::string(vexel::utils::ReadStatusToString(t.gpu.freq_status)) + "\n";

    out += "battery_voltage_uv=" + std::to_string(t.battery.voltage_uv) + "\n";
    out += "battery_current_ua=" + std::to_string(t.battery.current_ua) + "\n";
    out += "battery_power_mw=" + std::to_string(t.battery.power_mw) + "\n";
    out += "battery_capacity_percent=" + std::to_string(t.battery.capacity_percent) + "\n";
    out += "battery_temp_tenths_c=" + std::to_string(t.battery.temp_tenths_c) + "\n";
    out += "battery_status=" + t.battery.status + "\n";
    out += "battery_status_read=" + std::string(vexel::utils::ReadStatusToString(t.battery.status_read)) + "\n";

    out += "thermal_count=" + std::to_string(t.thermal_zones.size()) + "\n";
    for (size_t i = 0; i < t.thermal_zones.size(); ++i) {
        const auto& z = t.thermal_zones[i];
        std::string prefix = "thermal_" + std::to_string(i) + "_";
        out += prefix + "type=" + z.zone_type + "\n";
        out += prefix + "max_temp_millic=" + std::to_string(z.max_temp_millic) + "\n";
        out += prefix + "zone_count=" + std::to_string(z.zone_count) + "\n";
        out += prefix + "status=" + std::string(vexel::utils::ReadStatusToString(z.status)) + "\n";
    }
    out += "thermal_status=" + std::string(vexel::utils::ReadStatusToString(t.thermal_status)) + "\n";

    out += "mem_total_kb=" + std::to_string(t.mem_total_kb) + "\n";
    out += "mem_available_kb=" + std::to_string(t.mem_available_kb) + "\n";
    out += "mem_used_kb=" + std::to_string(t.mem_used_kb) + "\n";
    out += "swap_total_kb=" + std::to_string(t.swap_total_kb) + "\n";
    out += "swap_free_kb=" + std::to_string(t.swap_free_kb) + "\n";

    return out;
}

}  // namespace

extern "C" JNIEXPORT jstring JNICALL
Java_com_pikoforge_vexel_core_NativeEngine_nativeGetDeviceSnapshot(
        JNIEnv* env, jobject /* thiz */) {
    auto& pool = FdPool();
    auto telemetry = vexel::core::ProbeFastTelemetry(pool);
    return SafeNewStringUTF(env, SerializeDeviceSnapshot(telemetry));
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_pikoforge_vexel_core_NativeEngine_nativeGetCpuClusters(
        JNIEnv* env, jobject /* thiz */) {
    auto clusters = vexel::core::DiscoverCpuClusters();
    return SafeNewStringUTF(env, SerializeClusters(clusters));
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_pikoforge_vexel_core_NativeEngine_nativeGetThermalZones(
        JNIEnv* env, jobject /* thiz */) {
    auto& pool = FdPool();
    auto zones = vexel::core::ReadAllThermalZones(pool);
    return SafeNewStringUTF(env, SerializeRawThermalZones(zones));
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_pikoforge_vexel_core_NativeEngine_nativeGetIoSchedulers(
        JNIEnv* env, jobject /* thiz */) {
    auto schedulers = vexel::core::DiscoverIoSchedulers();
    return SafeNewStringUTF(env, SerializeIoSchedulers(schedulers));
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_pikoforge_vexel_core_NativeEngine_nativeReadNode(
        JNIEnv* env, jobject /* thiz */, jstring path) {
    if (path == nullptr) {
        return env->NewStringUTF("");
    }
    const char* path_cstr = env->GetStringUTFChars(path, nullptr);
    std::string value = vexel::core::ReadNodeValue(path_cstr ? path_cstr : "");
    if (path_cstr != nullptr) {
        env->ReleaseStringUTFChars(path, path_cstr);
    }
    return SafeNewStringUTF(env, value);
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_pikoforge_vexel_core_NativeEngine_nativeSampleFastTelemetry(
        JNIEnv* env, jobject /* thiz */) {
    auto& pool = FdPool();
    auto telemetry = vexel::core::ProbeFastTelemetry(pool);
    return SafeNewStringUTF(env, SerializeFastTelemetry(telemetry));
}

extern "C" JNIEXPORT void JNICALL
Java_com_pikoforge_vexel_core_NativeEngine_nativeCloseFdPool(
        JNIEnv* /* env */, jobject /* thiz */) {
    std::lock_guard<std::mutex> lock(g_pool_mutex);
    if (g_fd_pool != nullptr) {
        g_fd_pool->closeAll();
        delete g_fd_pool;
        g_fd_pool = nullptr;
    }
}
