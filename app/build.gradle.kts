plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val build = System.getenv("BUILD_NUMBER")?.toIntOrNull() ?: 0
val keystore: String? = System.getenv("KEYSTORE_FILE")

android {
    namespace = "com.sh4d.autocachecleaner"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.sh4d.autocachecleaner"
        minSdk = 30
        targetSdk = 34
        versionCode = 100 + build
        versionName = "2.0.$build"
    }

    signingConfigs {
        if (keystore != null) create("release") {
            storeFile = file(keystore)
            storePassword = System.getenv("KEYSTORE_PASSWORD")
            keyAlias = System.getenv("KEY_ALIAS")
            keyPassword = System.getenv("KEY_PASSWORD")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            // without your own key the APK is signed with a throwaway debug key
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { aidl = true }
    packaging { jniLibs.useLegacyPackaging = true }
    lint { checkReleaseBuilds = false }
}

dependencies {
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")
}
