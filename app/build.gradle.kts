import java.util.Properties
import org.gradle.api.GradleException

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

val releaseSigningFile = rootProject.file("signing.properties")
val releaseSigningProperties = Properties().apply {
    if (releaseSigningFile.isFile) {
        releaseSigningFile.inputStream().use { input -> load(input) }
    }
}
val releaseStorePath = releaseSigningProperties.getProperty("storeFile")?.trim()?.takeIf { it.isNotEmpty() }
val releaseStorePassword = releaseSigningProperties.getProperty("storePassword")?.takeIf { it.isNotBlank() }
val releaseKeyAlias = releaseSigningProperties.getProperty("keyAlias")?.takeIf { it.isNotBlank() }
val releaseKeyPassword = releaseSigningProperties.getProperty("keyPassword")?.takeIf { it.isNotBlank() }
val releaseStoreFile = releaseStorePath?.let { rootProject.file(it) }
val releaseStoreType = releaseSigningProperties.getProperty("storeType")?.trim()?.takeIf { it.isNotEmpty() } ?: "JKS"
val releaseSigningValues = listOf(releaseStorePath, releaseStorePassword, releaseKeyAlias, releaseKeyPassword)
val releaseSigningHasPlaceholders = releaseSigningValues.any { it?.startsWith("REPLACE_WITH_") == true }
val releaseSigningReady = releaseSigningFile.isFile &&
    releaseStoreFile?.isFile == true &&
    releaseStorePassword != null &&
    releaseKeyAlias != null &&
    releaseKeyPassword != null &&
    !releaseSigningHasPlaceholders

if (releaseSigningFile.exists() && !releaseSigningReady) {
    throw GradleException(
        "signing.properties exists but release signing is incomplete. " +
            "Check storeFile, storePassword, keyAlias, keyPassword, remove all REPLACE_WITH_ placeholders, " +
            "and confirm that the keystore file exists."
    )
}

android {
    namespace = "dev.haris.smoothzoom"
    compileSdk {
        version = release(37) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = "dev.haris.smoothzoom"
        minSdk = 26
        targetSdk = 36
        versionCode = 29
        versionName = "0.5.6-material-container-delete-alert"
    }

    signingConfigs {
        if (releaseSigningReady) {
            create("release") {
                storeFile = releaseStoreFile
                storeType = releaseStoreType
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = if (releaseSigningReady) signingConfigs.getByName("release") else null
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        debug {
            isMinifyEnabled = false
        }
    }
}

// Native Compose is the only application UI renderer. There is no WebView/React/npm task
// in the Android build graph; all UI dependencies are pinned Maven artifacts.

// Guard every release packaging entry point. This prevents direct invocation of
// packageRelease or bundleRelease from creating an unsigned user-facing artifact.
tasks.matching { it.name in setOf("assembleRelease", "packageRelease", "bundleRelease") }.configureEach {
    doFirst {
        if (!releaseSigningReady) {
            throw GradleException(
                "Release signing is not configured. Follow docs/RELEASE-SIGNING.md; " +
                    "unsigned Release APK/AAB artifacts are intentionally blocked."
            )
        }
    }
}

dependencies {
    // Supplied by the installed LSPosed/libxposed framework at runtime.
    compileOnly("io.github.libxposed:api:102.0.0")
    // Module-app side service API for the read/write half of libxposed remote preferences.
    implementation("io.github.libxposed:service:102.0.0")

    // Native Android host and Jetpack Compose runtime alignment.
    implementation("androidx.activity:activity:1.13.0")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.core:core:1.19.1")
    implementation(platform("androidx.compose:compose-bom:2026.02.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.animation:animation")

    // Pinned Mochi 0.8.5 native design system, iOS look and bundled Lucide icons.
    implementation("io.github.feice11:mochi-compose:0.8.5")
    implementation("io.github.feice11:mochi-ios:0.8.5")
    implementation("io.github.feice11:mochi-icons:0.8.5")
    implementation("org.jetbrains.kotlinx:kotlinx-collections-immutable:0.5.2")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20261213")
}
