#include "core/thermal_reader.hpp"

#include <algorithm>
#include <cctype>
#include <cerrno>
#include <cstdlib>
#include <dirent.h>
#include <unordered_map>

namespace vexel::core {

namespace {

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

std::vector<std::string> ListThermalEntries(const std::string& path) {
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

}  // namespace

std::vector<ThermalZoneInfo> ReadAllThermalZones(utils::PersistentFdPool& fd_pool) {
    (void)fd_pool;
    std::vector<ThermalZoneInfo> zones;
    const std::string thermal_root = "/sys/class/thermal/";
    auto entries = ListThermalEntries(thermal_root);

    int32_t zone_index = 0;
    for (const auto& name : entries) {
        if (name.rfind("thermal_zone", 0) != 0) {
            continue;
        }

        ThermalZoneInfo zone;
        zone.id = zone_index++;

        auto type_r = utils::ReadNode(thermal_root + name + "/type");
        if (type_r.ok) {
            zone.type = type_r.content;
        }

        auto temp_r = utils::ReadNode(thermal_root + name + "/temp");
        zone.status = temp_r.status;
        if (temp_r.ok) {
            const int64_t raw = ParseFirstInt64(temp_r.content);
            // Tolak sentinel invalid kernel seperti 0, +/-274000, serta di luar -40C..125C.
            const double celsius = (raw >= 1000 || raw <= -1000)
                ? (static_cast<double>(raw) / 1000.0)
                : static_cast<double>(raw);
            if (raw != 0 && raw != 274000 && raw != -274000 &&
                celsius > -40.0 && celsius < 125.0) {
                zone.temp_millic = static_cast<int64_t>(celsius * 1000.0);
                zone.has_temp = true;
            } else {
                zone.status = utils::ReadStatus::IO_ERROR;
            }
        }

        zones.push_back(std::move(zone));
    }

    return zones;
}

std::vector<ThermalInfo> AggregateThermalZones(const std::vector<ThermalZoneInfo>& zones) {
    std::vector<ThermalInfo> result;
    std::unordered_map<std::string, size_t> type_index;

    for (const auto& zone : zones) {
        if (!zone.has_temp) {
            continue;
        }
        const std::string key = zone.type.empty() ? ("zone_" + std::to_string(zone.id)) : zone.type;
        auto it = type_index.find(key);
        if (it == type_index.end()) {
            ThermalInfo info;
            info.zone_type = key;
            info.max_temp_millic = zone.temp_millic;
            info.zone_count = 1;
            info.status = utils::ReadStatus::OK;
            type_index[key] = result.size();
            result.push_back(std::move(info));
        } else {
            ThermalInfo& info = result[it->second];
            if (zone.temp_millic > info.max_temp_millic) {
                info.max_temp_millic = zone.temp_millic;
            }
            info.zone_count += 1;
        }
    }

    return result;
}

std::vector<ThermalInfo> DiscoverThermalZones(utils::PersistentFdPool& fd_pool) {
    return AggregateThermalZones(ReadAllThermalZones(fd_pool));
}

}  // namespace vexel::core
