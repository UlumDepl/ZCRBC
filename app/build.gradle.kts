@file:Suppress("UnstableApiUsage")

import java.io.File

plugins {
    alias(libs.plugins.agp.app)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.compose.compiler)
}

val managerVersionCode = rootProject.extra.get("managerVersionCode") as Int
val managerVersionName = rootProject.extra.get("managerVersionName") as String

val ksFileProp = project.findProperty("KEYSTORE_FILE")?.toString() ?: System.getenv("KEYSTORE_FILE")
val ksPassProp = project.findProperty("KEYSTORE_PASSWORD")?.toString() ?: System.getenv("KEYSTORE_PASSWORD")
val kAliasProp = project.findProperty("KEY_ALIAS")?.toString() ?: System.getenv("KEY_ALIAS")
val kPassProp = project.findProperty("KEY_PASSWORD")?.toString() ?: System.getenv("KEY_PASSWORD")
val hasReleaseSigning = !ksFileProp.isNullOrBlank() &&
    !ksPassProp.isNullOrBlank() &&
    !kAliasProp.isNullOrBlank() &&
    !kPassProp.isNullOrBlank()

android {
    namespace = "com.pikoforge.vexel"
    compileSdk = 37
    buildToolsVersion = "37.0.0"
    ndkVersion = libs.versions.ndk.get()

    defaultConfig {
        applicationId = "com.pikoforge.vexel"
        minSdk = 26
        targetSdk = 37
        versionCode = managerVersionCode
        versionName = managerVersionName

        ndk {
            abiFilters += listOf("arm64-v8a")
        }

        externalNativeBuild {
            cmake {
                arguments += "-DANDROID_STL=c++_static"
            }
        }
    }

    lint {
        abortOnError = true
        checkReleaseBuilds = false
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    signingConfigs {
        create("release") {
            if (hasReleaseSigning) {
                val ksPath = ksFileProp!!
                val resolvedKs = project.file(ksPath)
                storeFile = if (resolvedKs.exists()) resolvedKs else rootProject.file(ksPath)
                storePassword = ksPassProp
                keyAlias = kAliasProp
                keyPassword = kPassProp
                enableV1Signing = false
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    buildFeatures {
        aidl = true
        buildConfig = true
        compose = true
        prefab = false
    }

    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
        resources {
            excludes += "META-INF/*.version"
            excludes += "DebugProbesKt.bin"
            excludes += "kotlin-tooling-metadata.json"
        }
    }

    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
        }
    }

    bundle {
        language {
            enableSplit = false
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21)
    }
}

androidComponents {
    onVariants { variant ->
        val capName = variant.name.replaceFirstChar { it.uppercase() }
        val apkDir = layout.buildDirectory.dir("outputs/apk/${variant.name}")
        val targetName = "Vexel_${managerVersionName}_${managerVersionCode}-${variant.name}.apk"
        tasks.matching { it.name == "package$capName" }.configureEach {
            doLast {
                val dir = apkDir.get().asFile
                dir.listFiles()?.forEach { file ->
                    if (file.isFile && file.extension == "apk" && !file.name.endsWith("-unsigned.apk") && file.name != targetName) {
                        val dest = File(dir, targetName)
                        if (dest.exists()) dest.delete()
                        file.renameTo(dest)
                    }
                }
            }
        }
    }
}

dependencies {
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.navigation.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)

    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
    testImplementation(libs.junit)

    implementation(libs.androidx.lifecycle.process)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)

    implementation(libs.com.github.topjohnwu.libsu.core)
    implementation(libs.com.github.topjohnwu.libsu.service)
    implementation(libs.com.github.topjohnwu.libsu.io)

    implementation(libs.shizuku.api)
    implementation(libs.shizuku.provider)

    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.serialization.json)
}
