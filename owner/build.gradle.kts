import java.util.Base64

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.obito.vyroxowner"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.obito.vyroxowner"
        minSdk = 30
        targetSdk = 35
        val buildNumber = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1
        versionCode = buildNumber
        versionName = "1.0.0"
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
                val keystoreFile = layout.buildDirectory.file("vyrox-owner-release.jks").get().asFile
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
            val hasReleaseKey = listOf(
                "VYROX_KEYSTORE_BASE64",
                "VYROX_STORE_PASSWORD",
                "VYROX_KEY_ALIAS",
                "VYROX_KEY_PASSWORD"
            ).all { !System.getenv(it).isNullOrBlank() }
            if (hasReleaseKey) signingConfig = signingConfigs.getByName("release")
            isMinifyEnabled = false
        }
    }

    buildFeatures { compose = true }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.02.00"))
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    debugImplementation("androidx.compose.ui:ui-tooling")
}
