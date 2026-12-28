import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

val sleutelMap = System.getenv("CORUNNER_SLEUTEL")?.let(::file)
val sleutel = Properties().apply {
    sleutelMap?.resolve("sleutel.properties")?.takeIf { it.exists() }?.inputStream()?.use { load(it) }
}

android {
    namespace = "nl.corunner.gsm"
    compileSdk = 37

    defaultConfig {
        // Zelfde id en sleutel als het horloge: anders laat Wear OS de twee niet met elkaar praten.
        applicationId = "nl.corunner"
        minSdk = 28
        targetSdk = 36
        // Telefoon en horloge delen een id en hebben dus elk hun eigen reeks nummers.
        versionCode = 100006
        versionName = "0.5.0"
        // Je eigen server voor de synchronisatie; een ander adres kan met -Pserver=...
        buildConfigField("String", "SERVER", "\"${findProperty("server") ?: "https://sport.klanke.be"}\"")
    }
    signingConfigs {
        if (!sleutel.isEmpty) create("vast") {
            storeFile = sleutelMap!!.resolve(sleutel.getProperty("storeFile"))
            storePassword = sleutel.getProperty("storePassword")
            keyAlias = sleutel.getProperty("keyAlias")
            keyPassword = sleutel.getProperty("keyPassword")
        }
    }
    buildTypes {
        val vast = signingConfigs.findByName("vast") ?: signingConfigs.getByName("debug")
        debug { signingConfig = vast }
        release {
            signingConfig = vast
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            // Echte telefoons zijn arm; x86 (enkel emulators) zou de app onnodig groot maken.
            ndk { abiFilters += if (hasProperty("emulator")) listOf("x86_64") else listOf("arm64-v8a", "armeabi-v7a") }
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
}

dependencies {
    implementation(project(":gedeeld"))
    implementation("androidx.core:core-ktx:1.19.1")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.11.0")
    implementation("androidx.compose.ui:ui:1.12.1")
    implementation("androidx.compose.foundation:foundation:1.12.1")
    implementation("androidx.compose.material3:material3:1.5.0")
    implementation("androidx.navigation:navigation-compose:2.10.2")
    implementation("org.maplibre.gl:android-sdk-opengl:13.8.1")
    implementation("com.google.android.gms:play-services-wearable:20.0.1")
}
