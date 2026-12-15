plugins {
    kotlin("jvm")
}

// Epic text chat: DMs and party chat, as FA11y does them (lib/utilities/epic_chat.py).
// A plain JVM module like eosparties, and for the same reason: its tests run on a
// normal JVM, with no emulator.
dependencies {
    // The chat module reuses the party module's transport and JSON reader, so the
    // app keeps one HTTP path and one user agent.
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
