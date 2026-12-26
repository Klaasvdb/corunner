plugins {
    id("com.android.library")
}

// Wat horloge en gsm delen: het trainingsmodel, de opmaak en de verbinding tussen beide. Kaart en routes komen uit Haaik (:core).
android {
    namespace = "nl.corunner.gedeeld"
    compileSdk = 37
    defaultConfig { minSdk = 28 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    api(project(":core"))
    implementation("com.google.android.gms:play-services-wearable:20.0.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.10.2")

    testImplementation("junit:junit:4.13.2")
    // Android levert voor unittests alleen een lege org.json.
    testImplementation("org.json:json:20240303")
}
