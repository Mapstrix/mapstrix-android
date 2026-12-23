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
val published = mapOf(
    "mapstrix-common" to "Configuration and geometry shared by the Mapstrix SDK for Android",
    "mapstrix-directions" to "Mapstrix Directions API client for Kotlin and Android",
    "mapstrix-navigation-core" to "Route progress, off-route detection and voice timing for Mapstrix navigation",
    "mapstrix-maps" to "Mapstrix maps for Android",
    "mapstrix-navigation" to "Voice-guided turn-by-turn navigation for Android by Mapstrix",
    "mapstrix-android-auto" to "Mapstrix navigation on the car screen with Android Auto",
)
subprojects {
    if (name !in published) return@subprojects
    apply(plugin = "maven-publish")
    group = "com.mapstrix"
    version = rootProject.property("version") as String
    extensions.configure<PublishingExtension> {
        repositories { maven { name = "Mapstrix"; url = uri(mapstrixRepo.get()) } }
        // Maven Central asks for these details and a javadoc jar with every library.
        val javadocJar = tasks.register<Jar>("javadocJar") {
            archiveClassifier.set("javadoc")
            from(rootProject.file("README.md"))
        }
        publications.withType<MavenPublication>().configureEach {
            artifact(javadocJar)
            pom {
                name.set(project.name)
                description.set(published.getValue(project.name))
                url.set("https://mapstrix.com/docs/android")
                licenses { license { name.set("Apache-2.0"); url.set("https://www.apache.org/licenses/LICENSE-2.0.txt") } }
                developers { developer { name.set("Mapstrix"); email.set("support@mapstrix.com"); url.set("https://mapstrix.com") } }
                scm { url.set("https://github.com/Mapstrix/mapstrix-android"); connection.set("scm:git:https://github.com/Mapstrix/mapstrix-android.git") }
            }
        }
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
