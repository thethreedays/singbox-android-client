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
    // AGP 8 不允许 Android library 再打包本地 AAR。编译期只引用类型，
    // 真正的 classes 和 jni 由 app 模块 implementation 同一份 libbox.aar。
    compileOnly(files("libs/libbox.aar"))
}
