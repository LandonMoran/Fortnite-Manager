pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com[.]android.*")
                includeGroupByRegex("com[.]google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        maven("https://maven-central.storage-download.googleapis.com/maven2/")
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        maven("https://maven-central.storage-download.googleapis.com/maven2/")
        mavenCentral()
    }
}

rootProject.name = "FortniteCloudSettingsSync"
include(":app")

// The shared HTTP client and small cross-module helpers. Every Epic request that
// can use OkHttp goes through this one client.
include(":http")
project(":http").projectDir = file("kotlin-core/http")

// The Kotlin port of the game's settings reader, Epic sign-in and cloud storage. They are plain
// JVM modules, built by the same Gradle run as the app.
include(
    ":settings-core",
    ":epic-auth",
    ":cloudsync",
    ":eosparties",
    ":partysocial",
    ":discovery",
    ":locker",
    ":shop",
    ":progress",
    ":presence",
    ":sprites",
)
project(":settings-core").projectDir = file("kotlin-core/settings-core")
project(":epic-auth").projectDir = file("kotlin-core/epic-auth")
project(":cloudsync").projectDir = file("kotlin-core/cloudsync")
project(":eosparties").projectDir = file("kotlin-core/eosparties")
project(":partysocial").projectDir = file("kotlin-core/partysocial")
project(":discovery").projectDir = file("kotlin-core/discovery")
project(":locker").projectDir = file("kotlin-core/locker")
project(":shop").projectDir = file("kotlin-core/shop")
project(":progress").projectDir = file("kotlin-core/progress")
project(":presence").projectDir = file("kotlin-core/presence")
project(":sprites").projectDir = file("kotlin-core/sprites")
