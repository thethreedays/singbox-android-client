plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
}

android {
    namespace = "io.github.thethreedays.singboxclient.libbox"
    compileSdk = 35
    defaultConfig { minSdk = 26 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
    kotlinOptions { jvmTarget = "21" }
}

dependencies {
    implementation(project(":core-api"))
    implementation(libs.kotlinx.coroutines.android)
    // 只在 settings.gradle.kts 发现这个文件时，本模块才会被 include。
    implementation(files("libs/libbox.aar"))
}
