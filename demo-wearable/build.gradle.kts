/*
 * Demo wearable: a separate, debug-only app that writes a sample week into Health Connect, the
 * way a Fitbit's data arrives there through the Google Health app. It shares no code with :app
 * and is never shipped. It exists so the defence video can show a real Health Connect read.
 */
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
}

android {
    namespace = "sheridan.dheripu.fitnutrition.demowearable"
    compileSdk = 36

    defaultConfig {
        applicationId = "sheridan.dheripu.fitnutrition.demowearable"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "1.0-demo"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    kotlinOptions {
        jvmTarget = "11"
    }
}

dependencies {
    implementation(libs.androidx.health.connect.client)
    implementation(libs.androidx.activity)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    testImplementation(libs.junit)
}
