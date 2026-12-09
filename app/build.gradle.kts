import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

// Nessuna chiave entra nell'APK (le release sono pubbliche): Nuvio, IPTV e TMDB arrivano alla TV dalla
// pagina di configurazione. local.properties resta solo sul mini PC.
val localProperties = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) file.inputStream().use(::load)
}
fun local(name: String, default: String = ""): String =
    "\"" + localProperties.getProperty(name, default).trim().replace("\\", "\\\\").replace("\"", "\\\"") + "\""

android {
    namespace = "it.ron1n.tv"
    compileSdk = 36

    defaultConfig {
        applicationId = "it.ron1n.tv"
        minSdk = 30
        targetSdk = 36
        versionCode = 8
        versionName = "0.5.1"
        // La TV usa solo armeabi-v7a (Fire OS 8 a 32 bit): niente altre librerie native nell'APK.
        ndk { abiFilters += listOf("armeabi-v7a") }

    }

    // Sempre la stessa chiave (il debug.keystore del mini PC, montato da tools/gradle.sh):
    // un container nuovo ne creerebbe una diversa e la TV rifiuterebbe l'aggiornamento.
    signingConfigs {
        getByName("debug") {
            System.getenv("RON1N_DEBUG_KEYSTORE")?.takeIf { file(it).exists() }?.let { storeFile = file(it) }
        }
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
        // Robolectric scarica Android una volta sola nel volume di Gradle del container, non a ogni prova.
        unitTests.all { if (File("/gradle").isDirectory) it.systemProperty("user.home", "/gradle/home") }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Per ora firmata con la chiave di debug del mini PC: uso personale, installazione a mano.
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(project(":core"))
    implementation(libs.coroutines.android)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime)
    implementation(libs.androidx.lifecycle.viewmodel)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.tv.material)
    implementation(libs.zxing.core)
    implementation(libs.coil.compose)
    implementation(libs.coil.okhttp)
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.hls)
    implementation(libs.media3.ui)
    implementation(libs.nanohttpd)
    // Plugin di Nuvio: QuickJS (build di Nuvio), jsoup, gson e crypto-js come in ron1n-nuvio.
    implementation(files("libs/quickjs-kt-android-1.0.5-nuvio.aar"))
    implementation(libs.jsoup)
    implementation(libs.gson)
    implementation(libs.crypto.js)
    // Prove della navigazione col telecomando (Compose su JVM, senza TV né emulatore).
    testImplementation(platform(libs.compose.bom))
    debugImplementation(platform(libs.compose.bom))
    testImplementation(libs.junit)
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    // Motore torrent di Nuvio (lib-nuvio-engine-android 0.1.7 da ron1n-nuvio, solo armeabi-v7a).
    implementation(files("libs/nuvio-engine-0.1.7-armv7.aar"))
}
