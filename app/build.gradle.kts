plugins {
    id("com.android.application")
}

android {
    namespace = "com.milagrobrowser.app"
    compileSdk = 37
    buildToolsVersion = "37.0.0"

    defaultConfig {
        applicationId = "com.milagrobrowser.app"
        minSdk = 28
        targetSdk = 37
        versionCode = 114
        versionName = "0.20.84"
    }



    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug { isMinifyEnabled = false }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    packaging {
        resources {
            excludes += setOf(
                "META-INF/AL2.0",
                "META-INF/LGPL2.1",
                "META-INF/LICENSE*",
                "META-INF/NOTICE*"
            )
        }
    }

    androidResources { localeFilters += listOf("en") }
}

dependencies {
    implementation("androidx.activity:activity:1.9.0")
    implementation("androidx.webkit:webkit:1.18.0")
    implementation("androidx.core:core:1.19.1")
    implementation("androidx.core:core-ktx:1.19.1")
    implementation("androidx.customview:customview:1.0.0")
}

// Dependency-free regression checks for the renderer budget policy. They run on the
// build JVM and do not require an Android emulator or a third-party test framework.
tasks.register<JavaExec>("verifyBrowserCorePolicies") {
    group = "verification"
    description = "Runs deterministic browser, profile-routing, tab and renderer policy regression checks."
    dependsOn("compileDebugUnitTestKotlin")
    mainClass.set("com.milagrobrowser.app.BrowserCorePolicyChecksKt")
    classpath = files(
        layout.buildDirectory.dir("intermediates/built_in_kotlinc/debugUnitTest/compileDebugUnitTestKotlin/classes"),
        layout.buildDirectory.dir("intermediates/built_in_kotlinc/debug/compileDebugKotlin/classes"),
        configurations.getByName("debugRuntimeClasspath")
    )
}

// Keep the earlier task name as a compatibility alias for existing local workflows.
tasks.register("verifyBrowserRendererPoolPolicy") {
    group = "verification"
    description = "Compatibility alias for verifyBrowserCorePolicies."
    dependsOn("verifyBrowserCorePolicies")
}
