rootProject.name = "endpoint-kotlin"

include(":fortnite-api")
include(":cli")

// The shared version catalog and the shared HTTP client source live in the root project.
dependencyResolutionManagement {
    versionCatalogs {
        create("libs") {
            from(files("../gradle/libs.versions.toml"))
        }
    }
}
