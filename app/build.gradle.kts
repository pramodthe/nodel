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
        // GenieX, Cactus and Relate (librelate_ffi.so) are shipped for arm64 only: no other ABIs.
        ndk { abiFilters += listOf("arm64-v8a") }
        versionCode = 1
        versionName = "0.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // Needle (Cactus) JNI bridge: app/src/main/cpp, linked against third_party/cactus.
    externalNativeBuild { cmake { path = file("src/main/cpp/CMakeLists.txt") } }
    defaultConfig { externalNativeBuild { cmake { arguments += "-DANDROID_STL=c++_static" } } }
    // GenieX loads Hexagon (NPU) libraries from the extracted native-library directory.
    packaging { jniLibs { useLegacyPackaging = true } }

    buildFeatures {
        compose = true
        buildConfig = true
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

    // On-device models: Qwen3.5-4B on the Snapdragon NPU (Qualcomm GenieX, formerly Nexa SDK) and Cactus Needle 3 (JNI, cpp/).
    implementation("com.qualcomm.qti:geniex-android:0.10.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
    // On-device STT (ML Kit GenAI, used when available) and embeddings (EmbeddingGemma via MediaPipe)
    implementation("com.google.mlkit:genai-speech-recognition:1.0.0-alpha2")
    implementation("com.google.mediapipe:tasks-text:1.2.3")
    // Photos: bundled on-device OCR (no model download)
    implementation("com.google.mlkit:text-recognition:16.0.1")

    // Context graph: Relate by Neo4j, embedded. librelate_ffi.so is cross-compiled for Android
    // (scripts/build-relate-android.sh); the vendored Java client (ai.relatedb) calls it through JNA.
    implementation("net.java.dev.jna:jna:5.19.1@aar")
    implementation("com.fasterxml.jackson.core:jackson-databind:2.23.0")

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
