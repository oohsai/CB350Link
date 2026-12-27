plugins {
    id("com.android.application") version "9.5.1"
}

android {
    namespace = "io.github.oohsai.cb350link"
    compileSdk = 36
    defaultConfig {
        applicationId = "io.github.oohsai.cb350link"
        minSdk = 31
        targetSdk = 36
        versionCode = 1
        versionName = "0.1"
        testInstrumentationRunner = "io.github.oohsai.cb350link.TurnPoster"
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
}
