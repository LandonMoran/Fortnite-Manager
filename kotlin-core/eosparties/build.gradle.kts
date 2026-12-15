plugins {
    kotlin("jvm")
}

// A plain JVM module: the Android app and any future desktop build can use it,
// and the tests run without an emulator. The shared OkHttp client lives in :http.
dependencies {
    implementation(project(":http"))
    implementation(libs.kotlinx.datetime)
    testImplementation(libs.junit4)
}

tasks.test {
    testLogging {
        events("passed", "failed", "skipped")
        showStandardStreams = false
    }
}
