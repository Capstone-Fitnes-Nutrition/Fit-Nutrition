import java.util.Properties

val localProperties = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) {
        file.inputStream().use { load(it) }
    }
}

fun secret(name: String): String = localProperties.getProperty(name)
    ?: System.getenv(name)
    ?: ""

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    id("com.google.gms.google-services")
}

android {
    namespace = "sheridan.dheripu.fitnutrition"
    compileSdk = 36

    defaultConfig {
        applicationId = "sheridan.dheripu.fitnutrition"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        buildConfigField("String", "SPOONACULAR_API_KEY",
            "\"${secret("SPOONACULAR_API_KEY")}\"")
        buildConfigField("String", "EXERCISE_API_KEY",
            "\"${secret("EXERCISE_API_KEY")}\"")
        buildConfigField("String", "EXERCISE_API_HOST",
            "\"${secret("EXERCISE_API_HOST").ifBlank { "exercisedb.p.rapidapi.com" }}\"")
        // Off by default. Set USE_MOCK_HEALTH=true in local.properties to feed the Health tab
        // realistic fake daily metrics instead of reading Health Connect. The Health tab also
        // has a runtime switch, so testing it needs no rebuild. Android 14 and up ship Health
        // Connect in the platform, so a recent emulator has it, but nothing writes steps or
        // sleep to it there; the mock is what gives the tab something to show.
        buildConfigField("boolean", "USE_MOCK_HEALTH",
            secret("USE_MOCK_HEALTH").equals("true", ignoreCase = true).toString())
        // On by default. Set USE_RESEARCH_ENGINE=false in local.properties to go back to the
        // rule-based recommenders (kept for the side-by-side comparison).
        buildConfigField("boolean", "USE_RESEARCH_ENGINE",
            (!secret("USE_RESEARCH_ENGINE").equals("false", ignoreCase = true)).toString())
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    androidResources {
        // Reason: the on-device model is memory-mapped, which needs it stored uncompressed.
        noCompress += "tflite"
        noCompress += "onnx"
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    composeOptions {
        kotlinCompilerExtensionVersion = "1.5.14"
    }
    kotlinOptions {
        jvmTarget = "11"
    }
}

dependencies {

//    val composeBom = platform("androidx.compose:compose-bom:2024.03.00")
//    implementation(composeBom)
//    androidTestImplementation(composeBom)

    implementation(platform("androidx.compose:compose-bom:2024.03.00"))
    implementation(libs.mediapipe.tasks.text)


    // Compose Dependencies
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation(libs.androidx.room.compiler)
    implementation(libs.core.ktx)
    implementation(libs.androidx.navigation.compose)
    debugImplementation("androidx.compose.ui:ui-tooling")
    implementation("androidx.activity:activity-compose:1.9.0")
    implementation("androidx.compose.material:material-icons-extended:1.6.7")


//    Firebase
    implementation(platform("com.google.firebase:firebase-bom:34.0.0"))
    implementation("com.google.firebase:firebase-auth")
    implementation("com.google.firebase:firebase-firestore")
    implementation("com.google.firebase:firebase-database")
    implementation("com.google.firebase:firebase-ai")

    // added retrofit dependencies
    implementation ("com.squareup.retrofit2:retrofit:2.9.0")
    implementation ("com.squareup.retrofit2:converter-gson:2.9.0")
    // Parses the trained recommender assets (assets/recsys/).
    implementation("com.google.code.gson:gson:2.10.1")
    implementation("com.squareup.okhttp3:logging-interceptor:4.11.0")

    // Coil for image loading
    implementation("io.coil-kt:coil-compose:2.4.0")

    // added viewmodel dependencies
    implementation ("androidx.lifecycle:lifecycle-viewmodel-ktx:2.7.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.7.0")

    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.20.0")

    implementation(libs.vico.compose)
    implementation(libs.vico.compose.m3)

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.material)
    implementation(libs.androidx.activity)
    implementation(libs.androidx.constraintlayout)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.health.connect.client)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform("androidx.compose:compose-bom:2024.03.00"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")

    configurations.all {
        exclude(group = "com.intellij", module = "annotations")
    }

}
