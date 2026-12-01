import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

android {
    namespace = "se.skrivapp"
    compileSdk = 36

    defaultConfig {
        applicationId = "se.skrivapp"
        minSdk = 26
        targetSdk = 36
        // Byggnummer från GitHub Actions – används av uppdateringsfunktionen.
        val build = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1
        versionCode = build
        versionName = "0.1.$build"
        buildConfigField("String", "UPDATE_REPO", "\"Markisolering/Skrivapp\"")
    }

    signingConfigs {
        // Samma nyckel i alla byggen, annars kan Android inte installera uppdateringar
        // ovanpå den gamla versionen. Repot är privat; flytta gärna nyckeln till
        // GitHub Secrets om repot någon gång görs publikt.
        create("skrivapp") {
            storeFile = file("skrivapp.keystore")
            storePassword = "skrivapp"
            keyAlias = "skrivapp"
            keyPassword = "skrivapp"
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("skrivapp")
        }
        release {
            // R8 är avstängt: Anthropic-SDK:n använder Jackson/reflektion.
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("skrivapp")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += setOf(
                "/META-INF/{AL2.0,LGPL2.1}",
                "META-INF/DEPENDENCIES",
                "META-INF/LICENSE*",
                "META-INF/NOTICE*",
                "META-INF/INDEX.LIST",
                "META-INF/versions/9/OSGI-INF/MANIFEST.MF",
            )
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2026.06.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended:1.7.8")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")

    implementation("androidx.activity:activity-compose:1.12.4")
    implementation("androidx.navigation:navigation-compose:2.9.8")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.4")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.4")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.10.0")

    // Claude (Anthropic) – officiell SDK
    implementation("com.anthropic:anthropic-java:3.15.0")
    // HTTP för OpenAI-kompatibla API:er, ElevenLabs m.m.
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    // Bildvisning
    implementation("io.coil-kt.coil3:coil-compose:3.3.0")
    // Bakgrundsoskärpa för glas-designen
    implementation("dev.chrisbanes.haze:haze:1.7.1")
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
    // Skärmbilder av UI:t på JVM (körs bara med SCREENSHOTS=1).
    testImplementation("org.robolectric:robolectric:4.18.1")
    testImplementation(platform("androidx.compose:compose-bom:2026.06.01"))
    testImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
