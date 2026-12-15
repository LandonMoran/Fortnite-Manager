plugins {
    kotlin("jvm")
}

// The Fortnite Locker service: the athena loadout group, owned cosmetics, saved
// presets and the archived flag on the athena profile.
//
// A plain JVM module like eosparties, for the same reason: its tests run on a
// normal JVM, with no emulator.
dependencies {
    // The transport, the JSON reader and the one user agent live in eosparties.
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
