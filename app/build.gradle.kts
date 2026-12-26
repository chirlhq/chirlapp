import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

android {
    namespace = "app.chirl"
    compileSdk = 37
    defaultConfig {
        applicationId = "app.chirl"
        minSdk = 29
        targetSdk = 37
        versionCode = 35
        versionName = "0.9.18"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // Call recording works only for apps built into the phone. Play builds never offer it.
        buildConfigField("boolean", "CALL_RECORDING", "true")
    }
    // The upload key lives outside the project, in ~/.chirl, and is never committed.
    // Another place can be named with the CHIRL_SIGNING environment variable.
    val signing =
        file(System.getenv("CHIRL_SIGNING") ?: "${System.getProperty("user.home")}/.chirl/keystore.properties")
    signingConfigs {
        if (signing.exists()) {
            val key = Properties().apply { signing.inputStream().use { load(it) } }
            create("upload") {
                storeFile = file(key.getProperty("storeFile"))
                storePassword = key.getProperty("storePassword")
                keyAlias = key.getProperty("keyAlias")
                keyPassword = key.getProperty("keyPassword")
            }
        }
    }
    buildTypes {
        // What goes to Google Play: optimised, signed with the upload key, no call recording.
        getByName("release") {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            buildConfigField("boolean", "CALL_RECORDING", "false")
            signingConfig = signingConfigs.findByName("upload")
        }
        // The screen gallery uses made-up people, so it is a separate app with its own storage:
        // ./gradlew -Pgallery :app:assembleDebug :app:assembleDebugAndroidTest
        if (providers.gradleProperty("gallery").isPresent)
            getByName("debug") { applicationIdSuffix = ".gallery" }
        // Optimised like a release but signed with the debug key, so it installs over a debug
        // build and keeps its data. Use this to judge speed and motion. Not for distribution.
        create("preview") {
            initWith(getByName("release"))
            buildConfigField("boolean", "CALL_RECORDING", "true")
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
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

dependencies {
    // Newest Compose release that compiles against SDK 37.0. Later ones need 37.1.
    val bom = platform("androidx.compose:compose-bom:2026.09.00")
    implementation(bom)
    androidTestImplementation(bom)
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.navigation:navigation-compose:2.10.2")
    implementation("androidx.core:core-ktx:1.19.0")
    implementation("androidx.emoji2:emoji2-emojipicker:1.6.0")
    // Where the screen folds. Compose already ships this version, so it adds nothing to the app.
    implementation("androidx.window:window:1.5.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.11.1")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
}
