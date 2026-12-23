pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        maven { url = uri("https://maven-central.storage-download.googleapis.com/maven2") }
        mavenCentral()
    }
}

rootProject.name = "singbox-android-client"

include(
    ":app",
    ":core-api",
    ":subscription",
    ":storage",
    ":tunnel",
    ":core-stub",
    ":desktop",
)

// libbox.aar 来自官方 sing-box 标签，不进版本库。没有 AAR 时不把适配模块编进来，
// 这样 assembleDebug 不依赖 Go 工具链，行为由 core-stub 明确报错，而不是半初始化的隧道。
val libboxAar = file("core-libbox/libs/libbox.aar")
if (libboxAar.exists()) {
    include(":core-libbox")
}
