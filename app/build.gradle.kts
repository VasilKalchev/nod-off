import java.util.Properties

plugins {
    id("com.android.application")
}

// Release signing key, kept out of git. Without this file the release APK is left unsigned.
val keystoreFile = rootProject.file("keystore.properties")
val keystore = Properties().apply {
    if (keystoreFile.exists()) keystoreFile.inputStream().use { load(it) }
}

base {
    archivesName = "nod-off"
}

android {
    namespace = "io.github.vasilkalchev.nodoff"
    compileSdk = 36
    enableKotlin = false // Java only; otherwise the Kotlin library is packed into the APK

    defaultConfig {
        applicationId = "io.github.vasilkalchev.nodoff"
        minSdk = 30
        targetSdk = 30
        versionCode = 13
        versionName = "13.0"
    }

    signingConfigs {
        if (keystoreFile.exists()) {
            create("release") {
                storeFile = rootProject.file(keystore.getProperty("storeFile"))
                storePassword = keystore.getProperty("storePassword")
                keyAlias = keystore.getProperty("keyAlias")
                keyPassword = keystore.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("release")
        }
    }

    lint {
        // Google Play rule. The app is installed with adb on an Android 11 TV, not from Play.
        disable += "ExpiredTargetSdkVersion"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}
