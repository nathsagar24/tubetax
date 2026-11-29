plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.tubetax.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.tubetax.app"
        minSdk = 26
        targetSdk = 35
        // CI run number, so every build (and every Play upload) has a higher version.
        val run = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1
        versionCode = run
        versionName = "1.0.$run"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildFeatures { buildConfig = true }

    // Two versions from one codebase:
    //  sideload: the full app, including the uninstall lock (device admin, uninstall fee,
    //            charges for switching protections off).
    //  play:     for Google Play, which doesn't allow apps to block or charge for uninstalling.
    flavorDimensions += "store"
    productFlavors {
        create("sideload") {
            dimension = "store"
            buildConfigField("boolean", "LOCK_IN", "true")
        }
        create("play") {
            dimension = "store"
            buildConfigField("boolean", "LOCK_IN", "false")
        }
    }

    signingConfigs {
        // CI passes a fixed keystore so every build can be installed over the previous one.
        val ks = System.getenv("TUBETAX_KEYSTORE")
        if (ks != null && file(ks).exists()) {
            create("personal") {
                storeFile = file(ks)
                storePassword = System.getenv("TUBETAX_KEYSTORE_PASSWORD")
                keyAlias = "tubetax"
                keyPassword = System.getenv("TUBETAX_KEYSTORE_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("personal") ?: signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    lint {
        abortOnError = true
        checkReleaseBuilds = false
        disable += setOf("SetTextI18n", "HardcodedText", "MissingTranslation", "GradleDependency", "OldTargetApi", "AndroidGradlePluginVersion", "NewerVersionAvailable", "ObsoleteSdkInt")
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.activity:activity-ktx:1.9.3")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.work:work-runtime-ktx:2.9.1")
    implementation("com.google.zxing:core:3.5.3")
    // On-device text recognition (bundled model, no Google Play services needed) for UPI receipts.
    implementation("com.google.mlkit:text-recognition:16.0.1")

    androidTestImplementation("androidx.test:core:1.6.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test:rules:1.6.1")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.6.1")
}

