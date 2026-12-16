plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.roborazzi)
}

android {
    namespace = "de.networkxxiii.fernseher"
    compileSdk = 36

    defaultConfig {
        // Permanent after the first Play upload (docs/plan.md, "Name and ID"). Debug adds ".debug".
        applicationId = "de.networkxxiii.televisor"
        minSdk = 26
        targetSdk = 36
        versionCode = 11
        versionName = "0.11.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    androidResources {
        // German is the default language (res/resources.properties), English the second.
        generateLocaleConfig = true
        localeFilters += listOf("de", "en")
    }
    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-dev"
        }
        release {
            // Unsigned: the owner signs the bundle locally with the upload key (docs/plan.md, "Release flow").
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true }
    packaging { resources.excludes += "/META-INF/{AL2.0,LGPL2.1}" }
    lint {
        warningsAsErrors = true
        lintConfig = rootProject.file("lint.xml")
    }
    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all { it.systemProperty("user.timezone", "UTC") }
        }
    }
}

kotlin { jvmToolchain(17) }

dependencies {
    implementation(project(":core:ui"))
    implementation(project(":core:data"))
    // The Android TV screens (M6): the same app and bundle; TVs start TvActivity from the launcher.
    implementation(project(":tv"))
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.navigation.compose)
    implementation(libs.serialization.json)
    implementation(libs.work.runtime)
    implementation(libs.browser)
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.ui.compose)
    implementation(libs.compose.tooling.preview)
    debugImplementation(libs.compose.tooling)
    debugImplementation(libs.compose.ui.test.manifest)

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.ext)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test)
    testImplementation(libs.espresso.core)
    testImplementation(libs.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    testImplementation(libs.roborazzi.rule)
    testImplementation(libs.work.testing)

    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.compose.ui.test)
    androidTestImplementation(libs.androidx.test.ext)
    androidTestImplementation(libs.espresso.core)
}

// Reference screenshots live in the repository; CI verifies against them (verifyRoborazziDebug).
roborazzi {
    outputDir.set(file("src/test/screenshots"))
}

// Every artifact the release app ships must be named in the in-app licence list, one by one or by a
// group rule ("androidx.*"). Transitive dependencies are where this drifts; CI runs this check.
val checkLicenceCoverage by tasks.registering {
    group = "verification"
    description = "Fails when a release runtime artifact isn't covered by assets/licenses/oss_licenses.json, or a licence text it names is missing."
    val list = layout.projectDirectory.file("src/main/assets/licenses/oss_licenses.json")
    inputs.dir(layout.projectDirectory.dir("src/main/assets/licenses"))
    notCompatibleWithConfigurationCache("Resolves releaseRuntimeClasspath when run.")
    doLast {
        @Suppress("UNCHECKED_CAST")
        val entries = groovy.json.JsonSlurper().parse(list.asFile) as List<Map<String, Any?>>
        val rules = entries.flatMap { (it["covers"] as List<*>).map { rule -> rule.toString() } }
            .map { rule -> Regex(rule.split('*').joinToString(".*") { Regex.escape(it) }) }
        val shipped = configurations.getByName("releaseRuntimeClasspath").incoming.resolutionResult.allComponents
            .mapNotNull { it.id as? org.gradle.api.artifacts.component.ModuleComponentIdentifier }
            .map { "${it.group}:${it.module}" }.toSortedSet()
        val texts = entries.flatMap { (it["texts"] as List<*>).map { t -> t.toString() } }.toSortedSet()
        val missingTexts = texts.filter { !list.asFile.resolveSibling(it).isFile }
        if (missingTexts.isNotEmpty()) throw GradleException(
            "Licence texts named in oss_licenses.json but missing next to it:\n" + missingTexts.joinToString("\n"))
        val missing = shipped.filter { id -> rules.none { it.matches(id) } }
        if (missing.isNotEmpty()) throw GradleException(
            "Not in the licence list (src/main/assets/licenses/oss_licenses.json):\n" + missing.joinToString("\n"))
        logger.lifecycle("Licence coverage: ${shipped.size} release artifacts covered.")
    }
}
