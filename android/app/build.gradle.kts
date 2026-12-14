import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

android {
    namespace = "com.workspace.timetable"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.workspace.timetable"
        minSdk = 26
        targetSdk = 34

        // ─── 版本号（硬约束，改动必须经用户审批）─────────────────────────────
        // versionName 严格为 0.0.1-alpha；应用内显示时加 v 前缀（v0.0.1-alpha）。
        versionName = "0.0.1-alpha"

        // versionCode 必须是日期码 26121401，**不得**改用语义公式（0.0.1 → 101）。
        // 设备上旧包 versionCode=18901，用 101 会被系统判 VERSION_DOWNGRADE 拒绝安装。
        versionCode = 26121401

        // ─── BuildConfig 字段 ──────────────────────────────────────────────
        // 「关于」页完整版本串：<yyMMdd>_v<主>.<次>.<修订>_<阶段>
        // 末尾必须保持 `_alpha` 形状：AboutViewModel 的版本正则用 `_([A-Za-z]+)$` 收尾匹配，
        // 写成 `..._v0.0.1-alpha` 会让版本行挂「??」、阶段徽标退化「未知」。
        val stamp = SimpleDateFormat("yyMMdd", Locale.US).format(Date())
        buildConfigField("String", "APP_VERSION_FULL", "\"${stamp}_v0.0.1_alpha\"")
        buildConfigField("String", "BUILD_STAGE", "\"alpha\"")
        buildConfigField("int", "BUILD_NO", "0")
        buildConfigField(
            "String",
            "BUILD_TIME",
            "\"" + SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date()) + "\"",
        )
        // Git 短哈希：取不到写 unknown，取 git 失败绝不能导致构建失败（无 git 的机器也要能编）
        val gitHash = try {
            val proc = providers.exec {
                commandLine("git", "rev-parse", "--short", "HEAD")
                isIgnoreExitValue = true
            }
            val raw = proc.standardOutput.asText.get().trim()
            if (raw.isEmpty()) "unknown" else raw
        } catch (e: Exception) {
            "unknown"
        }
        buildConfigField("String", "GIT_HASH", "\"$gitHash\"")
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
        }
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlin {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        }
    }

    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }

    // Room 导出的 schema 供迁移比对；挂进 androidTest assets 以便迁移测试读取
    sourceSets.getByName("androidTest").assets.srcDir("$projectDir/schemas")

    // 单测走 JUnit 5（Jupiter）：需要显式打开 useJUnitPlatform，否则 test 任务找不到用例
    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all { it.useJUnitPlatform() }
        }
    }
}

// Room schema 导出目录（ksp 是顶层扩展，不能写在 android { } 里面）
ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material3.windowsize)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.appcompat)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.hilt.navigation.compose)
    implementation(libs.hilt.android)
    ksp(libs.hilt.android.compiler)

    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.androidx.hilt.work)
    ksp(libs.androidx.hilt.compiler)

    testImplementation(libs.junit.jupiter)
    testImplementation(libs.kotlinx.coroutines.test)
}
