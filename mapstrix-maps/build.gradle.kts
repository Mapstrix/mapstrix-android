// Mapstrix Maps for Android: a Mapbox Maps v11-shaped API (MapView, CameraOptions, Style, plugins)
// on top of unmodified upstream MapLibre Native.
plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "com.mapstrix.maps"
    compileSdk = 36
    defaultConfig {
        minSdk = 24
        consumerProguardFiles("consumer-rules.pro")
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    api(project(":mapstrix-common"))
    api(libs.maplibre.android)
    implementation(libs.androidx.lifecycle.runtime)
    testImplementation(libs.junit)
}
