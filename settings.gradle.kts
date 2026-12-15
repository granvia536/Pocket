pluginManagement {
    repositories {
        google()
        // Google-hosted Maven Central mirror avoids intermittent Central 429 responses in CI.
        maven {
            url = uri("https://maven-central-eu.storage-download.googleapis.com/maven2/")
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        maven {
            url = uri("https://maven-central-eu.storage-download.googleapis.com/maven2/")
        }
        mavenCentral()
    }
}

rootProject.name = "Pocket"
include(":app")
