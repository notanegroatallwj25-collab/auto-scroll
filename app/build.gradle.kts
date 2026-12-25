import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// Release signing key; both files are private and git-ignored. Without them the release APK is unsigned.
val keystore = Properties().apply {
    rootProject.file("keystore.properties").takeIf { it.exists() }?.inputStream()?.use(::load)
}

android {
    namespace = "com.smartscroll.app"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.smartscroll.app"
        minSdk = 26
        targetSdk = 36
        versionCode = 12
        versionName = "1.5.2"
    }
    if (!keystore.isEmpty) {
        signingConfigs.create("release") {
            storeFile = rootProject.file(keystore.getProperty("storeFile"))
            keyAlias = keystore.getProperty("keyAlias")
            storePassword = keystore.getProperty("password")
            keyPassword = keystore.getProperty("password")
        }
    }
    buildTypes {
        release {
            signingConfig = signingConfigs.findByName("release")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(project(":ui"))
    implementation(project(":accessibility"))
    implementation(libs.activity.compose)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
}
