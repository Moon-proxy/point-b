import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Every CI run gets its own version: 0.1.<run number>.
val ciRun = (System.getenv("GITHUB_RUN_NUMBER") ?: "0").toInt()

// ABI list can be overridden for the emulator smoke test: -PpointbAbis=x86_64
val abis = ((project.findProperty("pointbAbis") as String?) ?: "arm64-v8a").split(",")

// Map engine backend: "opengl" (default) or "vulkan"; -PpointbRenderer=vulkan
val renderer = (project.findProperty("pointbRenderer") as String?) ?: "opengl"
val maplibre = if (renderer == "vulkan") {
    "org.maplibre.gl:android-sdk-vulkan:13.6.1"
} else {
    "org.maplibre.gl:android-sdk-opengl:13.5.0"
}

// Signing: a private keystore from CI secrets when present, otherwise the
// development keystore that lives in the repository (see ci/README.md).
fun env(name: String): String? = System.getenv(name)?.takeIf { it.isNotEmpty() }
val ksPath: String = env("POINTB_KEYSTORE") ?: rootProject.file("ci/pointb-dev.p12").path
val ksPass: String = env("POINTB_KEYSTORE_PASSWORD") ?: "pointb-dev"
val ksAlias: String = env("POINTB_KEY_ALIAS") ?: "pointb"

android {
    namespace = "app.pointb"
    compileSdk = 36
    // An installed NDK is needed only to strip debug symbols from the native libraries
    // (the routing engine is 130 MB with them); CI passes the version it has: -PpointbNdk=...
    (project.findProperty("pointbNdk") as String?)?.takeIf { it.isNotEmpty() }?.let { ndkVersion = it }

    defaultConfig {
        applicationId = "app.pointb"
        minSdk = 26
        targetSdk = 34
        versionCode = 1000 + ciRun
        versionName = "0.1.$ciRun"
        ndk { abiFilters += abis }
    }

    signingConfigs {
        create("pointb") {
            storeFile = file(ksPath)
            storeType = "pkcs12"
            storePassword = ksPass
            keyAlias = ksAlias
            keyPassword = ksPass
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("pointb")
        }
        debug {
            signingConfig = signingConfigs.getByName("pointb")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        buildConfig = true
    }

    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }

    packaging {
        // both native libraries may bring the C++ runtime along
        jniLibs { pickFirsts += "**/libc++_shared.so" }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(maplibre)
    // The map's own HTTP client (the map library uses it too): the TomTom key is added to its requests.
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    // Offline routing engine (Valhalla 3.9.2). The road graph in the data pack is built by the
    // same Valhalla version: change the two together (VALHALLA_IMAGE in ci/data.sh).
    implementation("io.github.rallista:valhalla-mobile:0.6.6")
    // The offline speech engine (sherpa-onnx). Its .aar is not on Maven Central: ci/app.sh
    // downloads it from the project's GitHub release into app/libs before the build.
    implementation(files("libs/sherpa-onnx-2.0.3.aar"))
}
