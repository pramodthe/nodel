pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
// To try a change to relate-memory's core alone (pure Kotlin, so the prebuilt Android package and its engine stay),
// publish the core into a folder and set relateMemory.coreRepo=<that folder> and relateMemory.coreVersion=<its version>
// in local.properties (see app/build.gradle.kts). Unset, the pinned packages below are used as they are.
val relateMemoryCoreRepo: String? = file("local.properties").takeIf { it.exists() }?.readLines()
    ?.firstOrNull { it.trim().startsWith("relateMemory.coreRepo=") }?.substringAfter('=')?.trim()
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        if (relateMemoryCoreRepo != null) maven(file(relateMemoryCoreRepo)) {
            content { includeModule("io.github.pramodthe", "relate-memory-core") }
        }
        google()
        mavenCentral()
        // relate-memory's packages: its GitHub repo's "maven" branch is a Maven folder.
        maven("https://raw.githubusercontent.com/pramodthe/relate-memory/maven") {
            content { includeGroup("io.github.pramodthe") }
        }
    }
}
rootProject.name = "Brain2"
include(":app")

// relate-memory comes as pinned packages (app/build.gradle.kts). To try a change to the library itself, build it from
// its repo instead: set relateMemory.dir=<the repo's kotlin folder> in local.properties (its Android module needs
// Relate built first: run kotlin/scripts/build-relate-android.sh there once).
val relateMemoryDir: String? = file("local.properties").takeIf { it.exists() }?.readLines()
    ?.firstOrNull { it.trim().startsWith("relateMemory.dir=") }?.substringAfter('=')?.trim()
if (relateMemoryDir != null) {
    check(file(relateMemoryDir).resolve("settings.gradle.kts").exists()) { "relate-memory not found at ${file(relateMemoryDir)}" }
    includeBuild(relateMemoryDir) {
        dependencySubstitution {
            substitute(module("io.github.pramodthe:relate-memory-android")).using(project(":android"))
            substitute(module("io.github.pramodthe:relate-memory-adk")).using(project(":adk"))
        }
    }
}
