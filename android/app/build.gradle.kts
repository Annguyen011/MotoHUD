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
        versionCode = 15
        versionName = "0.7.2-lcd147-gradle"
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
    androidResources {
        noCompress += "wdh"
    }
    buildTypes {
        debug {
            isMinifyEnabled = false
        }
    }
}
