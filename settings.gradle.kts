pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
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

rootProject.name = "VEDIT-Studio"

include(":app")
include(":core:model")
include(":core:project")
include(":engine:media")
include(":engine:render")
include(":engine:audio")
include(":engine:export")
include(":core:data")
include(":core:ui")
include(":feature:media")
include(":feature:projects")
include(":feature:settings")
include(":feature:editor")
include(":feature:effects")
