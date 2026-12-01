plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// version.txt is the app's version. Changing it publishes a release
// (.github/workflows/release.yml).
val appVersion: String = rootProject.file("version.txt").readText().trim()

/** "1.2.3" -> 10203, so a newer tag always installs over an older one. */
fun versionCodeOf(version: String): Int {
    val parts = version.split(".").map { it.toInt() }
    require(parts.size == 3 && parts.all { it in 0..99 }) { "Version must look like 1.2.3, got $version" }
    return parts[0] * 10000 + parts[1] * 100 + parts[2]
}

android {
    namespace = "io.github.bags156.dailyfacts"
    compileSdk = 36

    defaultConfig {
        applicationId = "io.github.bags156.dailyfacts"
        minSdk = 26
        targetSdk = 36
        versionCode = versionCodeOf(appVersion)
        versionName = appVersion
        ndk {
            // Phones are 64-bit ARM; the screenshot workflow adds x86_64 for the emulator with -Pabis=arm64-v8a,x86_64.
            abiFilters += ((project.findProperty("abis") as String?)?.split(",") ?: listOf("arm64-v8a"))
        }
    }

    // The signing key is deliberately public and committed (signing/README.md explains the
    // trade-off). Every build, debug or release, from any machine, is signed the same way, so any
    // build installs over any other.
    signingConfigs {
        create("open") {
            storeFile = rootProject.file("signing/public-release.p12")
            storeType = "pkcs12"
            storePassword = "android"
            keyAlias = "dailyfacts"
            keyPassword = "android"
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("open")
        }
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("open")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        jniLibs {
            useLegacyPackaging = false
        }
    }

    // The food table is already gzipped; store it as is.
    androidResources {
        noCompress += "dat"
    }

    lint {
        abortOnError = false
        checkReleaseBuilds = false
        textReport = true
        textOutput = file("build/reports/lint-results.txt")
        disable += listOf("MissingTranslation", "ObsoleteSdkInt")
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2025.12.00")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")

    implementation("androidx.core:core-ktx:1.16.0")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.9.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.1")
    implementation("androidx.health.connect:connect-client:1.1.0")

    // On-device AI: Gemini Nano through Android's AICore (default), or Gemma 4 run in-app by LiteRT-LM.
    implementation("com.google.mlkit:genai-prompt:1.0.0-beta5")
    implementation("com.google.ai.edge.litertlm:litertlm-android:0.20.0")

    // Barcode scanning: Google's scanner UI, no camera permission needed.
    implementation("com.google.android.gms:play-services-code-scanner:16.1.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")

    testImplementation("junit:junit:4.13.2")
    // Android's org.json is a stub in local unit tests; use the real one.
    testImplementation("org.json:json:20240303")
}
