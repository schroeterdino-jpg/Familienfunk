plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Versionsnummer: auf GitHub die Bau-Nummer, lokal 1
val buildNr = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()

android {
    namespace = "de.familienfunk.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "de.familienfunk.app"
        minSdk = 26
        targetSdk = 35
        versionCode = buildNr
        versionName = "1.$buildNr"
    }

    signingConfigs {
        create("familie") {
            // Fester Schlüssel, damit Updates über die alte Version drüber installiert werden können
            storeFile = file("familienfunk.keystore")
            storePassword = "familienfunk"
            keyAlias = "familienfunk"
            keyPassword = "familienfunk"
        }
    }

    buildTypes {
        getByName("debug") {
            signingConfig = signingConfigs.getByName("familie")
        }
        getByName("release") {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("familie")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true }
}

dependencies {
    val bom = platform("androidx.compose:compose-bom:2024.10.01")
    implementation(bom)
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.exifinterface:exifinterface:1.3.7")
    val kamera = "1.4.0"
    implementation("androidx.camera:camera-camera2:$kamera")
    implementation("androidx.camera:camera-lifecycle:$kamera")
    implementation("androidx.camera:camera-view:$kamera")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
