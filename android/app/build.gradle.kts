plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "ai.hermes.bridge"
    compileSdk = 34

    defaultConfig {
        applicationId = "ai.hermes.bridge"
        minSdk = 26
        targetSdk = 34
        val serial = (System.getenv("GITHUB_RUN_NUMBER")?.toInt() ?: 1)
        val attempt = (System.getenv("GITHUB_RUN_ATTEMPT")?.toInt() ?: 1)
        require(attempt in 1..99)
        versionCode = 10000 + serial * 100 + attempt
        versionName = "9.0.$serial.$attempt"
        if (project.hasProperty("preview")) {
            applicationId = "ai.hermes.bridge.personal"
            manifestPlaceholders["appTitle"] = "Hermes Personal"
        } else manifestPlaceholders["appTitle"] = "@string/app_name"
    }

    buildFeatures { compose = true }
    composeOptions { kotlinCompilerExtensionVersion = "1.5.11" }
    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation("androidx.work:work-runtime-ktx:2.9.1")
    implementation("androidx.security:security-crypto:1.1.0-alpha06")
    testImplementation("junit:junit:4.13.2")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.6.1")
    implementation("com.google.android.material:material:1.11.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    implementation(platform("androidx.compose:compose-bom:2024.09.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.9.0")
}
