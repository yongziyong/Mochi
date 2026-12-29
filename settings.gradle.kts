// 本地离线 Maven 缓存（仅沙盒构建机上级目录存在时启用，普通克隆走 google/mavenCentral）
val localMaven = java.io.File(settingsDir, "../local-maven").canonicalFile

pluginManagement {
    repositories {
        java.io.File(settingsDir, "../local-maven").canonicalFile.let { if (it.exists()) maven { url = uri(it) } }
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        if (localMaven.exists()) maven { url = uri(localMaven) }
        google()
        mavenCentral()
    }
}

rootProject.name = "Mochi"
include(":app")
// :baselineprofile 已恢复（依赖升级轮三 2026-09-24）：2026-06 因 benchmark 只有 1.5.0-alpha 支持 AGP 9.x 而暂停，
// 1.5.0 正式版发布后恢复。本模块只做 Baseline Profile 生成 + 启动宏基准；重新生成 profile 须连设备跑，量化以真机批为准。
include(":baselineprofile")
