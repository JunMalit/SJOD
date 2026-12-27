plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "io.github.pixelgridiron"
    compileSdk = 35

    defaultConfig {
        applicationId = "io.github.pixelgridiron"
        minSdk = 24
        targetSdk = 34
        versionCode = 11
        versionName = "0.11"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
}
