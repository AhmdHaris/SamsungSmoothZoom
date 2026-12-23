import java.util.Properties
import org.gradle.api.GradleException
import org.gradle.api.tasks.Exec

plugins {
    id("com.android.application")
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
        versionCode = 17
        versionName = "0.5.0"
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

// Official Liquid Glass UI source is installed from its pinned shadcn registry bundle.
// This is deliberately part of the Android build graph: APK packaging cannot succeed
// with a placeholder page or a missing React/WebGL2 bundle.
val webUiDir = rootProject.file("web-ui")
val liquidGlassRequiredSources = listOf(
    // Every file in the official registry block: its barrel exports all public components,
    // so all dependencies must exist before TypeScript can resolve the barrel safely.
    "src/components/liquid-glass/controls/Checkbox.tsx",
    "src/components/liquid-glass/controls/Icon.tsx",
    "src/components/liquid-glass/controls/RangeSlider.tsx",
    "src/components/liquid-glass/controls/Switch.tsx",
    "src/components/liquid-glass/controls/glass/draw.ts",
    "src/components/liquid-glass/controls/glass/physics.ts",
    "src/components/liquid-glass/controls/glass/runtime.ts",
    "src/components/liquid-glass/controls/glass/tokens.ts",
    "src/components/liquid-glass/controls/glass/useGlassCanvas.ts",
    "src/components/liquid-glass/controls/shared.ts",
    "src/components/liquid-glass/dom-snapshot.ts",
    "src/components/liquid-glass/engine.ts",
    "src/components/liquid-glass/glass-accordion.tsx",
    "src/components/liquid-glass/glass-action-button.tsx",
    "src/components/liquid-glass/glass-badge.tsx",
    "src/components/liquid-glass/glass-button-group.tsx",
    "src/components/liquid-glass/glass-button.tsx",
    "src/components/liquid-glass/glass-card.tsx",
    "src/components/liquid-glass/glass-counter.tsx",
    "src/components/liquid-glass/glass-date-reel.tsx",
    "src/components/liquid-glass/glass-dialog.tsx",
    "src/components/liquid-glass/glass-dropdown-menu.tsx",
    "src/components/liquid-glass/glass-gather.ts",
    "src/components/liquid-glass/glass-input.tsx",
    "src/components/liquid-glass/glass-layer.tsx",
    "src/components/liquid-glass/glass-lens.tsx",
    "src/components/liquid-glass/glass-menu.tsx",
    "src/components/liquid-glass/glass-popover.tsx",
    "src/components/liquid-glass/glass-popup.tsx",
    "src/components/liquid-glass/glass-search.tsx",
    "src/components/liquid-glass/glass-select.tsx",
    "src/components/liquid-glass/glass-slide-to-confirm.tsx",
    "src/components/liquid-glass/glass-sweep.ts",
    "src/components/liquid-glass/glass-tabs.tsx",
    "src/components/liquid-glass/glass-toast.tsx",
    "src/components/liquid-glass/glass-wave-model.ts",
    "src/components/liquid-glass/glass-wave-renderer.ts",
    "src/components/liquid-glass/index.ts"
).map(webUiDir::resolve)
val packagedLiquidGlassDir = layout.projectDirectory.dir("src/main/assets/liquidglass")
val isWindowsHost = System.getProperty("os.name").startsWith("Windows", ignoreCase = true)

fun npmCommand(vararg args: String): List<String> = if (isWindowsHost) {
    listOf("cmd", "/c", "npm.cmd", *args)
} else {
    listOf("npm", *args)
}

fun npxCommand(vararg args: String): List<String> = if (isWindowsHost) {
    listOf("cmd", "/c", "npx.cmd", *args)
} else {
    listOf("npx", *args)
}

val installLiquidGlassNpmDependencies = tasks.register<Exec>("installLiquidGlassNpmDependencies") {
    group = "liquid glass"
    description = "Install the React, Vite, Tailwind and Liquid Glass runtime dependencies declared by package.json."
    workingDir = webUiDir
    commandLine(npmCommand("install", "--no-audit", "--no-fund"))
    inputs.file(webUiDir.resolve("package.json"))
    inputs.file(webUiDir.resolve("components.json"))
    outputs.dir(webUiDir.resolve("node_modules"))
}

val installOfficialLiquidGlassComponents = tasks.register<Exec>("installOfficialLiquidGlassComponents") {
    group = "liquid glass"
    description = "Install the official Liquid Glass v3.4 component sources from the project registry URL."
    dependsOn(installLiquidGlassNpmDependencies)
    workingDir = webUiDir
    commandLine(
        npxCommand(
            "--yes",
            "shadcn@4.24.1",
            "add",
            "https://liquidglass.onemorethink.dev/r/liquid-glass.json",
            "--yes",
            "--overwrite"
        )
    )
    onlyIf("Install the complete official registry block when any registry source file is missing") {
        liquidGlassRequiredSources.any { !it.isFile }
    }
    outputs.files(liquidGlassRequiredSources)
}

val buildLiquidGlassUi = tasks.register<Exec>("buildLiquidGlassUi") {
    group = "liquid glass"
    description = "Compile the official Liquid Glass React UI and package its WebGL2 assets into the Android app."
    dependsOn(installOfficialLiquidGlassComponents)
    workingDir = webUiDir
    commandLine(npmCommand("run", "build"))
    inputs.dir(webUiDir.resolve("src"))
    inputs.file(webUiDir.resolve("index.html"))
    inputs.file(webUiDir.resolve("vite.config.ts"))
    inputs.file(webUiDir.resolve("tsconfig.json"))
    inputs.file(webUiDir.resolve("package.json"))
    inputs.file(webUiDir.resolve("components.json"))
    outputs.dir(packagedLiquidGlassDir)
    doLast {
        val index = packagedLiquidGlassDir.file("index.html").asFile
        val bundledAssets = packagedLiquidGlassDir.asFileTree.matching {
            include("assets/**/*.js", "assets/**/*.css")
        }.files
        val hasJavaScript = bundledAssets.any { it.extension.equals("js", ignoreCase = true) }
        val hasStylesheet = bundledAssets.any { it.extension.equals("css", ignoreCase = true) }
        if (!index.isFile || index.length() < 200L || !hasJavaScript || !hasStylesheet) {
            throw GradleException(
                "Liquid Glass UI build is incomplete. Expected index.html plus bundled JavaScript and CSS in " +
                    "app/src/main/assets/liquidglass/. APK packaging is blocked."
            )
        }
    }
}

tasks.named("preBuild").configure {
    dependsOn(buildLiquidGlassUi)
}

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

    // Native Android host and secure local asset origin for the React UI.
    implementation("androidx.activity:activity:1.13.0")
    implementation("androidx.core:core:1.19.1")
    implementation("androidx.webkit:webkit:1.14.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20261213")
}
