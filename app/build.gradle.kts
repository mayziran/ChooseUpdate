plugins {
    id("com.android.application")
}

android {
    namespace = "io.github.mayziran.chooseupdate"
    compileSdk = 37

    defaultConfig {
        applicationId = "io.github.mayziran.chooseupdate"
        minSdk = 28
        targetSdk = 34
        versionCode = 1
        versionName = "1.0"
    }

    buildFeatures {
        buildConfig = true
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
}


dependencies {
    // Official modern Xposed API 102; supplied by LSPosed at runtime.
    compileOnly("io.github.libxposed:api:102.0.0")
    // Aurora Play Store API, GPL-3.0-or-later; same dependency Trove uses.
    implementation("com.auroraoss:gplayapi:4.0.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.11.0")
}
