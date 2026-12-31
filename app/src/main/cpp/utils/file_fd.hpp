#ifndef VEXEL_UTILS_FILE_FD_HPP
#define VEXEL_UTILS_FILE_FD_HPP

#include <cerrno>
#include <cstdint>
#include <mutex>
#include <string>
#include <unordered_map>
#include <unistd.h>
#include <vector>

namespace vexel::utils {

// Klasifikasi status baca node sysfs/proc berdasarkan errno.
enum class ReadStatus {
    OK,           // Berhasil dibaca.
    NOT_FOUND,    // ENOENT / ENOTDIR: node tidak ada (kernel tidak mendukung).
    DENIED,       // EACCES / EPERM: ditolak SELinux atau izin.
    IO_ERROR,     // Kesalahan I/O lainnya.
};

inline ReadStatus ClassifyError(int errno_value) {
    switch (errno_value) {
        case ENOENT:
        case ENOTDIR:
            return ReadStatus::NOT_FOUND;
        case EACCES:
        case EPERM:
            return ReadStatus::DENIED;
        default:
            return ReadStatus::IO_ERROR;
    }
}

inline const char* ReadStatusToString(ReadStatus s) {
    switch (s) {
        case ReadStatus::OK: return "ok";
        case ReadStatus::NOT_FOUND: return "unsupported";
        case ReadStatus::DENIED: return "denied";
        case ReadStatus::IO_ERROR: return "io_error";
    }
    return "io_error";
}

// Hasil baca satu node sysfs/proc.
struct ReadResult {
    std::string content;
    int error_code = 0;
    bool ok = false;
    ReadStatus status = ReadStatus::IO_ERROR;
};

// Allowlist prefix path yang diizinkan untuk dibaca.
inline bool IsAllowedPath(const std::string& path) {
    static const char* kPrefixes[] = {
        "/sys/devices/system/cpu/",
        "/sys/class/thermal/",
        "/sys/class/kgsl/kgsl-3d0/",
        "/sys/class/devfreq/",
        "/sys/block/",
        "/sys/kernel/ged/hal/",
        "/proc/gpufreqv2/",
        "/proc/gpufreq/",
        "/sys/class/misc/mali0/device/",
        "/sys/kernel/gpu/",
        "/sys/devices/platform/",
        "/sys/class/power_supply/battery/",
        "/proc/meminfo",
        "/proc/version",
        "/proc/cpuinfo",
        "/proc/loadavg",
        "/proc/stat",
    };
    for (const char* prefix : kPrefixes) {
        if (path.rfind(prefix, 0) == 0) {
            return true;
        }
    }
    return false;
}

inline bool IsPathSafe(const std::string& path) {
    if (path.empty()) {
        return false;
    }
    if (path.find("..") != std::string::npos) {
        return false;
    }
    if (path.find('\0') != std::string::npos) {
        return false;
    }
    return true;
}

inline bool IsPlatformGpuUtilPath(const std::string& path) {
    if (path.rfind("/sys/devices/platform/", 0) != 0) {
        return false;
    }
    const std::string s1 = ".mali/utilization";
    const std::string s2 = ".gpu/utilization";
    return (path.size() >= s1.size() &&
            path.compare(path.size() - s1.size(), s1.size(), s1) == 0) ||
           (path.size() >= s2.size() &&
            path.compare(path.size() - s2.size(), s2.size(), s2) == 0);
}

// Helper stat() untuk memeriksa keberadaan file atau direktori tanpa pread().
bool PathExists(const std::string& path);
bool DirectoryExists(const std::string& path);

// Baca file dengan buffer terbatas (maks 64 KB).
ReadResult ReadNode(const std::string& path);

// FD entry non-copyable, movable, RAII.
struct FdEntry {
    int fd = -1;
    std::string path;
    bool owner = true;

    FdEntry() = default;
    ~FdEntry() {
        if (owner && fd >= 0) {
            ::close(fd);
        }
    }
    FdEntry(const FdEntry&) = delete;
    FdEntry& operator=(const FdEntry&) = delete;
    FdEntry(FdEntry&& o) noexcept
        : fd(o.fd), path(std::move(o.path)), owner(o.owner) {
        o.fd = -1;
        o.owner = false;
    }
    FdEntry& operator=(FdEntry&& o) noexcept {
        if (this != &o) {
            if (owner && fd >= 0) {
                ::close(fd);
            }
            fd = o.fd;
            path = std::move(o.path);
            owner = o.owner;
            o.fd = -1;
            o.owner = false;
        }
        return *this;
    }
};

// Pool FD persisten thread-safe: buka sekali (O_RDONLY | O_CLOEXEC), gunakan pread.
// Maksimum 64 deskriptor.
class PersistentFdPool {
public:
    PersistentFdPool() = default;
    ~PersistentFdPool();
    PersistentFdPool(const PersistentFdPool&) = delete;
    PersistentFdPool& operator=(const PersistentFdPool&) = delete;

    int openOrGet(const std::string& path);
    ssize_t pread(int fd, void* buf, size_t count, off_t offset);
    void closeAll();
    size_t size() const;

private:
    static constexpr size_t kMaxFds = 64;
    mutable std::mutex mutex_;
    std::unordered_map<std::string, FdEntry> fds_;
};

}  // namespace vexel::utils

#endif  // VEXEL_UTILS_FILE_FD_HPP
