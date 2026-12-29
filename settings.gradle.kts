pluginManagement {
    includeBuild("build-logic")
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

rootProject.name = "maya"

include(":app")
include(":core:contracts")
include(":core:testkit")
include(":core:text")
include(":core:telemetry")
include(":core:understand")
include(":core:resolve")
include(":core:dialogue")
include(":core:policy")
include(":core:screen")
include(":core:appmodels")
include(":core:flow")
include(":core:speech")
include(":core:memory")
include(":core:orchestrator")
include(":platform:sarvam")
include(":platform:audio")
include(":platform:screen")
include(":platform:store")
include(":platform:noui")
include(":platform:flowexec")
include(":tools:probe-app")
