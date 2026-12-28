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

rootProject.name = "maya-stub-apps"
include(":core")
include(":whatsapp", ":youtube", ":swiggy", ":spotify", ":maps", ":instagram", ":rapido", ":chennaione")
