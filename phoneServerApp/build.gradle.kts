plugins {
    alias(libs.plugins.androidApplication)
}

android {
    namespace = "com.vibra.phoneserver"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.vibra.phoneserver"
        minSdk = 24
        targetSdk = 28
        versionCode = 1
        versionName = "1.0.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_1_8
        targetCompatibility = JavaVersion.VERSION_1_8
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.squareup.okio:okio:3.9.1")
    implementation("org.jetbrains.kotlin:kotlin-stdlib:2.1.0")
}
