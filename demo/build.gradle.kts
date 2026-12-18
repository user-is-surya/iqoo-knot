plugins {
    alias(libs.plugins.android.application)
}

// A tiny offline shop app, only for showing Knot Fill and Knot Agent on another app.
android {
    namespace = "com.codefathers.knotdemo"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }
    defaultConfig {
        applicationId = "com.codefathers.knotdemo"
        minSdk = 29
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
