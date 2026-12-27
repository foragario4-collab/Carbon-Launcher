plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "at.carbonos.telefon"
    compileSdk = 34

    defaultConfig {
        applicationId = "at.carbonos.telefon"
        minSdk = 31
        targetSdk = 34
        // Jeder Bau auf GitHub bekommt eine höhere Nummer.
        val run = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()
        versionCode = run
        versionName = "0.1.$run"
    }

    // Eigener Schlüssel aus den GitHub-Secrets, wenn vorhanden (siehe README).
    val store = file("carbon.keystore")
    val pass = System.getenv("SIGNING_PASSWORD")?.trim()
    val own = store.exists() && !pass.isNullOrEmpty()
    signingConfigs {
        if (own) create("carbon") {
            storeFile = store
            storePassword = pass
            keyAlias = "carbon"
            keyPassword = pass
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName(if (own) "carbon" else "debug")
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
}
