plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.kapt)
}

android {
    namespace = "com.starwish.teleprompter"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.starwish.teleprompter"
        minSdk = 26
        targetSdk = 36
        versionCode = 10
        versionName = "1.0.0-alpha10"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        ndk { abiFilters += "arm64-v8a" }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        create("preview") {
            initWith(getByName("release"))
            // Retain the local alpha signing identity for upgrades without exposing a debugger.
            signingConfig = signingConfigs.getByName("debug")
            isDebuggable = false
            matchingFallbacks += "release"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }

    buildFeatures { compose = true }
    testOptions.unitTests.isIncludeAndroidResources = true

    // Share the desktop homophone table without bundling the entire web app.
    val speechAssets = tasks.register<Sync>("prepareSpeechAssets") {
        from(rootProject.file("../web/static/pinyin-map.js"))
        into(layout.buildDirectory.dir("generated/assets/speech"))
    }
    sourceSets["main"].assets.srcDir(layout.buildDirectory.dir("generated/assets/speech").get().asFile)
    tasks.named("preBuild").configure { dependsOn(speechAssets) }

    androidResources {
        // Only Zipformer is used by VoiceEngine. Keep desktop models out of every APK.
        ignoreAssetsPatterns += "sensevoice"
        noCompress += listOf("onnx")
    }

    // The Android recognizer loads the self-contained JNI bridge and ONNX Runtime.
    packaging.jniLibs.excludes += setOf("**/libsherpa-onnx-c-api.so", "**/libsherpa-onnx-cxx-api.so")
}

// Compose Preview needs the resource APK for each variant, including the sideload build.
androidComponents {
    beforeVariants { variant ->
        variant.hostTests[com.android.build.api.variant.HostTestBuilder.UNIT_TEST_TYPE]?.enable = true
    }
}

kapt {
    arguments { arg("room.schemaLocation", "$projectDir/schemas") }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons)
    implementation(libs.kyant.backdrop)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    kapt(libs.androidx.room.compiler)

    implementation(libs.androidx.camera.core)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)
    implementation(libs.androidx.camera.video)
    implementation(libs.androidx.camera.media3)
    implementation(libs.androidx.media3.effect)

    implementation(libs.sherpa.onnx)

    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.test.junit)
    androidTestImplementation(libs.androidx.test.espresso)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
