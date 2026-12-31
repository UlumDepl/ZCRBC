#include "core/proc_stat_reader.hpp"

#include <cctype>
#include <cerrno>
#include <cstdlib>
#include <mutex>
#include <sstream>
#include <unordered_map>
#include <utility>

namespace vexel::core {

namespace {

struct CpuTickCounter {
    int64_t total = 0;
    int64_t idle = 0;
};

std::mutex g_cpu_stat_mutex;
bool g_have_prev_total = false;
CpuTickCounter g_prev_total{};

std::unordered_map<int, CpuTickCounter>& PrevCores() {
    static std::unordered_map<int, CpuTickCounter> cores;
    return cores;
}

int64_t ParseFirstInt64(const std::string& s) {
    size_t pos = 0;
    while (pos < s.size() && !std::isdigit(static_cast<unsigned char>(s[pos])) && s[pos] != '-') {
        ++pos;
    }
    if (pos >= s.size()) {
        return 0;
    }
    errno = 0;
    char* endptr = nullptr;
    long long val = std::strtoll(s.c_str() + pos, &endptr, 10);
    if (endptr == s.c_str() + pos || errno == ERANGE) {
        return 0;
    }
    return static_cast<int64_t>(val);
}

int64_t ParseMemInfoValue(const std::string& line, const std::string& key) {
    if (line.rfind(key + ":", 0) != 0) {
        return 0;
    }
    size_t colon = line.find(':');
    if (colon == std::string::npos) {
        return 0;
    }
    return ParseFirstInt64(line.substr(colon + 1));
}

bool ParseCoreIndex(const std::string& label, int& core_idx) {
    if (label.size() <= 3 || label.rfind("cpu", 0) != 0) {
        return false;
    }
    for (size_t i = 3; i < label.size(); ++i) {
        if (!std::isdigit(static_cast<unsigned char>(label[i]))) {
            return false;
        }
    }
    errno = 0;
    char* endptr = nullptr;
    long val = std::strtol(label.c_str() + 3, &endptr, 10);
    if (endptr == label.c_str() + 3 || errno == ERANGE || val < 0) {
        return false;
    }
    core_idx = static_cast<int>(val);
    return true;
}

bool ParseCpuLine(const std::string& line, std::string& label, CpuTickCounter& counter) {
    std::istringstream iss(line);
    if (!(iss >> label)) {
        return false;
    }
    int64_t sum = 0;
    int64_t idle_val = 0;
    int64_t val = 0;
    int field_idx = 0;
    while (iss >> val) {
        sum += val;
        if (field_idx == 3 || field_idx == 4) {  // idle + iowait
            idle_val += val;
        }
        ++field_idx;
    }
    if (field_idx < 4) {
        return false;
    }
    counter.total = sum;
    counter.idle = idle_val;
    return true;
}

double ComputeDeltaPercent(const CpuTickCounter& prev, const CpuTickCounter& curr) {
    if (curr.total <= prev.total) {
        return 0.0;
    }
    int64_t total_delta = curr.total - prev.total;
    int64_t idle_delta = curr.idle - prev.idle;
    if (idle_delta < 0) {
        idle_delta = 0;
    }
    double load = 100.0 * (1.0 - (static_cast<double>(idle_delta) / static_cast<double>(total_delta)));
    if (load < 0.0) {
        return 0.0;
    }
    if (load > 100.0) {
        return 100.0;
    }
    return load;
}

}  // namespace

CpuLoadInfo ReadCpuLoad(utils::PersistentFdPool& fd_pool) {
    (void)fd_pool;
    CpuLoadInfo info;
    info.status = utils::ReadStatus::IO_ERROR;

    auto r = utils::ReadNode("/proc/stat");
    if (!r.ok || r.content.empty()) {
        info.status = r.status;
        return info;
    }
    info.status = utils::ReadStatus::OK;

    std::lock_guard<std::mutex> lock(g_cpu_stat_mutex);
    std::istringstream iss_all(r.content);
    std::string line;
    std::vector<std::pair<int, double>> per_core_entries;

    while (std::getline(iss_all, line)) {
        if (line.rfind("cpu", 0) != 0) {
            continue;
        }
        std::string label;
        CpuTickCounter curr{};
        if (!ParseCpuLine(line, label, curr)) {
            continue;
        }

        if (label == "cpu") {
            if (g_have_prev_total) {
                info.total_load_percent = ComputeDeltaPercent(g_prev_total, curr);
            }
            g_prev_total = curr;
            g_have_prev_total = true;
            continue;
        }

        int core_idx = -1;
        if (!ParseCoreIndex(label, core_idx)) {
            continue;
        }
        auto& prev_cores = PrevCores();
        auto prev_it = prev_cores.find(core_idx);
        double core_load = 0.0;
        if (prev_it != prev_cores.end()) {
            core_load = ComputeDeltaPercent(prev_it->second, curr);
        }
        prev_cores[core_idx] = curr;
        per_core_entries.emplace_back(core_idx, core_load);
    }

    for (const auto& entry : per_core_entries) {
        info.per_core_load_percent.push_back(entry.second);
    }

    return info;
}

MemoryInfo ReadMemoryInfo(utils::PersistentFdPool& fd_pool) {
    (void)fd_pool;
    MemoryInfo mem;
    auto meminfo = utils::ReadNode("/proc/meminfo");
    if (meminfo.ok && !meminfo.content.empty()) {
        std::istringstream iss(meminfo.content);
        std::string line;
        while (std::getline(iss, line)) {
            int64_t val = ParseMemInfoValue(line, "MemTotal");
            if (val != 0) { mem.mem_total_kb = val; }
            val = ParseMemInfoValue(line, "MemAvailable");
            if (val != 0) { mem.mem_available_kb = val; }
            val = ParseMemInfoValue(line, "SwapTotal");
            if (val != 0) { mem.swap_total_kb = val; }
            val = ParseMemInfoValue(line, "SwapFree");
            if (val != 0) { mem.swap_free_kb = val; }
        }
    }
    if (mem.mem_total_kb > 0 && mem.mem_available_kb >= 0) {
        mem.mem_used_kb = mem.mem_total_kb - mem.mem_available_kb;
    }
    return mem;
}

void ReadLoadAvg(double& load1, double& load5, double& load15,
                 utils::PersistentFdPool& fd_pool) {
    (void)fd_pool;
    load1 = load5 = load15 = 0.0;
    auto r = utils::ReadNode("/proc/loadavg");
    if (!r.ok || r.content.empty()) {
        return;
    }
    std::istringstream iss(r.content);
    iss >> load1 >> load5 >> load15;
}

std::string ReadKernelVersion(utils::PersistentFdPool& fd_pool) {
    (void)fd_pool;
    auto r = utils::ReadNode("/proc/version");
    if (!r.ok || r.content.empty()) {
        return "unknown";
    }
    std::istringstream iss(r.content);
    std::string word;
    std::vector<std::string> parts;
    while (iss >> word && parts.size() < 3) {
        parts.push_back(word);
    }
    if (parts.size() >= 3 && parts[0] == "Linux" && parts[1] == "version") {
        return parts[2];
    }
    return parts.empty() ? "unknown" : parts[0];
}

}  // namespace vexel::core
