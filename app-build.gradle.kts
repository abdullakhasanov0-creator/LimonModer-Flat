plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }
android {
    namespace = "mod.club"
    compileSdk = 34
    defaultConfig {
        applicationId = "mod.club"
        minSdk = 26
        targetSdk = 34
        versionCode = 4
        versionName = "2.1"
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
    }
    signingConfigs { getByName("debug") {
        storeFile = rootProject.file("debug.keystore"); storePassword = "android"
        keyAlias = "androiddebugkey"; keyPassword = "android"
    } }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}
dependencies { implementation("com.github.tdlibx:td:1.8.56") }
