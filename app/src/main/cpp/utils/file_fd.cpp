#include "utils/file_fd.hpp"

#include <cerrno>
#include <cstdio>
#include <cstring>
#include <fcntl.h>
#include <string>
#include <sys/stat.h>
#include <unistd.h>

namespace vexel::utils {

namespace {

constexpr size_t kMaxReadBytes = 65536;

void TrimWhitespace(std::string& s) {
    size_t start = 0;
    while (start < s.size() && (s[start] == ' ' || s[start] == '\t' ||
                                s[start] == '\n' || s[start] == '\r' ||
                                s[start] == '\f' || s[start] == '\v')) {
        ++start;
    }
    size_t end = s.size();
    while (end > start && (s[end - 1] == ' ' || s[end - 1] == '\t' ||
                           s[end - 1] == '\n' || s[end - 1] == '\r' ||
                           s[end - 1] == '\f' || s[end - 1] == '\v')) {
        --end;
    }
    s = s.substr(start, end - start);
}

}  // namespace

bool PathExists(const std::string& path) {
    if (!IsPathSafe(path)) {
        return false;
    }
    struct stat st{};
    return ::stat(path.c_str(), &st) == 0;
}

bool DirectoryExists(const std::string& path) {
    if (!IsPathSafe(path)) {
        return false;
    }
    struct stat st{};
    return ::stat(path.c_str(), &st) == 0 && S_ISDIR(st.st_mode);
}

ReadResult ReadNode(const std::string& path) {
    ReadResult result;

    if (!IsPathSafe(path)) {
        result.error_code = EINVAL;
        result.status = ReadStatus::DENIED;
        return result;
    }
    if (!IsAllowedPath(path) && !IsPlatformGpuUtilPath(path)) {
        result.error_code = EACCES;
        result.status = ReadStatus::DENIED;
        return result;
    }

    int fd = ::open(path.c_str(), O_RDONLY | O_CLOEXEC);
    if (fd < 0) {
        result.error_code = errno;
        result.status = ClassifyError(errno);
        return result;
    }

    std::string buffer;
    buffer.reserve(4096);
    char chunk[4096];
    off_t offset = 0;
    ssize_t n = 0;
    while (buffer.size() < kMaxReadBytes) {
        size_t remaining = kMaxReadBytes - buffer.size();
        size_t to_read = remaining < sizeof(chunk) ? remaining : sizeof(chunk);
        n = ::pread(fd, chunk, to_read, offset);
        if (n <= 0) {
            break;
        }
        buffer.append(chunk, static_cast<size_t>(n));
        offset += n;
    }
    const int saved_errno = errno;
    ::close(fd);

    if (n < 0 && buffer.empty()) {
        result.error_code = saved_errno;
        result.status = ClassifyError(saved_errno);
        return result;
    }

    TrimWhitespace(buffer);
    result.content = std::move(buffer);
    result.ok = true;
    result.status = ReadStatus::OK;
    return result;
}

PersistentFdPool::~PersistentFdPool() {
    closeAll();
}

int PersistentFdPool::openOrGet(const std::string& path) {
    if (!IsPathSafe(path)) {
        return -1;
    }
    if (!IsAllowedPath(path) && !IsPlatformGpuUtilPath(path)) {
        return -1;
    }

    std::lock_guard<std::mutex> lock(mutex_);
    auto it = fds_.find(path);
    if (it != fds_.end() && it->second.fd >= 0) {
        return it->second.fd;
    }

    if (fds_.size() >= kMaxFds) {
        return -1;
    }

    int fd = ::open(path.c_str(), O_RDONLY | O_CLOEXEC);
    if (fd < 0) {
        return -1;
    }

    FdEntry entry;
    entry.fd = fd;
    entry.path = path;
    entry.owner = true;
    fds_.emplace(path, std::move(entry));
    return fd;
}

ssize_t PersistentFdPool::pread(int fd, void* buf, size_t count, off_t offset) {
    return ::pread(fd, buf, count, offset);
}

void PersistentFdPool::closeAll() {
    std::lock_guard<std::mutex> lock(mutex_);
    fds_.clear();
}

size_t PersistentFdPool::size() const {
    std::lock_guard<std::mutex> lock(mutex_);
    return fds_.size();
}

}  // namespace vexel::utils
