// Test-only stand-in that uses Netflix's package name, so the emulator can test the guard.
plugins {
    id("com.android.application")
}
android {
    namespace = "com.tubetax.fakenetflix"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.netflix.mediaclient"
        minSdk = 26
        targetSdk = 35
    }
}
