// Test-only stand-in that uses YouTube's package name, so the emulator can test the guard.
plugins {
    id("com.android.application")
}
android {
    namespace = "com.tubetax.fakeyt"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.google.android.youtube"
        minSdk = 26
        targetSdk = 35
    }
}
