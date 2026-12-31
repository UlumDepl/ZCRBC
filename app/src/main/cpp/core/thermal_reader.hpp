#ifndef VEXEL_CORE_THERMAL_READER_HPP
#define VEXEL_CORE_THERMAL_READER_HPP

#include <cstdint>
#include <string>
#include <vector>

#include "utils/file_fd.hpp"

namespace vexel::core {

// Informasi satu zona thermal mentah.
struct ThermalZoneInfo {
    int32_t id = 0;
    std::string type;
    int64_t temp_millic = 0;
    bool has_temp = false;
    utils::ReadStatus status = utils::ReadStatus::IO_ERROR;
};

// Informasi thermal agregasi berdasarkan tipe zona untuk FastTelemetry.
struct ThermalInfo {
    std::string zone_type;
    int64_t max_temp_millic = 0;
    int zone_count = 0;
    utils::ReadStatus status = utils::ReadStatus::IO_ERROR;
};

// Baca seluruh thermal_zone* mentah.
std::vector<ThermalZoneInfo> ReadAllThermalZones(utils::PersistentFdPool& fd_pool);

// Agregasikan daftar thermal_zone* mentah tanpa scan ulang sysfs.
std::vector<ThermalInfo> AggregateThermalZones(const std::vector<ThermalZoneInfo>& zones);

// Pemetaan agregat thermal_zone*/type berdasarkan tipe.
std::vector<ThermalInfo> DiscoverThermalZones(utils::PersistentFdPool& fd_pool);

}  // namespace vexel::core

#endif  // VEXEL_CORE_THERMAL_READER_HPP
