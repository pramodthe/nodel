import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("com.google.devtools.ksp")
}


android {
    namespace = "app.nodel"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }   // Compose 1.13 requires 37.1+
    }

    defaultConfig {
        applicationId = "app.nodel"
        minSdk = 31          // platform on-device SpeechRecognizer
        targetSdk = 37
        // The models run on the Snapdragon NPU (llama.cpp), and the memory library ships Relate for arm64 only: no other ABIs.
        ndk { abiFilters += listOf("arm64-v8a") }
        versionCode = 5
        versionName = "0.1.4"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // Your own release key, if you have one: keystore.properties at the project root (never committed) with
    // storeFile, storePassword, keyAlias and keyPassword. Without it, release builds are signed with the debug key:
    // fine to install for testing or judging, not for a store.
    val keystoreFile = rootProject.file("keystore.properties")
    val keystore: Properties? = if (keystoreFile.exists()) Properties().also { props -> keystoreFile.inputStream().use { props.load(it) } } else null
    signingConfigs {
        if (keystore != null) create("release") {
            storeFile = rootProject.file(keystore.getProperty("storeFile"))
            storePassword = keystore.getProperty("storePassword")
            keyAlias = keystore.getProperty("keyAlias")
            keyPassword = keystore.getProperty("keyPassword")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    // The engine bridge (app/src/main/cpp): opens llama.cpp's server library, fetched by scripts/fetch-llama-android.sh.
    ndkVersion = "30.0.16248370"
    externalNativeBuild {
        cmake { path = file("src/main/cpp/CMakeLists.txt") }
    }

    packaging {
        // The NPU (Hexagon DSP) loads its half of llama.cpp (libggml-htp-vNN.so) from the extracted native-library folder.
        jniLibs { useLegacyPackaging = true }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions {
        optIn.add("androidx.compose.foundation.layout.ExperimentalLayoutApi")
    }
}

// relateMemory.coreVersion in local.properties: use that version of relate-memory's core (from relateMemory.coreRepo,
// see settings.gradle.kts), to test a change to the core on a phone.
val relateMemoryCoreVersion: String? = rootProject.file("local.properties").takeIf { it.exists() }?.readLines()
    ?.firstOrNull { it.trim().startsWith("relateMemory.coreVersion=") }?.substringAfter('=')?.trim()
if (relateMemoryCoreVersion != null) configurations.all {
    resolutionStrategy.eachDependency {
        if (requested.group == "io.github.pramodthe" && requested.name == "relate-memory-core") {
            useVersion(relateMemoryCoreVersion)
            because("testing a local change to relate-memory's core")
        }
    }
}

dependencies {
    // UI
    val composeBom = platform("androidx.compose:compose-bom:2026.11.01")
    implementation(composeBom)
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.core:core-ktx:1.19.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")

    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
    // Health (task 54): steps, active calories, workouts and weight from Health Connect, read on the phone
    implementation("androidx.health.connect:connect-client:1.1.0")
    // Live mode's camera picture (CameraX: a preview it can take the current picture from).
    implementation("androidx.camera:camera-camera2:1.4.1")
    implementation("androidx.camera:camera-lifecycle:1.4.1")
    implementation("androidx.camera:camera-view:1.4.1")

    // Memory: relate-memory on an embedded Relate graph file, with its own agent. relate-memory's core is pure Kotlin
    // and leaves Relate's client to the app; Relate's own Android package (its Java client and the engine for
    // arm64-v8a, from Maven Central) supplies it. Until 1.6.0, relate-memory-android bundled a build of Relate 1.4.0
    // made with cargo-ndk; Relate's package is built the same way. Relate 1.6.0 upgrades a 1.4.0 memory file when it
    // opens it, and 1.4.0 can't read it after: going back needs a backup of files/memory.rl.
    implementation("io.github.pramodthe:relate-memory-core:0.3.1")
    implementation("ai.relatedb:relate-android:1.6.0")
    // The Nodel device link's websocket (link/LinkService). relate-memory already brings this version along.
    implementation("com.squareup.okhttp3:okhttp:4.12.0")

    // Persistence and background work
    implementation("androidx.room:room-runtime:2.8.5")
    implementation("androidx.room:room-ktx:2.8.5")
    ksp("androidx.room:room-compiler:2.8.5")
    implementation("androidx.work:work-runtime-ktx:2.12.0")
    // Geofences for place reminders (places/PlaceFences): Play Services watches the user's places and wakes Nodel on
    // arrival. No model and no data leaves the phone through it; where places are is learned on the phone.
    implementation("com.google.android.gms:play-services-location:21.3.0")
    implementation("androidx.lifecycle:lifecycle-process:2.11.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.11.1")
    implementation("androidx.compose.material:material-icons-extended")
    // A2UI generative UI (R30): native Compose renderer for A2UI v0.9 surfaces
    implementation("androidx.a2ui.compose:compose-ui:1.0.0-alpha02")
    implementation("androidx.a2ui.compose:compose-runtime:1.0.0-alpha02")

    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.room:room-testing:2.8.5")
    androidTestImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.11.0")
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}
