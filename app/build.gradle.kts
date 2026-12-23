import java.security.KeyStore
import java.security.MessageDigest

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    id("app.cash.paparazzi") version "1.3.5"
}

android {
    namespace = "io.github.thethreedays.singboxclient"
    compileSdk = 35

    defaultConfig {
        applicationId = "io.github.thethreedays.singboxclient"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"
        // 构建时钉住调试证书的哈希。重签名之后对不上，只警告，不阻止启动。
        // 证书不存在时留空，避免在没有 keytool 的环境里误报。
        buildConfigField("String", "SIGNING_SHA256", "\"${debugCertSha256()}\"")
    }

    signingConfigs {
        val storeFilePath = System.getenv("RELEASE_STORE_FILE") ?: (project.findProperty("RELEASE_STORE_FILE") as? String)
        if (!storeFilePath.isNullOrBlank()) {
            create("release") {
                storeFile = file(storeFilePath)
                storePassword = System.getenv("RELEASE_STORE_PASSWORD") ?: (project.findProperty("RELEASE_STORE_PASSWORD") as? String)
                keyAlias = System.getenv("RELEASE_KEY_ALIAS") ?: (project.findProperty("RELEASE_KEY_ALIAS") as? String)
                keyPassword = System.getenv("RELEASE_KEY_PASSWORD") ?: (project.findProperty("RELEASE_KEY_PASSWORD") as? String)
            }
        }
    }

    buildTypes {
        release {
            // R8 全模式压缩发布包。调试包不压缩，方便看崩溃栈。
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfigs.findByName("release")?.let { signingConfig = it }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    splits {
        abi {
            isEnable = true
            reset()
            include("armeabi-v7a", "arm64-v8a", "x86_64")
            isUniversalApk = true
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
    kotlinOptions { jvmTarget = "21" }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
        jniLibs {
            // 压缩进 APK。安装时再解压，解压后的 ELF 仍按 16 KB 对齐。
            useLegacyPackaging = true
        }
    }
    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
}

// 截图测试只在 -Phangxian.screenshots=true 时跑，不挡日常的 test。
// 布局库在 JVM 里画 Compose，不需要模拟器。
tasks.withType<Test>().configureEach {
    if (project.findProperty("hangxian.screenshots") != "true") {
        exclude("**/screenshots/**")
    }
}

fun debugCertSha256(): String {
    val keystore = file("${System.getProperty("user.home")}/.android/debug.keystore")
    if (!keystore.exists()) {
        val keytool = System.getProperty("java.home")?.let { file("$it/bin/keytool") }
        if (keytool == null || !keytool.exists()) return ""
        keystore.parentFile.mkdirs()
        exec {
            commandLine(
                keytool.absolutePath, "-genkeypair", "-keystore", keystore.absolutePath,
                "-storepass", "android", "-alias", "androiddebugkey", "-keypass", "android",
                "-keyalg", "RSA", "-keysize", "2048", "-validity", "10000",
                "-dname", "CN=Android Debug,O=Android,C=US",
            )
        }
    }
    return try {
        val store = KeyStore.getInstance("PKCS12")
        keystore.inputStream().use { store.load(it, "android".toCharArray()) }
        val cert = store.getCertificate("androiddebugkey") ?: return ""
        MessageDigest.getInstance("SHA-256").digest(cert.encoded).joinToString("") { "%02x".format(it) }
    } catch (_: Exception) {
        try {
            val store = KeyStore.getInstance("JKS")
            keystore.inputStream().use { store.load(it, "android".toCharArray()) }
            val cert = store.getCertificate("androiddebugkey") ?: return ""
            MessageDigest.getInstance("SHA-256").digest(cert.encoded).joinToString("") { "%02x".format(it) }
        } catch (_: Exception) {
            ""
        }
    }
}

dependencies {
    implementation(project(":core-api"))
    implementation(project(":subscription"))
    implementation(project(":storage"))
    implementation(project(":tunnel"))
    if (rootProject.file("core-libbox/libs/libbox.aar").exists()) {
        implementation(project(":core-libbox"))
        implementation(files("../core-libbox/libs/libbox.aar"))
    } else {
        implementation(project(":core-stub"))
    }

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.icons)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.activity.compose)
    // 生物识别把 Fragment 拉到 1.2.5。Activity Result 需要至少 1.3，否则发布包的 lintVital 会失败。
    implementation(libs.androidx.fragment)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.core.ktx)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.androidx.work)
    implementation(libs.androidx.biometric)
    implementation(libs.androidx.glance)
    implementation(libs.androidx.glance.material3)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.leakcanary)
    implementation(libs.androidx.profileinstaller)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.kotlinx.coroutines.android)
}
