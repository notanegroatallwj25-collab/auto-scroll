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
rootProject.name = "SmartScroll"

// Pure Kotlin: no Android dependency, fully unit-testable on the JVM.
include(":platform", ":detection", ":scrolling")
// Android modules.
include(":settings", ":statistics", ":accessibility", ":ui", ":app")
