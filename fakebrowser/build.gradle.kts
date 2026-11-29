// Test-only fake browser: plays a "video" with a real media session + media notification
// showing the site (like Chrome does), so the emulator can test browser YouTube counting.
plugins {
    id("com.android.application")
}
android {
    namespace = "com.tubetax.fakebrowser"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.tubetax.fakebrowser"
        minSdk = 26
        targetSdk = 35
    }
}
