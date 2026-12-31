#ifndef VEXEL_CORE_PROC_STAT_READER_HPP
#define VEXEL_CORE_PROC_STAT_READER_HPP

#include <cstdint>
#include <string>
#include <vector>

#include "utils/file_fd.hpp"

namespace vexel::core {

// Informasi beban CPU dari /proc/stat.
struct CpuLoadInfo {
    double total_load_percent = 0.0;
    std::vector<double> per_core_load_percent;
    utils::ReadStatus status = utils::ReadStatus::IO_ERROR;
};

// Informasi memori dari /proc/meminfo.
struct MemoryInfo {
    int64_t mem_total_kb = 0;
    int64_t mem_available_kb = 0;
    int64_t mem_used_kb = 0;
    int64_t swap_total_kb = 0;
    int64_t swap_free_kb = 0;
};

// Baca /proc/stat dan hitung beban CPU total + per-core berbasis delta.
CpuLoadInfo ReadCpuLoad(utils::PersistentFdPool& fd_pool);

// Baca /proc/meminfo.
MemoryInfo ReadMemoryInfo(utils::PersistentFdPool& fd_pool);

// Baca /proc/loadavg.
void ReadLoadAvg(double& load1, double& load5, double& load15,
                 utils::PersistentFdPool& fd_pool);

// Baca kernel release dari /proc/version.
std::string ReadKernelVersion(utils::PersistentFdPool& fd_pool);

}  // namespace vexel::core

#endif  // VEXEL_CORE_PROC_STAT_READER_HPP
