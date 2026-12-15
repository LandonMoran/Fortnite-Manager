plugins {
    kotlin("jvm")
}

// The app's one shared HTTP client source lives in kotlin-core/http. It is
// compiled into this module as well, so endpoint-kotlin and the Android app send
// every request through the same code instead of two copies.
sourceSets {
    main {
        kotlin.srcDir("../../kotlin-core/http/src/main/kotlin")
    }
}

dependencies {
    // Gson is part of the public API: clients expose JsonObject for meta and config.
    api(libs.gson)
    implementation(libs.okhttp)
    implementation(libs.okhttp.logging)
    implementation(libs.kotlinx.datetime)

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
