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
        // JitPack, for the extraction engine only: nothing else may be resolved from it.
        maven {
            url = uri("https://jitpack.io")
            content {
                includeGroup("com.github.teamnewpipe")
                includeGroup("com.github.TeamNewPipe")
                includeGroupByRegex("""com\.github\.(?i)teamnewpipe\..*""")
            }
        }
    }
}

rootProject.name = "momo-yt"
include(":plugin-youtube", ":plugin-api", ":slot-player")
