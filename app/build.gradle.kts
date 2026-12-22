plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "at.carbonos.launcher"
    compileSdk = 34

    defaultConfig {
        applicationId = "at.carbonos.launcher"
        minSdk = 29
        targetSdk = 34
        // Jeder Bau auf GitHub bekommt eine höhere Nummer – daran erkennt die App ein Update.
        val run = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()
        versionCode = run
        versionName = "0.1.$run"
        buildConfigField("String", "UPDATE_REPO", "\"foragario4-collab/Carbon-Launcher\"")
    }

    // Der Signierschlüssel liegt NICHT im Repo, sondern als GitHub-Secret (siehe README).
    // Immer derselbe Schlüssel = neue Versionen lassen sich über die alte installieren.
    val signingPassword = System.getenv("SIGNING_PASSWORD")?.trim()
    signingConfigs {
        create("carbon") {
            storeFile = file("carbon.keystore")
            storePassword = signingPassword
            keyAlias = "carbon"
            keyPassword = signingPassword
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("carbon")
        }
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("carbon")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    // Stil-Hinweise von Android Lint sollen den Bau nie abbrechen.
    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.09.00")
    implementation(composeBom)
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.6")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.palette:palette-ktx:1.0.0")
}
