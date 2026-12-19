plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
android {
    namespace = "com.example.offlinevoice"
    compileSdk = 34
    defaultConfig {
        applicationId = "com.example.offlinevoice"
        minSdk = 28
        targetSdk = 34
        versionCode = 1
        versionName = "1.0"
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    implementation("net.java.dev.jna:jna:5.13.0@aar")        // required by Vosk
    implementation("com.alphacephei:vosk-android:0.3.47")    // offline speech recognition (Apache-2.0)
}
