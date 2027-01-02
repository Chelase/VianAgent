import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
}

// 发布签名材料只在本机与 CI secrets 里，仓库不存私钥也不存口令。
// 也支持环境变量（CI 用），键名与 keystore.properties 一致：storeFile/storePassword/keyAlias/keyPassword
val keystoreProps = Properties().apply {
    val file = rootProject.file("keystore.properties")
    if (file.isFile) file.inputStream().use { load(it) }
}

fun signingSecret(name: String): String? =
    (
        keystoreProps.getProperty(name)
            ?: System.getenv("VIAN_SIGNING_" + name.uppercase())
        )?.takeIf { it.isNotBlank() }

val releaseKeystoreFile = signingSecret("storeFile")?.let { rootProject.file(it) }
val releaseSigningReady = releaseKeystoreFile?.isFile == true &&
    signingSecret("storePassword") != null &&
    signingSecret("keyAlias") != null

val versionProps = Properties().apply {
    val file = rootProject.file("version.properties")
    if (file.isFile) file.inputStream().use { load(it) }
}
val defaultVersionCode = versionProps.getProperty("VERSION_CODE")?.toIntOrNull() ?: 10901
val defaultVersionName = versionProps.getProperty("VERSION_NAME")?.takeIf { it.isNotBlank() } ?: "1.9.1"

// 版本号优先由发布流程注入（-PVERSION_CODE / -PVERSION_NAME），本地不传时取 version.properties 保底，
// 避免本地签名包回退到 versionCode=1 导致覆盖安装触发 INSTALL_FAILED_VERSION_DOWNGRADE 被迫卸载清数据。
val releaseVersionCode = providers.gradleProperty("VERSION_CODE").orNull?.toIntOrNull() ?: defaultVersionCode
val releaseVersionName = providers.gradleProperty("VERSION_NAME").orNull ?: defaultVersionName

android {
    namespace = "com.vian.agent"
    compileSdk {
        version = release(36) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = "com.vian.agent"
        minSdk = 28
        targetSdk = 36
        versionCode = releaseVersionCode
        versionName = releaseVersionName

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // 同时覆盖 ARM64 和 x86_64 车机。
        ndk {
            abiFilters += listOf("arm64-v8a", "x86_64")
        }
    }

    // 终端 PTY（app/src/main/cpp/pty.c）；本机仅装了这一个 NDK，显式钉住
    ndkVersion = "27.2.12479018"

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    signingConfigs {
        if (releaseSigningReady) {
            create("release") {
                storeFile = releaseKeystoreFile
                storePassword = signingSecret("storePassword")
                keyAlias = signingSecret("keyAlias")
                keyPassword = signingSecret("keyPassword") ?: signingSecret("storePassword")
            }
        }
    }

    buildTypes {
        debug {
            // 与发布包并存：包名加 .debug 后缀，签名用本机 debug keystore，
            // 这样车上可以同时留着正式版日常用、debug 版做断点与 Apply Changes。
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
            manifestPlaceholders["appLabel"] = "Vian Debug"
        }
        release {
            optimization {
                enable = false
            }
            manifestPlaceholders["appLabel"] = "@string/app_name"
            if (releaseSigningReady) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }
    buildFeatures {
        compose = true
    }
    // android.car 是 SDK 平台包里的可选库（Android 10 Rev 5 起），官方样例同样用这一行：
    // 编译期拿到类型检查，运行时用设备上的真实现，不打进 APK。
    useLibrary("android.car", false)

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

// 缺签名就拒绝出包：未签名 APK 装不上车机。配置期就拦，不占任务图也不破坏配置缓存。
val releaseBuildRequested = project.gradle.startParameter.taskNames.any {
    val leaf = it.substringAfterLast(':').lowercase()
    (leaf.startsWith("assemble") || leaf.startsWith("bundle")) && leaf.endsWith("release")
}
if (releaseBuildRequested && !releaseSigningReady) {
    throw GradleException(
        "缺少发布签名材料：需要 keystore.properties 或 VIAN_SIGNING_* 环境变量" +
            "（storeFile/storePassword/keyAlias[/keyPassword]）。" +
            "生产包必须签名，不产出装不上的未签名 APK。",
    )
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.lifecycle.viewmodel.ktx)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.okhttp)
    implementation(libs.androidx.datastore.preferences)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    androidTestImplementation(libs.androidx.test.rules)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
