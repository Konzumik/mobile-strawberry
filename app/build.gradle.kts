plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "dev.konzumik.mobstraw"
    compileSdk = 36

    defaultConfig {
        applicationId = "dev.konzumik.mobstraw"
        targetSdk = 36
        versionCode = 7
        versionName = "0.5.1"
    }

    // Same code, two minimum Android versions: the code checks the system version at runtime.
    flavorDimensions += "android"
    productFlavors {
        create("modern") {
            dimension = "android"
            minSdk = 33
        }
        create("legacy") {
            dimension = "android"
            minSdk = 26
            versionNameSuffix = "-android8"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2026.06.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")

    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.activity:activity-compose:1.12.4")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.10.0")

    implementation("androidx.media3:media3-exoplayer:1.10.1")
    implementation("androidx.media3:media3-session:1.10.1")
}

/** ./gradlew dist → dist/MobileStrawberry-<version>.apk and dist/MobileStrawberry-<version>-android8.apk */
tasks.register<Copy>("dist") {
    dependsOn("assembleModernRelease", "assembleLegacyRelease")
    val version = android.defaultConfig.versionName
    from(layout.buildDirectory.dir("outputs/apk")) { include("**/*-release.apk") }
    into(rootProject.layout.projectDirectory.dir("dist"))
    eachFile { path = name }
    includeEmptyDirs = false
    rename("app-modern-release.apk", "MobileStrawberry-$version.apk")
    rename("app-legacy-release.apk", "MobileStrawberry-$version-android8.apk")
}
