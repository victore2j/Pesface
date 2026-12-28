plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
android {
    namespace = "com.pesfacestudio"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.pesfacestudio"
        minSdk = 26
        targetSdk = 35
        versionCode = 18
        versionName = "1.9.0"
    }
}
dependencies {
    implementation("androidx.activity:activity-ktx:1.9.3")
}
