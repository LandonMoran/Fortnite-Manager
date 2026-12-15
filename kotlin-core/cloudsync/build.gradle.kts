plugins {
    kotlin("jvm")
}

dependencies {
    // The one place that sets the `requests` User-Agent lives in epic-auth.
    implementation(project(":epic-auth"))
    // Parses the cloud-storage and token responses, and keeps their key order.
    implementation(libs.gson)
    testImplementation(platform(libs.junit5.bom))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

tasks.test {
    useJUnitPlatform()
}
