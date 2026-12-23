plugins { id("com.android.application") }
android {
    namespace = "io.github.ilshang2.shopkiosk"
    compileSdk = 35
    defaultConfig {
        applicationId = "io.github.ilshang2.shopkiosk"
        minSdk = 28
        targetSdk = 34
        versionCode = 1
        versionName = "1.0.0"
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    lint { abortOnError = false; checkReleaseBuilds = false }
    // 公開版用 debug 簽章；自己長期用的話請換成自己的金鑰
    buildTypes { release { isMinifyEnabled = false; signingConfig = signingConfigs.getByName("debug") } }
}
dependencies { implementation("com.google.zxing:core:3.5.3") }
