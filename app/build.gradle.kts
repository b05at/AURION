plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val buildNumber = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()

android {
    // Lint kann die mit Java 25 gebauten LiteRT-LM-Klassen nicht lesen
    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }
    namespace = "cc.szakacs.aurion"
    compileSdk = 35

    defaultConfig {
        applicationId = "cc.szakacs.aurion"
        minSdk = 28
        targetSdk = 35
        versionCode = buildNumber
        versionName = "1.0.$buildNumber"
        ndk { abiFilters += listOf("arm64-v8a") }
    }

    signingConfigs {
        create("aurion") {
            storeFile = rootProject.file("keystore/aurion.jks")
            storePassword = "aurion2026"
            keyAlias = "aurion"
            keyPassword = "aurion2026"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("aurion")
        }
        debug {
            signingConfig = signingConfigs.getByName("aurion")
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
        resources.excludes += setOf(
            "/META-INF/{AL2.0,LGPL2.1}",
            "META-INF/versions/9/OSGI-INF/MANIFEST.MF",
            "META-INF/INDEX.LIST",
            "META-INF/DEPENDENCIES",
            "META-INF/LICENSE*",
            "META-INF/NOTICE*",
            "META-INF/BCKEY.*",
        )
        jniLibs.useLegacyPackaging = false
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    // Lokales LLM (on-device)
    implementation("com.google.mediapipe:tasks-genai:0.10.27")
    // LiteRT-LM: Googles neue On-Device-LLM-Laufzeit (Gemma 4, .litertlm)
    implementation("com.google.ai.edge.litertlm:litertlm-android:latest.release")
    // MPImage/BitmapImageBuilder für Bild-Eingaben (Gemma 3n)
    implementation("com.google.mediapipe:tasks-core:0.10.21")

    // On-Device Texterkennung + Objekterkennung (gebündelte Modelle, offline)
    implementation("com.google.mlkit:text-recognition:16.0.1")
    implementation("com.google.mlkit:image-labeling:17.0.9")

    // Natürliche Offline-Stimmen (Piper/VITS) + Whisper-Spracherkennung
    // Die AAR wird im CI-Build von den sherpa-onnx-Releases geladen (siehe .github/workflows/build.yml)
    implementation(files("libs/sherpa-onnx-1.13.7.aar"))
    implementation("org.apache.commons:commons-compress:1.27.1")

    // Android Auto (Car App Library)
    implementation("androidx.media:media:1.7.0")
    // Wear OS: Erinnerungen zur Uhr synchronisieren
    implementation("com.google.android.gms:play-services-wearable:19.0.0")
    // Uhren-App vom Handy aus installieren: ADB über WLAN inkl. Kopplung
    implementation("com.github.MuntashirAkon:libadb-android:3.1.1")
    implementation("org.conscrypt:conscrypt-android:2.5.3")
    implementation("org.bouncycastle:bcpkix-jdk15to18:1.81")
}
