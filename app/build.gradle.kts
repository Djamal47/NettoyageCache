
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "fr.nettoyagecache"
    compileSdk = 35

    defaultConfig {
        applicationId = "fr.nettoyagecache"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"
    }
}
