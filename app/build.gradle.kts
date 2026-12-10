plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}
val applicationToken = providers.environmentVariable("YUMMY_APPLICATION_TOKEN").orElse("").get().trim()
require(applicationToken.none { it.isISOControl() || it == '"' || it == '\\' }) { "Invalid YummyAnime application token" }

android {
    namespace = "dev.yummyglass.app"
    compileSdk = 37
    defaultConfig {
        applicationId = "dev.yummyglass.app"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        testInstrumentationRunnerArguments["notAnnotation"] = if (applicationToken.isBlank())
            "dev.yummyglass.app.RequiresExternalSetup" else "dev.yummyglass.app.ManualInstrumentedTest"
        minSdk = 26
        targetSdk = 36
        buildConfigField("String", "YUMMY_APPLICATION_TOKEN", "\"" + applicationToken + "\"")
        buildConfigField("boolean", "DEMO_MEDIA", "false")
        buildConfigField("boolean", "EMBEDDED_PLAYBACK", "false")
        versionCode = 14
        versionName = "0.9.0"
    }
    buildTypes {
        debug {
            buildConfigField("boolean", "EMBEDDED_PLAYBACK", "true")
            buildConfigField("boolean", "DEMO_MEDIA", "true")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
        create("alpha") {
            initWith(getByName("release"))
            applicationIdSuffix = ".alpha"
            versionNameSuffix = "-beta.2"
            buildConfigField("boolean", "EMBEDDED_PLAYBACK", "true")
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("release")
        }
        create("optimized") {
            initWith(getByName("release"))
            applicationIdSuffix = ".optimized"
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("release")
            buildConfigField("String", "YUMMY_APPLICATION_TOKEN", "\"\"")
            buildConfigField("boolean", "DEMO_MEDIA", "true")
        }
    }
    sourceSets {
        getByName("test").kotlin.directories += "src/sharedTest/java"
        getByName("androidTest").kotlin.directories += "src/sharedTest/java"
    }
    buildFeatures { compose = true; buildConfig = true }
}
dependencies {
    implementation("com.google.guava:guava:33.7.2-android") // GHSA-xxph-c9ww-hj94
    implementation("androidx.media3:media3-exoplayer:1.11.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.11.1")
    implementation("androidx.media3:media3-exoplayer-dash:1.11.1")
    implementation("androidx.media3:media3-ui:1.11.1")
    implementation("androidx.media3:media3-database:1.11.1")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.compose.ui:ui:1.12.1")
    implementation("androidx.compose.foundation:foundation:1.12.1")
    implementation("androidx.compose.material3:material3:1.4.0")
    implementation("androidx.compose.material:material-ripple:1.12.1")
    implementation("androidx.savedstate:savedstate:1.4.0")
    implementation("androidx.savedstate:savedstate-compose:1.4.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.10.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json-jvm:1.9.0")
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
}

val verifyReleaseConfiguration by tasks.registering {
    doLast {
        check(applicationToken.isNotBlank()) {
            "Release requires the registered application identifier."
        }
    }
}

tasks.matching { it.name == "preReleaseBuild" || it.name == "preAlphaBuild" }.configureEach {
    dependsOn(verifyReleaseConfiguration)
}
