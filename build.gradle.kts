import org.jetbrains.kotlin.gradle.dsl.KotlinVersion
import org.jetbrains.kotlin.gradle.tasks.KotlinCompilationTask

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.serialization) apply false
}

// Apps compile against these modules with their own Kotlin (React Native 0.81 ships Kotlin 2.1, which reads
// metadata up to 2.2). Emit 2.2-level metadata so older Kotlin toolchains can use the SDK.
subprojects {
    // Depend on a stdlib those toolchains can read too (MapLibre already needs 2.2.10).
    afterEvaluate {
        (extensions.findByName("kotlin") as? org.jetbrains.kotlin.gradle.dsl.KotlinBaseExtension)?.coreLibrariesVersion = "2.2.10"
    }
    tasks.withType<KotlinCompilationTask<*>>().configureEach {
        compilerOptions {
            languageVersion.set(KotlinVersion.KOTLIN_2_2)
            apiVersion.set(KotlinVersion.KOTLIN_2_2)
        }
    }
}

// `./gradlew publishAllPublicationsToMapstrixRepository -PmapstrixRepo=/path` writes a Maven repo
// (default: build/maven-repo). The React Native package ships one in android/maven.
val mapstrixRepo = providers.gradleProperty("mapstrixRepo").orElse(layout.buildDirectory.dir("maven-repo").map { it.asFile.path })
val published = setOf("mapstrix-common", "mapstrix-directions", "mapstrix-navigation-core", "mapstrix-maps", "mapstrix-navigation")
subprojects {
    if (name !in published) return@subprojects
    apply(plugin = "maven-publish")
    group = "com.mapstrix"
    version = rootProject.property("version") as String
    extensions.configure<PublishingExtension> {
        repositories { maven { name = "Mapstrix"; url = uri(mapstrixRepo.get()) } }
    }
    plugins.withId("org.jetbrains.kotlin.jvm") {
        extensions.configure<JavaPluginExtension> { withSourcesJar() }
        extensions.configure<PublishingExtension> {
            publications.create<MavenPublication>("maven") { from(components["java"]); artifactId = project.name }
        }
    }
    plugins.withId("com.android.library") {
        extensions.configure<com.android.build.api.dsl.LibraryExtension> {
            publishing { singleVariant("release") { withSourcesJar() } }
        }
        afterEvaluate {
            extensions.configure<PublishingExtension> {
                publications.create<MavenPublication>("maven") { from(components["release"]); artifactId = project.name }
            }
        }
    }
}
