plugins {
    kotlin("jvm")
}

// The Fortnite item shop: the catalog, the purchase history, and the two MCP
// writes (buy and refund) that the screen asks about twice or once.
//
// A plain JVM module like locker, for the same reason: its tests run on a
// normal JVM, with no emulator and no live call.
dependencies {
    // The transport, the JSON reader and the one user agent live in eosparties.
    implementation(project(":eosparties"))
    // Item names are said the same way in the shop and in the locker.
    implementation(project(":locker"))
    testImplementation(libs.junit4)
}

tasks.test {
    testLogging {
        events("passed", "failed", "skipped")
        showStandardStreams = false
    }
}
