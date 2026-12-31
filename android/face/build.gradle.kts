// The LIFT watch face: a Watch Face Format (version 1) package with no code in it. It is built in CI
// to prove it builds and lints, and nowhere else: it is not in release.yml, is not signed, has no
// store listing and no download. Its complications are filled by LiftTodayComplicationService, which
// ships inside the Wear app.
plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "com.dugcanlift.liftwear.face"
    compileSdk { version = release(37) { minorApiLevel = 1 } }
    defaultConfig {
        applicationId = "com.dugcanlift.liftwear.face"
        minSdk = 33
        targetSdk = 37
        versionCode = 1
        versionName = "0.1"
    }
    buildTypes {
        release { isMinifyEnabled = false }
    }
}
