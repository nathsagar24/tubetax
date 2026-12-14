pluginManagement {
    repositories { google(); mavenCentral(); gradlePluginPortal() }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories { google(); mavenCentral() }
}
rootProject.name = "TubeTax"
include(":app")
include(":fakeyoutube")
include(":fakeupi")
include(":fakebrowser")
include(":fakeinstagram")
include(":fakenetflix")
