plugins {
    id("com.android.application")
    id("com.chaquo.python")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.heplus.studio"
    compileSdk = 35

    compileOptions {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

    kotlinOptions {
    jvmTarget = "17"
}

    defaultConfig {
        applicationId = "com.heplus.studio.test"
        minSdk = 24
        targetSdk = 35
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64") }
        versionCode = 2
        versionName = "0.2.0"
    }

    buildFeatures { buildConfig = true }
}

chaquopy {
    defaultConfig {
        version = "3.11"
    }
}
