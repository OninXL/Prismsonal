plugins {
    id("com.android.application")
}

android {
    namespace = "com.oninxl.prismsonal"
    compileSdk = 37
    // Android 17 SDK is installed as platforms/android-37.0.
    compileSdkMinor = 0

    defaultConfig {
        applicationId = "com.oninxl.prismsonal"
        minSdk = 35
        targetSdk = 37
        versionCode = 5
        versionName = "0.5.0"
        resValue("string", "settings_version", "v${versionName}")
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // libxposed requires these files to remain at APK root: META-INF/xposed/...
    packaging {
        resources {
            merges += "META-INF/xposed/**"
        }
    }
}

// Preference 1.2.x 的旧传递依赖固定了 Kotlin JDK 兼容模块版本。
// 统一为 AGP 已使用的版本，避免 DEX 中出现重复 Kotlin 类。
configurations.configureEach {
    resolutionStrategy.force(
        "org.jetbrains.kotlin:kotlin-stdlib:1.8.22",
        "org.jetbrains.kotlin:kotlin-stdlib-jdk7:1.8.22",
        "org.jetbrains.kotlin:kotlin-stdlib-jdk8:1.8.22"
    )
}

dependencies {
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.fragment:fragment-ktx:1.8.6")
    implementation("androidx.preference:preference:1.2.1")

    // Modern LSPosed/libxposed API 102. It is supplied by LSPosed at runtime.
    compileOnly("io.github.libxposed:api:102.0.0")

    // 设置应用通过该服务把本地配置同步给 LSPosed 的远程配置组。
    implementation("io.github.libxposed:service:102.0.0")
}
