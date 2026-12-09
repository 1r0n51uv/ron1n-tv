import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

// Le chiavi di Nuvio stanno solo in local.properties sul mini PC, mai in git.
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
        versionCode = 4
        versionName = "0.4.0"

        buildConfigField("String", "NUVIO_SUPABASE_URL", local("NUVIO_SUPABASE_URL"))
        buildConfigField("String", "NUVIO_SUPABASE_ANON_KEY", local("NUVIO_SUPABASE_ANON_KEY"))
        buildConfigField("String", "NUVIO_DEVICE_LOGIN_WEB_BASE_URL", local("NUVIO_DEVICE_LOGIN_WEB_BASE_URL", "https://nuvio.tv/link"))
        buildConfigField("String", "NUVIO_TV_LOGIN_WEB_BASE_URL", local("NUVIO_TV_LOGIN_WEB_BASE_URL", "https://nuvio.tv/tv-login"))
    }

    // Sempre la stessa chiave (il debug.keystore del mini PC, montato da tools/gradle.sh):
    // un container nuovo ne creerebbe una diversa e la TV rifiuterebbe l'aggiornamento.
    signingConfigs {
        getByName("debug") {
            System.getenv("RON1N_DEBUG_KEYSTORE")?.takeIf { file(it).exists() }?.let { storeFile = file(it) }
        }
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
}
