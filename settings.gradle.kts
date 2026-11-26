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

rootProject.name = "lexpira"

include(":app")
include(":core:common")
include(":core:designsystem")
include(":core:database")
include(":core:document")
include(":core:pdf")
include(":core:pdf-edit")
include(":core:input")
include(":core:ink")
include(":core:annotation")
include(":core:dictionary")
include(":core:learning")
include(":core:security")
include(":core:ai:api")
include(":core:ai:domain")
include(":core:ai:provider-evren")
include(":core:ai:provider-openai")
include(":feature:library")
include(":feature:reader")
include(":feature:settings")
include(":feature:ai-settings")
include(":feature:annotate")
include(":feature:research")
include(":feature:dictionary")
include(":feature:learning")
include(":benchmark")
