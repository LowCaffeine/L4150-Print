plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.l4150print.app"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.l4150print.app"
        minSdk = 26
        targetSdk = 37
        versionCode = 10
        versionName = "1.0.1"
    }

    buildTypes {
        release {
            // The key every earlier version was signed with, so that 1.0 installs over them and keeps their data.
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures { compose = true }
}

dependencies {
    implementation(project(":core"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.pdfium.android)
    implementation(libs.pdfium.android.core)
}
