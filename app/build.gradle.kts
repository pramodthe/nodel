import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("com.google.devtools.ksp")
}


android {
    namespace = "app.brain2"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }   // Compose 1.13 requires 37.1+
    }

    defaultConfig {
        applicationId = "app.brain2"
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
        resources {
            // Jar metadata that Google's auth libraries (brought in by ADK) each ship; the app doesn't read it.
            excludes += setOf("META-INF/INDEX.LIST", "META-INF/DEPENDENCIES")
        }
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
// see settings.gradle.kts) under the pinned Android and ADK packages, to test a change to the core on a phone.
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
    // On-device STT (ML Kit GenAI, used when available) and embeddings (EmbeddingGemma via MediaPipe)
    implementation("com.google.mlkit:genai-speech-recognition:1.0.0-alpha2")
    implementation("com.google.mediapipe:tasks-text:1.2.3")
    // FunctionGemma (on-device function calling for phone actions) runs on LiteRT-LM; the model file is optional.
    implementation("com.google.ai.edge.litertlm:litertlm-android:0.19.1")
    // Health (task 54): steps, active calories, workouts and weight from Health Connect, read on the phone
    implementation("androidx.health.connect:connect-client:1.1.0")
    // Photos: bundled on-device OCR, and on-device image labels to tell a meal from a document (no model download)
    implementation("com.google.mlkit:text-recognition:16.0.1")
    implementation("com.google.mlkit:image-labeling:17.0.9")

    // Memory: relate-memory on an embedded Relate graph file, and its Google ADK memory service (the agent).
    // Pinned packages from relate-memory's own Maven folder (see settings.gradle.kts to build them from source).
    implementation("io.github.pramodthe:relate-memory-android:0.2.0")
    implementation("io.github.pramodthe:relate-memory-adk:0.2.0")
    // Google ADK for Kotlin, and its OpenAI-compatible model: the optional cloud tier (Fireworks, the user's own key).
    implementation("com.google.adk:google-adk-kotlin-core:1.6.0")
    implementation("com.google.adk:google-adk-kotlin-integrations-openai:1.6.0")

    // Persistence and background work
    implementation("androidx.room:room-runtime:2.8.5")
    implementation("androidx.room:room-ktx:2.8.5")
    ksp("androidx.room:room-compiler:2.8.5")
    implementation("androidx.work:work-runtime-ktx:2.12.0")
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
