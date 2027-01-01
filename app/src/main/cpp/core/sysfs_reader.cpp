#include "core/sysfs_reader.hpp"

#include <algorithm>
#include <cctype>
#include <cerrno>
#include <chrono>
#include <climits>
#include <cstdlib>
#include <dirent.h>
#include <mutex>
#include <sstream>

namespace vexel::core {

namespace {

bool ParseDoubleSafe(const std::string& s, double& out) {
    if (s.empty()) {
        return false;
    }
    errno = 0;
    char* endptr = nullptr;
    double val = std::strtod(s.c_str(), &endptr);
    if (endptr == s.c_str() || errno == ERANGE) {
        return false;
    }
    out = val;
    return true;
}

bool ParseInt64Safe(const std::string& s, int64_t& out) {
    size_t pos = 0;
    while (pos < s.size() && !std::isdigit(static_cast<unsigned char>(s[pos])) && s[pos] != '-') {
        ++pos;
    }
    if (pos >= s.size()) {
        return false;
    }
    errno = 0;
    char* endptr = nullptr;
    long long val = std::strtoll(s.c_str() + pos, &endptr, 10);
    if (endptr == s.c_str() + pos || errno == ERANGE) {
        return false;
    }
    out = static_cast<int64_t>(val);
    return true;
}

int64_t ParseFirstInt(const std::string& s) {
    int64_t val = 0;
    return ParseInt64Safe(s, val) ? val : 0;
}

std::vector<std::string> ListDir(const std::string& path) {
    std::vector<std::string> entries;
    DIR* dir = opendir(path.c_str());
    if (dir == nullptr) {
        return entries;
    }
    struct dirent* entry = nullptr;
    while ((entry = readdir(dir)) != nullptr) {
        const char* name = entry->d_name;
        if (name[0] == '.') {
            continue;
        }
        entries.push_back(name);
    }
    closedir(dir);
    std::sort(entries.begin(), entries.end());
    return entries;
}

int64_t CurrentTimestampMs() {
    auto now = std::chrono::system_clock::now().time_since_epoch();
    return std::chrono::duration_cast<std::chrono::milliseconds>(now).count();
}

}  // namespace

// ---------- CPU clusters ----------

std::vector<CpuClusterInfo> DiscoverCpuClusters() {
    std::vector<CpuClusterInfo> clusters;
    const std::string cpu_root = "/sys/devices/system/cpu/";
    auto entries = ListDir(cpu_root);

    struct CpuEntry {
        int id;
        std::string path;
    };
    std::vector<CpuEntry> cpus;

    for (const auto& name : entries) {
        if (name.size() <= 3 || name.rfind("cpu", 0) != 0) {
            continue;
        }
        bool all_digits = true;
        for (size_t i = 3; i < name.size(); ++i) {
            if (!std::isdigit(static_cast<unsigned char>(name[i]))) {
                all_digits = false;
                break;
            }
        }
        if (!all_digits) {
            continue;
        }
        int64_t cpu_id64 = 0;
        if (!ParseInt64Safe(name.substr(3), cpu_id64)) {
            continue;
        }
        std::string cpufreq_path = cpu_root + name + "/cpufreq/";
        if (!utils::DirectoryExists(cpufreq_path)) {
            continue;
        }
        cpus.push_back({static_cast<int>(cpu_id64), cpufreq_path});
    }

    if (cpus.empty()) {
        return clusters;
    }

    std::vector<bool> visited(cpus.size(), false);
    for (size_t i = 0; i < cpus.size(); ++i) {
        if (visited[i]) {
            continue;
        }

        CpuClusterInfo cluster;
        auto result = utils::ReadNode(cpus[i].path + "related_cpus");
        std::vector<int> cluster_cpu_ids;
        if (result.ok && !result.content.empty()) {
            std::istringstream iss(result.content);
            int id = 0;
            while (iss >> id) {
                cluster_cpu_ids.push_back(id);
            }
        } else {
            cluster_cpu_ids.push_back(cpus[i].id);
        }

        for (int cid : cluster_cpu_ids) {
            cluster.cpus.push_back(cid);
            for (size_t j = 0; j < cpus.size(); ++j) {
                if (!visited[j] && cpus[j].id == cid) {
                    visited[j] = true;
                    break;
                }
            }
        }

        const std::string& freq_path = cpus[i].path;

        auto gov = utils::ReadNode(freq_path + "scaling_governor");
        if (gov.ok) {
            cluster.governor = gov.content;
        }

        auto avail_gov = utils::ReadNode(freq_path + "scaling_available_governors");
        if (avail_gov.ok && !avail_gov.content.empty()) {
            std::istringstream iss(avail_gov.content);
            std::string g;
            while (iss >> g) {
                cluster.available_governors.push_back(g);
            }
        }

        auto read_freq = [&](const std::string& file) -> int64_t {
            auto r = utils::ReadNode(freq_path + file);
            return r.ok ? ParseFirstInt(r.content) : 0;
        };

        cluster.cur_freq_khz = read_freq("scaling_cur_freq");
        cluster.min_freq_khz = read_freq("scaling_min_freq");
        cluster.max_freq_khz = read_freq("scaling_max_freq");

        auto avail_freq = utils::ReadNode(freq_path + "scaling_available_frequencies");
        if (avail_freq.ok && !avail_freq.content.empty()) {
            std::istringstream iss(avail_freq.content);
            int64_t f = 0;
            while (iss >> f) {
                cluster.available_freqs_khz.push_back(f);
            }
        }

        clusters.push_back(std::move(cluster));
    }

    return clusters;
}

// ---------- I/O schedulers ----------

std::vector<IoSchedulerInfo> DiscoverIoSchedulers() {
    std::vector<IoSchedulerInfo> schedulers;
    const std::string block_root = "/sys/block/";
    auto entries = ListDir(block_root);

    for (const auto& name : entries) {
        if (name.rfind("mmcblk", 0) != 0 && name.rfind("sd", 0) != 0 &&
            name.rfind("vd", 0) != 0 && name.rfind("nvme", 0) != 0) {
            continue;
        }

        auto sched_r = utils::ReadNode(block_root + name + "/queue/scheduler");
        if (!sched_r.ok || sched_r.content.empty()) {
            continue;
        }

        IoSchedulerInfo info;
        info.device = name;

        const std::string& content = sched_r.content;
        size_t start = content.find('[');
        size_t end = content.find(']');
        if (start != std::string::npos && end != std::string::npos && end > start) {
            info.current_scheduler = content.substr(start + 1, end - start - 1);
        } else {
            std::istringstream iss(content);
            iss >> info.current_scheduler;
        }

        std::istringstream iss(content);
        std::string token;
        while (iss >> token) {
            size_t tb = token.find('[');
            size_t te = token.find(']');
            if (tb != std::string::npos && te != std::string::npos && te > tb) {
                token = token.substr(tb + 1, te - tb - 1);
            }
            if (!token.empty()) {
                info.available_schedulers.push_back(token);
            }
        }

        schedulers.push_back(std::move(info));
    }

    return schedulers;
}

// ---------- GPU multi-vendor ----------

double ReadKgslBusyPercent(const std::string& gpu_dev, utils::ReadStatus& status) {
    status = utils::ReadStatus::IO_ERROR;
    // Utama: gpubusy delta (busy2 - busy1) / (total2 - total1) * 100.
    auto r = utils::ReadNode("/sys/class/kgsl/" + gpu_dev + "/gpubusy");
    if (r.ok && !r.content.empty()) {
        std::istringstream iss(r.content);
        int64_t busy = 0;
        int64_t total = 0;
        if ((iss >> busy >> total) && total >= 0 && busy >= 0) {
            static std::mutex s_gpu_mutex;
            static bool s_primed = false;
            static int64_t s_prev_busy = 0;
            static int64_t s_prev_total = 0;
            static double s_last_pct = 0.0;
            std::lock_guard<std::mutex> lock(s_gpu_mutex);
            if (!s_primed || total < s_prev_total || busy < s_prev_busy) {
                s_prev_busy = busy;
                s_prev_total = total;
                s_primed = true;
                if (total > 0) {
                    double pct = 100.0 * static_cast<double>(busy) / static_cast<double>(total);
                    s_last_pct = std::clamp(pct, 0.0, 100.0);
                    status = utils::ReadStatus::OK;
                    return s_last_pct;
                }
            } else {
                int64_t d_busy = busy - s_prev_busy;
                int64_t d_total = total - s_prev_total;
                s_prev_busy = busy;
                s_prev_total = total;
                if (d_total > 0) {
                    double pct = 100.0 * static_cast<double>(d_busy) / static_cast<double>(d_total);
                    s_last_pct = std::clamp(pct, 0.0, 100.0);
                }
                status = utils::ReadStatus::OK;
                return s_last_pct;
            }
        }
    }

    // Fallback: gpu_busy_percentage (bersihkan tanda '%' / spasi).
    r = utils::ReadNode("/sys/class/kgsl/" + gpu_dev + "/gpu_busy_percentage");
    if (r.ok && !r.content.empty()) {
        std::string cleaned = r.content;
        cleaned.erase(std::remove(cleaned.begin(), cleaned.end(), '%'), cleaned.end());
        double v = 0.0;
        if (ParseDoubleSafe(cleaned, v) && v >= 0.0 && v <= 100.0) {
            status = utils::ReadStatus::OK;
            return v;
        }
        status = utils::ReadStatus::IO_ERROR;
    } else {
        status = r.status;
    }
    return 0.0;
}

double ReadKgslClockMhz(const std::string& gpu_dev, utils::ReadStatus& status) {
    status = utils::ReadStatus::IO_ERROR;
    auto r = utils::ReadNode("/sys/class/kgsl/" + gpu_dev + "/clock_mhz");
    if (r.ok && !r.content.empty()) {
        double v = 0.0;
        if (ParseDoubleSafe(r.content, v) && v >= 0.0) {
            status = utils::ReadStatus::OK;
            return v;
        }
        status = utils::ReadStatus::IO_ERROR;
    } else {
        status = r.status;
    }

    r = utils::ReadNode("/sys/class/kgsl/" + gpu_dev + "/gpuclk");
    if (r.ok && !r.content.empty()) {
        double v = 0.0;
        if (ParseDoubleSafe(r.content, v) && v >= 0.0) {
            status = utils::ReadStatus::OK;
            if (v > 10000000.0) {
                return v / 1000000.0;  // Hz -> MHz
            }
            if (v > 10000.0) {
                return v / 1000.0;     // kHz -> MHz
            }
            return v;                  // MHz
        }
        status = utils::ReadStatus::IO_ERROR;
    } else if (status == utils::ReadStatus::IO_ERROR) {
        status = r.status;
    }
    return 0.0;
}

double ReadGedHalUtilization(utils::ReadStatus& status) {
    status = utils::ReadStatus::IO_ERROR;
    auto r = utils::ReadNode("/sys/kernel/ged/hal/gpu_utilization");
    if (!r.ok || r.content.empty()) {
        status = r.status;
        return 0.0;
    }
    std::istringstream iss(r.content);
    int64_t active = 0;
    int64_t idle = 0;
    if ((iss >> active >> idle) && (active + idle) > 0) {
        status = utils::ReadStatus::OK;
        return 100.0 * static_cast<double>(active) / static_cast<double>(active + idle);
    }
    double v = 0.0;
    if (ParseDoubleSafe(r.content, v) && v >= 0.0 && v <= 100.0) {
        status = utils::ReadStatus::OK;
        return v;
    }
    status = utils::ReadStatus::IO_ERROR;
    return 0.0;
}

double ReadGedHalCurrentFreq(utils::ReadStatus& status) {
    status = utils::ReadStatus::IO_ERROR;
    auto r = utils::ReadNode("/sys/kernel/ged/hal/current_freq");
    if (!r.ok || r.content.empty()) {
        status = r.status;
        return 0.0;
    }
    double v = 0.0;
    if (!ParseDoubleSafe(r.content, v) || v < 0.0) {
        status = utils::ReadStatus::IO_ERROR;
        return 0.0;
    }
    status = utils::ReadStatus::OK;
    if (v > 10000000.0) {
        return v / 1000000.0;
    }
    if (v > 10000.0) {
        return v / 1000.0;
    }
    return v;
}

double ReadMali0Utilization(utils::ReadStatus& status) {
    status = utils::ReadStatus::IO_ERROR;
    auto r = utils::ReadNode("/sys/class/misc/mali0/device/utilization");
    if (!r.ok || r.content.empty()) {
        status = r.status;
        return 0.0;
    }
    double v = 0.0;
    if (ParseDoubleSafe(r.content, v) && v >= 0.0 && v <= 100.0) {
        status = utils::ReadStatus::OK;
        return v;
    }
    status = utils::ReadStatus::IO_ERROR;
    return 0.0;
}

double ReadExynosGpuBusy(utils::ReadStatus& status) {
    status = utils::ReadStatus::IO_ERROR;
    auto r = utils::ReadNode("/sys/kernel/gpu/gpu_busy");
    if (!r.ok || r.content.empty()) {
        status = r.status;
        return 0.0;
    }
    double v = 0.0;
    if (ParseDoubleSafe(r.content, v) && v >= 0.0 && v <= 100.0) {
        status = utils::ReadStatus::OK;
        return v;
    }
    status = utils::ReadStatus::IO_ERROR;
    return 0.0;
}

double ReadExynosGpuClock(utils::ReadStatus& status) {
    status = utils::ReadStatus::IO_ERROR;
    auto r = utils::ReadNode("/sys/kernel/gpu/gpu_clock");
    if (!r.ok || r.content.empty()) {
        status = r.status;
        return 0.0;
    }
    double v = 0.0;
    if (!ParseDoubleSafe(r.content, v) || v < 0.0) {
        status = utils::ReadStatus::IO_ERROR;
        return 0.0;
    }
    status = utils::ReadStatus::OK;
    if (v > 10000000.0) {
        return v / 1000000.0;
    }
    if (v > 10000.0) {
        return v / 1000.0;
    }
    return v;
}

double ParseGpufreqFreqText(const std::string& content, utils::ReadStatus& status) {
    status = utils::ReadStatus::IO_ERROR;
    if (content.empty()) {
        return 0.0;
    }
    size_t eq_pos = content.find("freq =");
    size_t colon_pos = content.find("freq:");
    size_t pos = std::string::npos;
    if (eq_pos != std::string::npos && (colon_pos == std::string::npos || eq_pos < colon_pos)) {
        pos = eq_pos + 6;
    } else if (colon_pos != std::string::npos) {
        pos = colon_pos + 5;
    }
    if (pos == std::string::npos) {
        return 0.0;
    }
    while (pos < content.size() && (content[pos] == ' ' || content[pos] == '\t')) {
        ++pos;
    }
    std::string num;
    while (pos < content.size() &&
           (std::isdigit(static_cast<unsigned char>(content[pos])) ||
            content[pos] == '.' || content[pos] == '-')) {
        num.push_back(content[pos]);
        ++pos;
    }
    double v = 0.0;
    if (!ParseDoubleSafe(num, v) || v < 0.0) {
        return 0.0;
    }
    status = utils::ReadStatus::OK;
    if (v > 10000000.0) {
        return v / 1000000.0;
    }
    if (v > 10000.0) {
        return v / 1000.0;
    }
    return v;
}

double ReadGpufreqv2Freq(utils::ReadStatus& status) {
    status = utils::ReadStatus::IO_ERROR;
    auto r = utils::ReadNode("/proc/gpufreqv2/gpufreq_status");
    if (r.ok && !r.content.empty()) {
        return ParseGpufreqFreqText(r.content, status);
    }
    status = r.status;
    return 0.0;
}

double ReadGpufreqFreq(utils::ReadStatus& status) {
    status = utils::ReadStatus::IO_ERROR;
    auto r = utils::ReadNode("/proc/gpufreq/gpufreq_opp_freq");
    if (r.ok && !r.content.empty()) {
        return ParseGpufreqFreqText(r.content, status);
    }
    status = r.status;
    return 0.0;
}

bool ReadDevfreqGpu(const std::string& devfreq_dev,
                    double& busy_percent, double& clock_mhz,
                    utils::ReadStatus& util_status, utils::ReadStatus& freq_status) {
    util_status = utils::ReadStatus::IO_ERROR;
    freq_status = utils::ReadStatus::IO_ERROR;

    std::string base = "/sys/class/devfreq/" + devfreq_dev + "/";

    auto freq_r = utils::ReadNode(base + "cur_freq");
    if (freq_r.ok && !freq_r.content.empty()) {
        double v = 0.0;
        if (ParseDoubleSafe(freq_r.content, v) && v >= 0.0) {
            freq_status = utils::ReadStatus::OK;
            if (v > 10000000.0) {
                clock_mhz = v / 1000000.0;
            } else if (v > 10000.0) {
                clock_mhz = v / 1000.0;
            } else {
                clock_mhz = v;
            }
        }
    } else {
        freq_status = freq_r.status;
    }

    auto load_r = utils::ReadNode(base + "load");
    if (load_r.ok && !load_r.content.empty()) {
        const std::string& content = load_r.content;
        size_t at_pos = content.find('@');
        std::string pct_str = (at_pos != std::string::npos)
                                  ? content.substr(0, at_pos)
                                  : content;
        double v = 0.0;
        if (ParseDoubleSafe(pct_str, v) && v >= 0.0 && v <= 100.0) {
            util_status = utils::ReadStatus::OK;
            busy_percent = v;
        }
    } else {
        util_status = load_r.status;
    }

    return util_status == utils::ReadStatus::OK || freq_status == utils::ReadStatus::OK;
}

GpuProbeResult ProbeGpu(utils::PersistentFdPool& fd_pool) {
    (void)fd_pool;
    GpuProbeResult result;

    // 1. Adreno KGSL.
    if (utils::DirectoryExists("/sys/class/kgsl/kgsl-3d0")) {
        result.detected = true;
        result.device = "kgsl-3d0";
        result.source = "kgsl";
        result.busy_percent = ReadKgslBusyPercent("kgsl-3d0", result.util_status);
        result.clock_mhz = ReadKgslClockMhz("kgsl-3d0", result.freq_status);
        return result;
    }

    // 2. MediaTek GED.
    if (utils::DirectoryExists("/sys/kernel/ged/hal")) {
        result.detected = true;
        result.device = "ged_hal";
        result.source = "ged_hal";
        result.busy_percent = ReadGedHalUtilization(result.util_status);
        result.clock_mhz = ReadGedHalCurrentFreq(result.freq_status);
        return result;
    }

    // 3. Exynos/Tensor /sys/kernel/gpu/gpu_busy.
    auto exynos_busy = utils::ReadNode("/sys/kernel/gpu/gpu_busy");
    if (exynos_busy.ok && !exynos_busy.content.empty()) {
        result.detected = true;
        result.device = "exynos_gpu";
        result.source = "exynos_gpu";
        result.busy_percent = ReadExynosGpuBusy(result.util_status);
        result.clock_mhz = ReadExynosGpuClock(result.freq_status);
        return result;
    }

    // 4. Mali0 /sys/class/misc/mali0/device/.
    if (utils::DirectoryExists("/sys/class/misc/mali0/device")) {
        result.detected = true;
        result.device = "mali0";
        result.source = "mali0";
        result.busy_percent = ReadMali0Utilization(result.util_status);
        auto entries = ListDir("/sys/class/devfreq/");
        for (const auto& name : entries) {
            if (name.find("mali") != std::string::npos ||
                name.find("gpu") != std::string::npos) {
                double bp = 0.0;
                double cm = 0.0;
                utils::ReadStatus us = utils::ReadStatus::IO_ERROR;
                utils::ReadStatus fs = utils::ReadStatus::IO_ERROR;
                if (ReadDevfreqGpu(name, bp, cm, us, fs)) {
                    if (result.util_status != utils::ReadStatus::OK) {
                        result.busy_percent = bp;
                        result.util_status = us;
                    }
                    if (result.freq_status != utils::ReadStatus::OK) {
                        result.clock_mhz = cm;
                        result.freq_status = fs;
                    }
                    break;
                }
            }
        }
        return result;
    }

    // 5. Devfreq generik.
    auto devfreq_entries = ListDir("/sys/class/devfreq/");
    for (const auto& name : devfreq_entries) {
        if (name.find("mali") == std::string::npos &&
            name.find("gpu") == std::string::npos &&
            name.find("sgpu") == std::string::npos &&
            name.find("kgsl") == std::string::npos) {
            continue;
        }
        double bp = 0.0;
        double cm = 0.0;
        utils::ReadStatus us = utils::ReadStatus::IO_ERROR;
        utils::ReadStatus fs = utils::ReadStatus::IO_ERROR;
        if (ReadDevfreqGpu(name, bp, cm, us, fs)) {
            result.detected = true;
            result.device = name;
            result.source = "devfreq";
            result.busy_percent = bp;
            result.clock_mhz = cm;
            result.util_status = us;
            result.freq_status = fs;
            return result;
        }
    }

    // 6. gpufreqv2 fallback.
    if (utils::DirectoryExists("/proc/gpufreqv2")) {
        result.detected = true;
        result.device = "gpufreqv2";
        result.source = "gpufreqv2";
        result.clock_mhz = ReadGpufreqv2Freq(result.freq_status);
        result.util_status = utils::ReadStatus::NOT_FOUND;
        return result;
    }

    // 7. gpufreq fallback (kernel lama).
    if (utils::DirectoryExists("/proc/gpufreq")) {
        result.detected = true;
        result.device = "gpufreq";
        result.source = "gpufreq";
        result.clock_mhz = ReadGpufreqFreq(result.freq_status);
        result.util_status = utils::ReadStatus::NOT_FOUND;
        return result;
    }

    result.source = "none";
    result.util_status = utils::ReadStatus::NOT_FOUND;
    result.freq_status = utils::ReadStatus::NOT_FOUND;
    return result;
}

// ---------- Battery ----------

BatteryInfo ReadBatteryInfo() {
    BatteryInfo bat;
    bat.status_read = utils::ReadStatus::IO_ERROR;

    auto vol = utils::ReadNode("/sys/class/power_supply/battery/voltage_now");
    bat.status_read = vol.status;
    if (vol.ok) {
        bat.voltage_uv = ParseFirstInt(vol.content);
    }

    auto cur = utils::ReadNode("/sys/class/power_supply/battery/current_now");
    if (cur.ok) {
        bat.current_ua = ParseFirstInt(cur.content);
    }

    auto cap = utils::ReadNode("/sys/class/power_supply/battery/capacity");
    if (cap.ok) {
        bat.capacity_percent = ParseFirstInt(cap.content);
    }

    auto tmp = utils::ReadNode("/sys/class/power_supply/battery/temp");
    if (tmp.ok) {
        bat.temp_tenths_c = ParseFirstInt(tmp.content);
    }

    auto st = utils::ReadNode("/sys/class/power_supply/battery/status");
    if (st.ok) {
        bat.status = st.content;
    }

    if (bat.voltage_uv != 0 && bat.current_ua != 0 &&
        bat.current_ua != INT64_MIN && bat.current_ua != INT32_MIN) {
        // Normalisasi voltase (uV vs mV) dan arus (uA vs mA).
        double vol_v = (std::abs(bat.voltage_uv) > 100000LL)
            ? (static_cast<double>(bat.voltage_uv) / 1000000.0)
            : (static_cast<double>(bat.voltage_uv) / 1000.0);
        double abs_cur = std::abs(static_cast<double>(bat.current_ua));
        double cur_a = (abs_cur >= 20000.0) ? (abs_cur / 1000000.0) : (abs_cur / 1000.0);
        double power_w = std::abs(vol_v * cur_a);
        bat.power_mw = static_cast<int64_t>(power_w * 1000.0);
    }

    return bat;
}

// ---------- Aggregated telemetry ----------

FastTelemetry ProbeFastTelemetry(utils::PersistentFdPool& fd_pool) {
    FastTelemetry t;
    t.timestamp_ms = CurrentTimestampMs();
    t.kernel_release = ReadKernelVersion(fd_pool);
    ReadLoadAvg(t.load_avg_1min, t.load_avg_5min, t.load_avg_15min, fd_pool);
    t.cpu_load = ReadCpuLoad(fd_pool);
    t.cpu_load_status = t.cpu_load.status;
    t.cpu_clusters = DiscoverCpuClusters();

    GpuProbeResult gpu_probe = ProbeGpu(fd_pool);
    t.gpu.detected = gpu_probe.detected;
    t.gpu.device = gpu_probe.device;
    t.gpu.source = gpu_probe.source;
    t.gpu.busy_percent = gpu_probe.busy_percent;
    t.gpu.clock_mhz = gpu_probe.clock_mhz;
    t.gpu.util_status = gpu_probe.util_status;
    t.gpu.freq_status = gpu_probe.freq_status;

    t.battery = ReadBatteryInfo();
    t.thermal_raw_zones = ReadAllThermalZones(fd_pool);
    t.thermal_zones = AggregateThermalZones(t.thermal_raw_zones);
    t.thermal_status = t.thermal_zones.empty()
        ? utils::ReadStatus::NOT_FOUND
        : utils::ReadStatus::OK;

    t.io_schedulers = DiscoverIoSchedulers();

    MemoryInfo mem = ReadMemoryInfo(fd_pool);
    t.mem_total_kb = mem.mem_total_kb;
    t.mem_available_kb = mem.mem_available_kb;
    t.mem_used_kb = mem.mem_used_kb;
    t.swap_total_kb = mem.swap_total_kb;
    t.swap_free_kb = mem.swap_free_kb;

    return t;
}

std::string ReadNodeValue(const std::string& path) {
    auto r = utils::ReadNode(path);
    return r.ok ? r.content : "";
}

void CloseFdPool(utils::PersistentFdPool& fd_pool) {
    fd_pool.closeAll();
}

}  // namespace vexel::core
