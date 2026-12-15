plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
    jacoco
}

kotlin {
    jvmToolchain(21)
}

tasks.jacocoTestReport {
    dependsOn(tasks.test)
    reports {
        html.required.set(true)
        xml.required.set(true)
    }
}

dependencies {
    implementation(project(":core-api"))
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.zxing)
    testImplementation(libs.junit)
}
