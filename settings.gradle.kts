pluginManagement {
    repositories { google(); mavenCentral(); gradlePluginPortal() }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories { google(); mavenCentral() }
}
rootProject.name = "Corunner"
include(":app", ":gsm", ":gedeeld")

// De rekenkern van Haaik: kaarttegels, routezoeker, gpx en de verbinding met het horloge (git-submodule).
include(":core")
project(":core").projectDir = file("haaik/core")
