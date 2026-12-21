plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val depo = System.getenv("GITHUB_REPOSITORY") ?: "resburakk/PastelTV"
val surumNo = (System.getenv("SURUM_NO") ?: "1").toInt()

android {
    namespace = "com.resburakk.pasteltv"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.resburakk.pasteltv"
        minSdk = 29
        targetSdk = 35
        versionCode = surumNo
        versionName = "1.$surumNo"
        buildConfigField("String", "LISTE_ADRESI",
            "\"https://raw.githubusercontent.com/$depo/main/yayin/kanallar.json\"")
    }
    signingConfigs {
        create("sabit") {
            storeFile = file("imza.keystore")
            storePassword = "pasteltv"
            keyAlias = "pasteltv"
            keyPassword = "pasteltv"
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("sabit")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true; buildConfig = true }
    lint { checkReleaseBuilds = false }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.media3:media3-exoplayer:1.5.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.5.1")
    implementation("androidx.media3:media3-ui:1.5.1")
    implementation("androidx.work:work-runtime-ktx:2.9.1")
    implementation("io.coil-kt:coil-compose:2.7.0")
    testImplementation("junit:junit:4.13.2")
}
