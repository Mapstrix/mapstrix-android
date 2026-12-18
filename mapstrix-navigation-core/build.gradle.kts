// Pure Kotlin: route progress, snapping, off-route detection and instruction timing. No Android types,
// so the whole navigation engine is tested on the JVM.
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
    api(project(":mapstrix-directions"))
    testImplementation(libs.junit)
}

// Tests drive the real API responses captured in mapstrix-directions.
sourceSets["test"].resources.srcDir("../mapstrix-directions/src/test/resources")
