pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "mapstrix-android"

include(":mapstrix-common")
include(":mapstrix-directions")
include(":mapstrix-navigation-core")
include(":mapstrix-maps")
include(":mapstrix-navigation")
include(":mapstrix-android-auto")
include(":sample")
include(":sample-automotive")
