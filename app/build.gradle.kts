import java.util.Base64

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.obito.autodraw"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.obito.autodraw"
        minSdk = 30
        targetSdk = 35
        // GitHub Actions run numbers provide monotonic version codes for CI builds.
        val buildNumber = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1
        versionCode = buildNumber
        versionName = "1.1.1.1"
    }

    signingConfigs {
        create("release") {
            val encodedKeystore = System.getenv("VYROX_KEYSTORE_BASE64")
            val storePass = System.getenv("VYROX_STORE_PASSWORD")
            val aliasName = System.getenv("VYROX_KEY_ALIAS")
            val keyPass = System.getenv("VYROX_KEY_PASSWORD")
            if (!encodedKeystore.isNullOrBlank() &&
                !storePass.isNullOrBlank() &&
                !aliasName.isNullOrBlank() &&
                !keyPass.isNullOrBlank()
            ) {
                val keystoreFile = layout.buildDirectory.file("vyrox-release.jks").get().asFile
                keystoreFile.parentFile.mkdirs()
                keystoreFile.writeBytes(Base64.getDecoder().decode(encodedKeystore))
                storeFile = keystoreFile
                storePassword = storePass
                keyAlias = aliasName
                keyPassword = keyPass
            }
        }
    }

    buildTypes {
        getByName("release") {
            // CI validates all release secrets before invoking a release build.
            // Do not fail Gradle configuration for debug-only tasks.
            val hasReleaseKey = listOf(
                "VYROX_KEYSTORE_BASE64",
                "VYROX_STORE_PASSWORD",
                "VYROX_KEY_ALIAS",
                "VYROX_KEY_PASSWORD"
            ).all { !System.getenv(it).isNullOrBlank() }
            if (hasReleaseKey) {
                signingConfig = signingConfigs.getByName("release")
            }
            isMinifyEnabled = false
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

    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.02.00"))

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.webkit:webkit:1.12.1")
    implementation("androidx.exifinterface:exifinterface:1.4.1")
    implementation("androidx.activity:activity-compose:1.10.1")

    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")

    // Coil profile-image loading with persistent disk caching.
    implementation("io.coil-kt:coil-compose:2.7.0")

    // Bundled on-device face detection for detail protection (no cloud image upload).
    implementation("com.google.mlkit:face-detection:16.1.7")
    implementation("com.google.android.gms:play-services-tasks:18.2.0")

    debugImplementation("androidx.compose.ui:ui-tooling")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.14.1")
}
