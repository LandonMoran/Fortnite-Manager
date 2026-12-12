plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.fortnitecloudsync"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.fortnitecloudsync"
        minSdk = 26
        targetSdk = 34
        versionCode = 34
        versionName = "1.0.32"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // The app has one language and no translated resources.
        resourceConfigurations += listOf("en")
        vectorDrawables {
            useSupportLibrary = true
        }
    }

    // One shared signing key for BOTH debug and release builds. It is committed
    // on purpose (app/debug.keystore) so every build — local, CI debug, CI
    // release — carries the same signature. That means the app updates in place
    // (no uninstall/reinstall), and a future public release can update over the
    // debug builds testers already have. This is a low-value distribution key
    // for a sideloaded app, not a secret.
    //
    // For a Play Store launch, provide a private key via CI secrets by setting
    // KEYSTORE_FILE, KEYSTORE_PASSWORD, KEY_ALIAS, KEY_PASSWORD — when present
    // they override the release signing below automatically.
    signingConfigs {
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "fortnite"
            keyAlias = "fortnite"
            keyPassword = "fortnite"
        }
    }

    val releaseKeystore = System.getenv("KEYSTORE_FILE")?.takeIf { it.isNotBlank() }
    if (releaseKeystore != null) {
        signingConfigs {
            create("release") {
                storeFile = file(releaseKeystore)
                storePassword = System.getenv("KEYSTORE_PASSWORD")
                keyAlias = System.getenv("KEY_ALIAS")
                keyPassword = System.getenv("KEY_PASSWORD")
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
            signingConfig = if (releaseKeystore != null) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
        }
        debug {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("debug")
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
    testOptions {
        // The reading-rule tests draw real composables, so the resource table and
        // the Android framework must be on the unit-test classpath.
        unitTests {
            isIncludeAndroidResources = true
        }
    }
    composeOptions {
        kotlinCompilerExtensionVersion = "1.5.11"
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.04.00")
    implementation(composeBom)

    implementation("androidx.core:core-ktx:1.13.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.7.0")
    implementation("androidx.activity:activity-compose:1.9.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    // ViewModel + Lifecycle
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.7.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.7.0")

    // Coroutines
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.0")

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
    testImplementation("androidx.test.ext:junit:1.1.5")
    testImplementation("org.robolectric:robolectric:4.12.2")
    androidTestImplementation("androidx.test.ext:junit:1.1.5")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.5.1")
    androidTestImplementation(composeBom)
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
