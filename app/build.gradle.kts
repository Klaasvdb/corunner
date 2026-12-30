import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Ondertekensleutel: staat buiten git. CORUNNER_SLEUTEL wijst naar de map met sleutel.properties.
val sleutelMap = System.getenv("CORUNNER_SLEUTEL")?.let(::file)
val sleutel = Properties().apply {
    sleutelMap?.resolve("sleutel.properties")?.takeIf { it.exists() }?.inputStream()?.use { load(it) }
}

android {
    namespace = "nl.corunner"
    compileSdk = 37

    defaultConfig {
        applicationId = "nl.corunner"
        minSdk = 30
        targetSdk = 36
        versionCode = 10
        versionName = "0.6.1"
        // Hier zoekt het horloge nieuwe versies, zonder aanmelden; de repo moet dus openbaar zijn.
        buildConfigField("String", "UPDATES", "\"${findProperty("updates") ?: "https://github.com/Klaasvdb/corunner"}\"")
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
        // Allebei met dezelfde sleutel, zodat elke versie over de vorige heen kan.
        val vast = signingConfigs.findByName("vast") ?: signingConfigs.getByName("debug")
        debug { signingConfig = vast }
        release {
            signingConfig = vast
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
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
    implementation("com.google.android.gms:play-services-wearable:20.0.1")
    implementation("androidx.core:core-ktx:1.19.1")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.lifecycle:lifecycle-service:2.11.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.0")
    implementation("androidx.compose.ui:ui:1.12.1")
    implementation("androidx.compose.foundation:foundation:1.12.1")
    implementation("androidx.wear.compose:compose-material3:1.7.1")
    implementation("androidx.wear.compose:compose-foundation:1.7.1")
    implementation("androidx.wear.compose:compose-navigation:1.7.1")
    implementation("androidx.wear:wear:1.4.0")
    implementation("androidx.wear:wear-ongoing:1.1.0")
    implementation("androidx.wear.tiles:tiles:1.6.2")
    implementation("androidx.wear.protolayout:protolayout:1.4.2")
    implementation("androidx.health:health-services-client:1.1.0")
    implementation("androidx.datastore:datastore-preferences:1.2.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-guava:1.10.2")

    testImplementation("junit:junit:4.13.2")
    // Android levert voor unittests alleen een lege org.json.
    testImplementation("org.json:json:20240303")
}
