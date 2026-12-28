plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

// Set by CI when the repository has its own signing secrets; otherwise the public sideload key signs the build.
val releaseKeystore = providers.environmentVariable("ORCHARD_KEYSTORE").orNull

android {
    namespace = "dev.orchard.launcher"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }
    buildToolsVersion = "37.0.0"

    defaultConfig {
        applicationId = "dev.orchard.launcher"
        minSdk = 26
        targetSdk = 36
        versionCode = providers.environmentVariable("ORCHARD_VERSION_CODE").orNull?.toIntOrNull() ?: 1
        versionName = providers.environmentVariable("ORCHARD_VERSION_NAME").orNull ?: "1.0.0"
    }

    signingConfigs {
        create("release") {
            if (releaseKeystore != null) {
                storeFile = file(releaseKeystore)
                storePassword = providers.environmentVariable("ORCHARD_KEYSTORE_PASSWORD").get()
                keyAlias = providers.environmentVariable("ORCHARD_KEY_ALIAS").get()
                keyPassword = providers.environmentVariable("ORCHARD_KEY_PASSWORD").get()
            } else {
                storeFile = rootProject.file("signing/sideload.keystore")
                storePassword = "android"
                keyAlias = "sideload"
                keyPassword = "android"
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("release")
        }
    }

    // 32-bit TV boxes get an APK without the other architectures' libraries; "universal" runs anywhere.
    splits {
        abi {
            isEnable = true
            reset()
            include("armeabi-v7a", "arm64-v8a")
            isUniversalApk = true
        }
    }

    androidResources {
        localeFilters += "en"
    }

    packaging {
        resources.excludes += setOf("META-INF/{AL2.0,LGPL2.1}", "META-INF/*.version", "kotlin/**", "DebugProbesKt.bin", "kotlin-tooling-metadata.json")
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
        unitTests {
            isIncludeAndroidResources = true
            all {
                it.maxHeapSize = "2g"
                it.systemProperty("captures.dir", rootProject.file("captures").path)
                it.systemProperty("robolectric.pixelCopyRenderMode", "hardware")
                // Films re-render thousands of frames; only the capture script asks for them.
                it.systemProperty("films", providers.gradleProperty("films").getOrElse("false"))
                it.testLogging.showStandardStreams = true
                it.maxParallelForks = providers.gradleProperty("forks").getOrElse("1").toInt()
                // Robolectric fetches its Android runtimes itself; use the same mirror as the build.
                it.systemProperty("robolectric.dependency.repo.url", "https://maven-central.storage-download.googleapis.com/maven2")
            }
        }
    }
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.animation.core)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.profileinstaller)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.coil)
    implementation(libs.coil.network)
    implementation(libs.kyant.backdrop)

    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)
    debugImplementation(platform(libs.compose.bom))
    debugImplementation(libs.compose.ui.test.manifest)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.robolectric)
    testImplementation(libs.junit)
}
