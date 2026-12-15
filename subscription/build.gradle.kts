plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}

kotlin {
    jvmToolchain(21)
}

dependencies {
    implementation(project(":core-api"))
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.zxing)
    testImplementation(libs.junit)
}
