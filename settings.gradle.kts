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
        maven {
            url = uri("https://maven.ghostscript.com")
            content {
                includeGroup("com.artifex.mupdf")
            }
        }
    }
}

rootProject.name = "OpenPrint"

include(":core:model")
include(":core:layout")
include(":protocol:pjl")
include(":protocol:ipp")
include(":protocol:transport")
include(":discovery:network")
include(":testing:fake-printer")
include(":app")
