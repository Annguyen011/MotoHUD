plugins { id("com.android.application") }
android {
    namespace = "vn.motohud.nativeapp"
    compileSdk = 36
    defaultConfig {
        applicationId = "vn.motohud.nativeapp"
        minSdk = 26
        targetSdk = 35
        versionCode = 12
        versionName = "4.1.1-ble-recovery"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildTypes {
        release { isMinifyEnabled = false }
    }
}
dependencies { implementation("org.maplibre.gl:android-sdk:11.11.0"); testImplementation("junit:junit:4.13.2") }
