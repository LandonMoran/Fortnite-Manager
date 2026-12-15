plugins {
    kotlin("jvm") version "2.0.21" apply false
}

allprojects {
    group = "com.fortnitecloud.endpoint"
    version = "0.1.0"

    repositories {
        google()
        maven("https://maven-central.storage-download.googleapis.com/maven2/")
        mavenCentral()
    }
}
