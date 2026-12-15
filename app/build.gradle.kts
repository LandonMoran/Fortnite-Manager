import org.gradle.api.tasks.testing.Test

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// The release key comes only from the environment. The value is set by the
// release workflow from repository secrets; it is never written to this tree.
val releaseKeystorePath = System.getenv("KEYSTORE_FILE")?.takeIf { it.isNotBlank() }
val releaseStorePassword = System.getenv("KEYSTORE_PASSWORD")
val releaseKeyAlias = System.getenv("KEY_ALIAS")
val releaseKeyPassword = System.getenv("KEY_PASSWORD")
val releaseSigningReady = releaseKeystorePath != null &&
    !releaseStorePassword.isNullOrBlank() &&
    !releaseKeyAlias.isNullOrBlank() &&
    !releaseKeyPassword.isNullOrBlank()

android {
    namespace = "com.fortnitecloudsync"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.fortnitecloudsync"
        minSdk = 26
        targetSdk = 34
        versionCode = 67
        versionName = "1.0.65"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // The app has one language and no translated resources.
        resourceConfigurations += listOf("en")
        vectorDrawables {
            useSupportLibrary = true
        }
    }

    // Release APKs are signed with a private key that is NOT in this repository.
    // The key is an Actions secret, written to a temporary file by
    // .github/workflows/release.yml for the signing step only and then deleted.
    // With no key in the environment there is no release signing config, so a
    // release cannot be signed with a repository key or a debug key.
    // See docs/RELEASE_SIGNING.md.
    signingConfigs {
        if (releaseSigningReady) {
            create("release") {
                storeFile = file(releaseKeystorePath!!)
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        release {
            // R8 code shrinking, obfuscation and resource shrinking compress the
            // Kotlin/Compose code. Verified on-device in 1.0.1-beta1; keep rules
            // live in proguard-rules.pro.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = if (releaseSigningReady) {
                signingConfigs.getByName("release")
            } else {
                null
            }
        }
        debug {
            isMinifyEnabled = false
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
    }
    sourceSets {
        getByName("main") {
            // The cosmetic name map lives in the locker module, one copy only. It
            // is packaged as an asset so Android can read it, because
            // getResourceAsStream on a jar entry is not reliable in an APK.
            assets.srcDir("${rootDir}/kotlin-core/locker/src/main/resources")
        }
    }
    testOptions {
        // The reading-rule tests draw real composables, so the resource table and
        // the Android framework must be on the unit-test classpath.
        unitTests {
            isIncludeAndroidResources = true
        }
    }
    composeOptions {
        kotlinCompilerExtensionVersion = "1.5.14"
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

// A release job sets this. Then a missing key stops the build at once, instead
// of producing an APK that is unsigned or signed by a key from the repository.
if (System.getenv("REQUIRE_RELEASE_SIGNING") == "1" && !releaseSigningReady) {
    throw GradleException(
        "Release signing key is missing: set KEYSTORE_FILE, KEYSTORE_PASSWORD, " +
            "KEY_ALIAS and KEY_PASSWORD (see docs/RELEASE_SIGNING.md)."
    )
}

// Maven Central rate-limits Robolectric's large android-all jar per IP with HTTP 429.
// The JVM tests fetch that jar from Google's Maven Central mirror instead.
tasks.withType<Test>().configureEach {
    systemProperty(
        "robolectric.dependency.repo.url",
        "https://maven-central.storage-download.googleapis.com/maven2",
    )
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.06.00")
    implementation(composeBom)

    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    // ViewModel + Lifecycle
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")

    // Coroutines
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    // Browser for OAuth login
    implementation("androidx.browser:browser:1.8.0")

    // The Kotlin port: the game's own settings, Epic sign-in and cloud storage. No Python.
    implementation(project(":settings-core"))
    implementation(project(":epic-auth"))
    implementation(project(":cloudsync"))
    implementation(project(":eosparties"))
    implementation(project(":partysocial"))
    implementation(project(":discovery"))
    implementation(project(":locker"))
    implementation(project(":shop"))
    implementation(project(":progress"))
    implementation(project(":presence"))
    implementation(project(":sprites"))

    testImplementation("junit:junit:4.13.2")
    // Compose semantics tests on the JVM: Robolectric runs the composables, and
    // the ui-test rule reads their nodes the way TalkBack does.
    testImplementation(composeBom)
    testImplementation("androidx.compose.ui:ui-test-junit4")
    testImplementation("androidx.compose.ui:ui-test-manifest")
    testImplementation("androidx.test.ext:junit:1.2.1")
    testImplementation("org.robolectric:robolectric:4.14.1")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.6.1")
    androidTestImplementation(composeBom)
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
