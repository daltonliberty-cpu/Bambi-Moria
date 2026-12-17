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
    repositoriesMode.set(RepositoriesMode.PREFER_SETTINGS)
    repositories {
        google()
        mavenCentral()
        maven("https://jitpack.io")
    }
}

rootProject.name = "ShieldStream"

val smartTubeRoot = rootDir.resolve("third_party/SmartTube")
val sharedModulesRoot = smartTubeRoot.resolve("SharedModules")
val mediaServiceCoreRoot = smartTubeRoot.resolve("MediaServiceCore")
val exoplayerRoot = smartTubeRoot.resolve("exoplayer-amzn-2.10.6")

gradle.extensions.extraProperties.set("sharedModulesRoot", sharedModulesRoot)
gradle.extensions.extraProperties.set("sharedModulesConstants", sharedModulesRoot.resolve("constants.gradle"))
apply(from = sharedModulesRoot.resolve("core_settings.gradle"))

gradle.extensions.extraProperties.set("mediaServiceCoreRoot", mediaServiceCoreRoot)
apply(from = mediaServiceCoreRoot.resolve("core_settings.gradle"))

gradle.extensions.extraProperties.set("exoplayerRoot", exoplayerRoot)
gradle.extensions.extraProperties.set("exoplayerModulePrefix", "exoplayer-")
apply(from = exoplayerRoot.resolve("core_settings.gradle"))

include(":app")
include(":core:model")
include(":core:network")
include(":core:data")
include(":core:domain")
include(":core:media")
include(":core:ui")
include(":feature:home")
include(":feature:details")
include(":feature:player")
include(":feature:settings")

// SmartTube TV UI and its Android/Java support libraries.
include(":smarttube", ":common", ":chatkit", ":leanbackassistant",
        ":leanback-1.0.0", ":fragment-1.1.0", ":filepicker-lib",
        ":doubletapplayerview", ":slidableactivity")

project(":smarttube").projectDir = smartTubeRoot.resolve("smarttubetv")
project(":common").projectDir = smartTubeRoot.resolve("common")
project(":chatkit").projectDir = smartTubeRoot.resolve("chatkit")
project(":leanbackassistant").projectDir = smartTubeRoot.resolve("leanbackassistant")
project(":leanback-1.0.0").projectDir = smartTubeRoot.resolve("leanback-1.0.0")
project(":fragment-1.1.0").projectDir = smartTubeRoot.resolve("fragment-1.1.0")
project(":filepicker-lib").projectDir = smartTubeRoot.resolve("filepicker-lib")
project(":doubletapplayerview").projectDir = smartTubeRoot.resolve("doubletapplayerview")
project(":slidableactivity").projectDir = smartTubeRoot.resolve("slidableactivity")
