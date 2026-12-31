plugins {
    id("com.android.application"); id("org.jetbrains.kotlin.android"); id("com.chaquo.python")
}
android {
    namespace = "com.pj.smarttgfile"; compileSdk = 34
    defaultConfig {
        applicationId = "com.pj.smarttgfile"; minSdk = 29; targetSdk = 34
        versionCode = 13; versionName = "6.2"
        ndk { abiFilters += listOf("arm64-v8a") }
    }
    signingConfigs { getByName("debug") { storeFile = file("signing.p12"); storeType = "pkcs12"; storePassword = "android"; keyAlias = "k"; keyPassword = "android" } }
    buildTypes { release { isMinifyEnabled = false; signingConfig = signingConfigs.getByName("debug") } }
    lint { checkReleaseBuilds = false }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}
dependencies { implementation("org.videolan.android:libvlc-all:3.6.0") }
chaquopy { defaultConfig {
    version = "3.11"
    pip { options("--prefer-binary"); install("telethon==1.36.0"); install("pycryptodome") }
} }
