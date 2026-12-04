plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

import java.io.File
import java.util.Properties

android {
    namespace = "HenryJayZ.CelSuite.Cellium"
    compileSdk = 34

    defaultConfig {
        // Application ID kept identical to the shipped releases so updates
        // install over the old app instead of side-by-side.
        applicationId = "HenryJayZ.CelSuite.Cellium"
        minSdk = 26
        targetSdk = 34
        // Version format YYM.DD.V (repo rule).
        versionCode = 26110602
        versionName = "2611.06.2"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            // Release signing comes from /opt/cellium-keystore.properties
            // (machine-local, NEVER committed). Without it, release builds
            // stay unsigned - debug builds are always debug-signed.
            val ksFile = File("/opt/cellium-keystore.properties")
            if (ksFile.exists()) {
                val ks = Properties()
                ksFile.inputStream().use { ks.load(it) }
                signingConfigs {
                    create("cellium") {
                        storeFile = file(ks.getProperty("storeFile"))
                        storePassword = ks.getProperty("storePassword")
                        keyAlias = ks.getProperty("keyAlias")
                        keyPassword = ks.getProperty("keyPassword")
                    }
                }
                signingConfig = signingConfigs.getByName("cellium")
            }
        }
        debug {
            applicationIdSuffix = ".debug"
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        buildConfig = true
        aidl = true
    }
    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.activity:activity-ktx:1.9.2")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.4")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    implementation("androidx.drawerlayout:drawerlayout:1.2.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("androidx.security:security-crypto:1.0.0")
    // Shizuku privileged API (13.1.5 verified on Maven Central).
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")
    // Headless launch tests (JVM, no emulator needed).
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.15.1")
}
