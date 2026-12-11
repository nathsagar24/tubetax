// Test-only stand-in that uses Instagram's package name, so the emulator can test the guard.
plugins {
    id("com.android.application")
}
android {
    namespace = "com.tubetax.fakeinsta"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.instagram.android"
        minSdk = 26
        targetSdk = 35
    }
}
