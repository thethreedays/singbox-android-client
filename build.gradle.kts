plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.compose.desktop) apply false
}

// core-api 和 subscription 必须能在没有 Android SDK 的 JVM 上测试。
// 挂在 test 上，因为 CI 跑的是 test，不是单独的 check。
tasks.register("checkModuleBoundaries") {
    group = "verification"
    doLast {
        val pattern = Regex("(?m)^\\s*import\\s+(android|androidx)\\.")
        val bad = ArrayList<String>()
        listOf(file("core-api/src"), file("subscription/src")).forEach { root ->
            if (!root.isDirectory) return@forEach
            root.walkTopDown().filter { it.isFile && it.extension == "kt" }.forEach { source ->
                if (pattern.containsMatchIn(source.readText())) {
                    bad += source.relativeTo(rootDir).path
                }
            }
        }
        if (bad.isNotEmpty()) {
            throw GradleException("JVM 模块不能 import Android：\n" + bad.joinToString("\n"))
        }
    }
}

gradle.projectsEvaluated {
    subprojects.forEach { sub ->
        sub.tasks.matching { it.name == "test" }.configureEach {
            dependsOn(rootProject.tasks.named("checkModuleBoundaries"))
        }
    }
}
