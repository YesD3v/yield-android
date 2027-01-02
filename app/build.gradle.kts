// SPDX-FileCopyrightText: 2026 YesD3v
// SPDX-License-Identifier: LicenseRef-Yield-1.0

import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

fun properties(name: String) = Properties().apply { rootProject.file(name).takeIf { it.exists() }?.inputStream()?.use { load(it) } }

// Build files can live outside of a synced folder: yield.build in local.properties says where.
properties("local.properties").getProperty("yield.build")?.let { layout.buildDirectory.set(file("$it/app")) }

/** The license and the notices are shown in the app (Settings, About): the ones from this repository. */
abstract class Legal : DefaultTask() {
    @get:InputFile abstract val license: RegularFileProperty
    @get:InputFile abstract val notices: RegularFileProperty
    @get:OutputDirectory abstract val out: DirectoryProperty
    @TaskAction fun put() {
        val to = out.get().dir("legal").asFile.apply { mkdirs() }
        license.get().asFile.copyTo(to.resolve("license.txt"), true)
        notices.get().asFile.copyTo(to.resolve("notices.txt"), true)
    }
}

// Dated, like the desktop app's: 2026.12.24 (a second one that day: 2026.12.24.2). YIELD_VERSION says so without changing it here.
val version = System.getenv("YIELD_VERSION") ?: "2026.12.24"
val parts = version.split('.').map { it.toInt() }

android {
    namespace = "com.yesd3v.yieldmusic"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "com.yesd3v.yield"
        minSdk = 26
        targetSdk = 36
        versionCode = ((parts[0] * 100 + parts[1]) * 100 + parts[2]) * 100 + (parts.getOrNull(3) ?: 0)
        versionName = version
        manifestPlaceholders["appLabel"] = "Yield"
    }

    // A key of its own, once there is one (keystore.properties, not in git). Until then it's this PC's debug key.
    val keys = properties("keystore.properties")
    signingConfigs {
        if (keys.isNotEmpty()) create("yield") {
            storeFile = file(keys.getProperty("storeFile"))
            storePassword = keys.getProperty("storePassword")
            keyAlias = keys.getProperty("keyAlias")
            keyPassword = keys.getProperty("keyPassword")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("yield") ?: signingConfigs.getByName("debug")
        }
        // As quick as the release, but built without shrinking: for trying things out.
        create("dev") {
            initWith(getByName("release"))
            isMinifyEnabled = false
            isShrinkResources = false
            versionNameSuffix = " dev"
            manifestPlaceholders["appLabel"] = "Yield Dev"
            // A second copy next to the one that's used, with a library of its own: YIELD_BESIDE=pictures
            System.getenv("YIELD_BESIDE")?.let { applicationIdSuffix = ".$it" }
            matchingFallbacks += "release"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources.excludes += setOf("META-INF/{AL2.0,LGPL2.1}", "META-INF/DEPENDENCIES", "META-INF/*.kotlin_module", "META-INF/*.version", "kotlin/**", "DebugProbesKt.bin")
    }

    testOptions { unitTests.isReturnDefaultValues = true }
}

androidComponents {
    onVariants { v ->
        val legal = tasks.register<Legal>("legal${v.name.replaceFirstChar { it.uppercase() }}") {
            license = rootProject.file("LICENSE")
            notices = rootProject.file("THIRD-PARTY-NOTICES.txt")
        }
        v.sources.assets?.addGeneratedSourceDirectory(legal, Legal::out)
        if (v.name == "dev") v.outputs.forEach { it.outputFileName.set("Yield Dev.apk") }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.animation)

    implementation(libs.media3.exoplayer)
    implementation(libs.media3.session)

    implementation(libs.coil.compose)
    implementation(libs.coil.okhttp)
    implementation(libs.okhttp)

    testImplementation(libs.junit)
}
