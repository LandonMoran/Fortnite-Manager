plugins {
    kotlin("jvm")
}

// A plain JVM module, like the others under kotlin-core: the Android app and any
// future desktop build can use it, and the tests run without an emulator.
// It borrows the party module's transport types and JSON reader, so it adds no
// dependency of its own to the APK.
dependencies {
    implementation(project(":eosparties"))
    implementation(libs.kotlinx.datetime)
    testImplementation(libs.junit4)
}

tasks.test {
    testLogging {
        events("passed", "failed", "skipped")
        showStandardStreams = false
    }
}
