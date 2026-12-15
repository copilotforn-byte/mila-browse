buildscript {
    repositories {
        google()
        maven { url = uri("https://maven-central.storage-download.googleapis.com/maven2/") }
        mavenCentral()
    }
    dependencies {
        // Pin KGP used by AGP 9 built-in Kotlin support; do not apply kotlin-android separately.
        classpath("org.jetbrains.kotlin:kotlin-gradle-plugin:2.5.0")
    }
}

plugins {
    id("com.android.application") version "9.4.1" apply false
    id("com.android.library") version "9.4.1" apply false
}


tasks.register("verifyCorePolicies") {
    group = "verification"
    description = "Runs core and app-level browser regression checks."
    dependsOn(":browser-core:verifyCorePolicies", ":app:verifyBrowserCorePolicies")
}
