// The Android Auto screens as an app for the Android Automotive emulator: a way to see them without a phone, a car or
// the Desktop Head Unit. Uses the same token as `sample`.
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
}

val local = Properties().apply {
    rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use(::load)
}

android {
    namespace = "com.mapstrix.sample.automotive"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.mapstrix.sample.automotive"
        minSdk = 29
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
        resValue("string", "mapstrix_access_token", local.getProperty("mapstrix.token", ""))
        resValue("string", "mapstrix_base_url", local.getProperty("mapstrix.baseUrl", "https://api.mapstrix.com"))
    }
    buildFeatures { resValues = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(project(":mapstrix-android-auto"))
    implementation(libs.androidx.car.app.automotive)
}
