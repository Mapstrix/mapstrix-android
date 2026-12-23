// Mapstrix Navigation for Android: trip session, rerouting, voice, route line, camera and a drop-in
// NavigationView. Public API shaped like the Mapbox Navigation SDK v3; the engine is mapstrix-navigation-core.
plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "com.mapstrix.navigation"
    compileSdk = 36
    defaultConfig {
        minSdk = 24
        consumerProguardFiles("consumer-rules.pro")
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    testOptions { unitTests.isReturnDefaultValues = true }
}

dependencies {
    api(project(":mapstrix-maps"))
    api(project(":mapstrix-navigation-core"))
    implementation(libs.okhttp)
    implementation(libs.androidx.lifecycle.runtime)
    testImplementation(libs.junit)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.json)
}
