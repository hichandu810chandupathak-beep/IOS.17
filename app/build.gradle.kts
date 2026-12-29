plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.chandanpathak.ssecure"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.chandanpathak.ssecure"
        minSdk = 31
        targetSdk = 35
        versionCode = 6
        versionName = "0.6-beta"
    }
    // Fixed key from CI secrets, so updates install over the old app.
    val keyFile = System.getenv("SIGNING_FILE")
    if (!keyFile.isNullOrEmpty()) {
        signingConfigs.getByName("debug") {
            storeFile = file(keyFile)
            storeType = "PKCS12"
            storePassword = System.getenv("SIGNING_PASSWORD")
            keyAlias = "ssecure"
            keyPassword = System.getenv("SIGNING_PASSWORD")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
