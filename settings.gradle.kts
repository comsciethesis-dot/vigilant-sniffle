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
        // sherpa-onnx (Milestone 7) publishes its Android library only as a file on its GitHub releases. Only that
        // group comes from here, and :ai:speech checks the file's SHA-256 before any build uses it (DEPENDENCIES.md).
        exclusiveContent {
            forRepository {
                ivy("https://github.com/k2-fsa/sherpa-onnx/releases/download") {
                    name = "sherpa-onnx GitHub releases"
                    patternLayout { artifact("v[revision]/[artifact]-[revision].[ext]") }
                    metadataSources { artifact() }
                }
            }
            filter { includeGroup("com.k2fsa.sherpa.onnx") }
        }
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
include(":ai:speech")
include(":ai:vision")
include(":ai:runtime")
include(":feature:ai")
