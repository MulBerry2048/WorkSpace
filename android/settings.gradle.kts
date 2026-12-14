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
        mavenCentral()
    }
}

// 工程根目录路径含中文，AGP 默认拒绝非 ASCII 路径；rootProject.name 用纯 ASCII，
// 避免 build 目录与中间产物路径里再叠一层中文（android.overridePathCheck=true 见 gradle.properties）。
rootProject.name = "WorkSpace"
include(":app")
