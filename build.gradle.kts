plugins {
    alias(libs.plugins.agp.app) apply false
    alias(libs.plugins.agp.lib) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.compose.compiler) apply false
    alias(libs.plugins.lsplugin.cmaker)
}

cmaker {
    default {
        arguments.addAll(
            arrayOf(
                "-DANDROID_STL=c++_static",
            )
        )
        abiFilters("arm64-v8a")
    }
}

val androidCompileNdkVersion = libs.versions.ndk.get()
extra.set("androidCompileNdkVersion", androidCompileNdkVersion)

val managerVersionCode = System.getenv("VERSION_CODE")?.toIntOrNull()
    ?: project.findProperty("VERSION_CODE")?.toString()?.toIntOrNull()
    ?: 1
extra.set("managerVersionCode", managerVersionCode)

val managerVersionName = System.getenv("VERSION_NAME")
    ?: project.findProperty("VERSION_NAME")?.toString()
    ?: "0.1.0-alpha"
extra.set("managerVersionName", managerVersionName)
