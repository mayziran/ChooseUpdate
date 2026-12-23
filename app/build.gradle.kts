import java.util.Properties

plugins {
    id("com.android.application")
}

val signingProps = Properties().apply {
    val file = rootProject.file("keystore.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}

fun signingValue(env: String, prop: String): String? =
    (signingProps.getProperty(prop) ?: System.getenv(env))?.takeIf { it.isNotBlank() }

val storePath = signingValue("KEYSTORE_PATH", "storeFile")
val storePasswordValue = signingValue("KEYSTORE_PASSWORD", "storePassword")
val keyAliasValue = signingValue("KEY_ALIAS", "keyAlias")
val keyPasswordValue = signingValue("KEY_PASSWORD", "keyPassword")
val hasSigning = listOf(storePath, storePasswordValue, keyAliasValue, keyPasswordValue)
    .all { !it.isNullOrBlank() }

android {
    namespace = "io.github.mayziran.chooseupdate"
    compileSdk = 37

    defaultConfig {
        applicationId = "io.github.mayziran.chooseupdate"
        minSdk = 28
        targetSdk = 34
        versionCode = 2
        versionName = "1.0.1"
    }

    buildFeatures {
        buildConfig = true
    }

    signingConfigs {
        if (hasSigning) {
            create("release") {
                storeFile = rootProject.file(storePath!!)
                storePassword = storePasswordValue
                keyAlias = keyAliasValue
                keyPassword = keyPasswordValue
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            if (hasSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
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
