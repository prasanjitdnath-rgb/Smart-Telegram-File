plugins {
    id("com.android.application"); id("org.jetbrains.kotlin.android"); id("com.chaquo.python")
}
android {
    namespace = "com.pj.smarttgfile"; compileSdk = 34
    defaultConfig {
        applicationId = "com.pj.smarttgfile"; minSdk = 29; targetSdk = 34
        versionCode = 1; versionName = "1.0"
        ndk { abiFilters += listOf("arm64-v8a") }
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}
chaquopy { defaultConfig {
    version = "3.11"
    pip { options("--prefer-binary"); install("telethon==1.36.0"); install("pycryptodome") }
} }
