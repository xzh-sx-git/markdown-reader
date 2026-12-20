plugins {
    id("com.android.application")
}

android {
    namespace = "com.example.markdownreader"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.example.markdownreader"
        minSdk = 26
        targetSdk = 37
        versionCode = 2
        versionName = "1.1.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
}
