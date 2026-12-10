plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

// The Android TV screens (M6). A library the app includes: one app and one bundle for phones and
// TVs, sharing data, settings and the sign-in; TVs start TvActivity from their launcher. Its tests
// run in the app module, with the app's test data.
android {
    namespace = "de.networkxxiii.fernseher.tv"
    compileSdk = 36
    resourcePrefix = "tv_"

    defaultConfig {
        minSdk = 26
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true }
    lint {
        warningsAsErrors = true
        lintConfig = rootProject.file("lint.xml")
    }
}

kotlin { jvmToolchain(17) }

dependencies {
    implementation(project(":core:ui"))
    implementation(project(":core:data"))
    implementation(libs.tv.material)
    implementation(libs.zxing.core)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.lifecycle.viewmodel.compose)
}
