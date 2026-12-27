import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "io.github.atlas"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "io.github.atlas"
        minSdk = 31
        targetSdk = 36
        versionCode = 13
        versionName = "0.10.0"
        // The owner's relay and the secret of the shared keys. The file stays on this computer and is never published.
        val own = Properties().apply { rootProject.file("own.properties").takeIf { it.exists() && !project.hasProperty("open") }?.inputStream()?.use { load(it) } }
        buildConfigField("String", "RELAY", "\"${own.getProperty("relay", "")}\"")
        buildConfigField("String", "SECRET", "\"${own.getProperty("secret", "")}\"")
        ndk { abiFilters += "arm64-v8a" }
    }

    buildTypes {
        getByName("release") {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("debug")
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

    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            it.systemProperty("robolectric.pixelCopyRenderMode", "hardware")
            it.systemProperty("shots", rootProject.file("shots").absolutePath)
            it.systemProperty("live", project.hasProperty("live"))
            it.maxHeapSize = "1500m"
            it.maxParallelForks = 2
            it.testLogging.showStandardStreams = true
        }
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2026.12.00")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.compose.material3:material3:1.5.0")
    implementation("androidx.compose.material:material-icons-extended:1.7.8")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.1")
    implementation("androidx.core:core-ktx:1.20.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    implementation("org.maplibre.gl:android-sdk:13.8.1")
    // The one the map brings along anyway
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.google.android.gms:play-services-location:21.4.0")
    // Not used by the app itself: Play services would bring a version too old for the permission dialogs
    implementation("androidx.fragment:fragment:1.9.2")

    testImplementation(composeBom)
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20250517")
    testImplementation("org.robolectric:robolectric:4.18.1")
    testImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}