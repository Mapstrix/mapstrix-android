import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
}

// The sample's API token lives in local.properties (git-ignored): mapstrix.token=pk.…
val local = Properties().apply {
    rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use(::load)
}

android {
    namespace = "com.mapstrix.sample"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.mapstrix.sample"
        minSdk = 24
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
        buildConfigField("String", "MAPSTRIX_TOKEN", "\"${local.getProperty("mapstrix.token", "")}\"")
        buildConfigField("String", "MAPSTRIX_BASE_URL", "\"${local.getProperty("mapstrix.baseUrl", "https://api.mapstrix.com")}\"")
    }
    buildFeatures { buildConfig = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(project(":mapstrix-navigation"))
    implementation(libs.androidx.appcompat)
}
