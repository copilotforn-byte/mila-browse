buildscript {
    repositories {
        google()
        mavenCentral()
    }
    dependencies {
        // Pin KGP used by AGP 9 built-in Kotlin support; do not apply kotlin-android separately.
        classpath("org.jetbrains.kotlin:kotlin-gradle-plugin:2.5.0")
    }
}

plugins {
    id("com.android.application") version "9.4.1" apply false
}
