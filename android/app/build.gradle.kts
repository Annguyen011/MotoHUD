plugins {
    id("com.android.application")
}

android {
    namespace = "vn.waydial.app"
    compileSdk = 36
    defaultConfig {
        applicationId = "vn.motohud.waydial"
        minSdk = 26
        targetSdk = 34
        versionCode = 34
        versionName = "0.18.0-motohud"
    }

    // Generated from the very same manifest as the lightweight SDK build.
    sourceSets.getByName("main").manifest.srcFile(rootProject.file(".build/gradle/AndroidManifest.xml"))
    buildFeatures {
        aidl = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    sourceSets.getByName("main").assets.setSrcDirs(emptyList<String>())
    buildTypes {
        debug {
            isMinifyEnabled = false
        }
    }
}

dependencies {
    implementation("org.conscrypt:conscrypt-android:2.10.0")
}
