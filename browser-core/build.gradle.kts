plugins {
    id("com.android.library")
}

android {
    namespace = "com.milagrobrowser.core"
    compileSdk = 37
    buildToolsVersion = "37.0.0"

    defaultConfig {
        minSdk = 28
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

tasks.register<JavaExec>("verifyCorePolicies") {
    group = "verification"
    description = "Runs platform-independent browser core regression checks."
    dependsOn("compileDebugUnitTestKotlin")
    mainClass.set("com.milagrobrowser.core.BrowserCoreInvariantChecksKt")
    classpath = files(
        layout.buildDirectory.dir("intermediates/built_in_kotlinc/debugUnitTest/compileDebugUnitTestKotlin/classes"),
        layout.buildDirectory.dir("intermediates/built_in_kotlinc/debug/compileDebugKotlin/classes"),
        configurations.getByName("debugRuntimeClasspath")
    )
}
