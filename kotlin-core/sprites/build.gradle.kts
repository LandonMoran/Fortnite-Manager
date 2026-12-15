plugins {
    kotlin("jvm")
}

// The Sprites tab: his own Sprites from the Magpie inventory, the plain names
// from fn-api.cc, and the Sprite XP curve.
//
// A plain JVM module like locker and progress, so its tests run on a normal JVM
// with no emulator. It is read only: one POST mints an EOS token, two GETs read
// the inventory and the free catalogue. There is no claim, no extract, no equip
// and no buy anywhere in this module.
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
