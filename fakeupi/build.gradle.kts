// Test-only fake UPI app: accepts upi://pay links and reports SUCCESS, like a real UPI app would.
plugins {
    id("com.android.application")
}
android {
    namespace = "com.tubetax.fakeupi"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.tubetax.fakeupi"
        minSdk = 26
        targetSdk = 35
    }
}
