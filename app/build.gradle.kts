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
        versionCode = 1
        versionName = "0.1.0"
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

dependencies {
    // Modern LSPosed/libxposed API 102. It is supplied by LSPosed at runtime.
    compileOnly("io.github.libxposed:api:102.0.0")
}
