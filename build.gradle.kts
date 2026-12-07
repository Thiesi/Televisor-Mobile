plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.roborazzi) apply false
}

// Robolectric would download its Android jar itself, from inside the test JVM, which bypasses Gradle's
// cache and proxy settings. Gradle resolves the jar instead, and the tests run Robolectric offline.
subprojects {
    pluginManager.withPlugin("com.android.base") {
        val androidAll = configurations.create("robolectricAndroidAll") { isTransitive = false }
        dependencies.add(androidAll.name, rootProject.libs.robolectric.android.all)
        val jarDir = layout.buildDirectory.dir("robolectric-jars")
        val syncJars = tasks.register<Sync>("syncRobolectricJars") {
            from(androidAll)
            into(jarDir)
        }
        tasks.withType<Test>().configureEach {
            dependsOn(syncJars)
            systemProperty("robolectric.offline", "true")
            systemProperty("robolectric.dependency.dir", jarDir.get().asFile.absolutePath)
        }
    }
}
