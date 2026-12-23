// The car screen on Android Auto, like Mapbox's `android-auto-components`. Adding this artifact is all an app needs:
// its manifest declares the car app service.
plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "com.mapstrix.navigation.car"
    compileSdk = 36
    defaultConfig { minSdk = 24 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    testOptions { unitTests.isReturnDefaultValues = true }
}

dependencies {
    api(project(":mapstrix-navigation"))
    api(libs.androidx.car.app)
    implementation(libs.okhttp)
    testImplementation(libs.junit)
    testImplementation(libs.json)
}
