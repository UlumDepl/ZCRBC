# CMake minimum version required for the native library.
cmake_minimum_required(VERSION 3.18.1)

project("vexelcore")

# Shared library vexelcore (libvexelcore.so).
# STL is configured via ANDROID_STL=c++_static from Gradle/CMaker toolchain.
add_library(
        vexelcore
        SHARED
        jni_bridge.cpp
        utils/file_fd.cpp
        core/sysfs_reader.cpp
        core/proc_stat_reader.cpp
        core/thermal_reader.cpp
)

target_include_directories(vexelcore
        PRIVATE .
        PRIVATE utils
        PRIVATE core)

# Link the Android log library for native logging.
find_library(log-lib log)
target_link_libraries(vexelcore ${log-lib})

# Compile flags: warnings, return-type errors, optimisation, C++17.
target_compile_features(vexelcore PRIVATE cxx_std_17)
target_compile_options(vexelcore PRIVATE
        -Wall
        -Wextra
        -Werror=return-type
        -O2)

# Explicit 16 KB page-size ELF alignment for Android 15+ devices.
target_link_options(vexelcore PRIVATE "-Wl,-z,max-page-size=16384")
