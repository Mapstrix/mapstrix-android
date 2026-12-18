// Pure Kotlin: configuration, GeoJSON-style geometry and measurements shared by every Mapstrix module.
plugins {
    alias(libs.plugins.kotlin.jvm)
}

// Bytecode for Java 17 (Android's baseline); builds on whatever JDK runs Gradle.
java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

dependencies {
    testImplementation(libs.junit)
}
