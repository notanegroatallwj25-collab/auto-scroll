plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "com.smartscroll.accessibility"
    compileSdk = 36
    defaultConfig {
        minSdk = 26
        consumerProguardFiles("consumer-rules.pro")
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    api(project(":scrolling"))
    api(project(":settings"))
    api(project(":statistics"))
    implementation(libs.core.ktx)
    implementation(libs.coroutines.android)
    implementation(libs.mlkit.text)
}
