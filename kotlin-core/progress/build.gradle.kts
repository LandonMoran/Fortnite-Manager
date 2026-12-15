plugins {
    kotlin("jvm")
}

// The Progress and Passes screens: the athena stats and quests, the quest text
// from fn-api.cc, and the season pass payload from osirion.
//
// A plain JVM module like locker, so its tests run on a normal JVM with no
// emulator. Every read is a GET; this module holds no write of any kind.
dependencies {
    implementation(project(":eosparties"))
    implementation(project(":http"))
    // Item names are said the same way as in the locker and the shop.
    implementation(project(":locker"))
    implementation(libs.kotlinx.datetime)
    testImplementation(libs.junit4)
}

tasks.test {
    testLogging {
        events("passed", "failed", "skipped")
        showStandardStreams = false
    }
}
