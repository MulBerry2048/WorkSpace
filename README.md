# WorkSpace

此工程由Deepseek建立，目前使用的版本是Deepseek v4.1 falsh
vibecoding记录：
  - 20261214-至今：Deepseek v4.1 falsh

一个用来管理**课程、日程与待办**的跨平台工具。计划覆盖 Web、Windows、Android、iOS、macOS、Linux。

本仓库当前处于 **Android 端首个内测版（v0.0.1-alpha）** 的开发阶段。

---

## 一、仓库结构

```
WorkSpace/
├─ android/              Android 客户端（当前开发重点，可直接用 Android Studio 打开）
│  ├─ app/               主模块（Compose + Room + Hilt）
│  ├─ gradle/            版本目录（libs.versions.toml）与 wrapper
│  ├─ build.gradle.kts   根构建脚本
│  ├─ settings.gradle.kts
│  ├─ gradlew / gradlew.bat
│  └─ local.properties   本地 SDK 路径（本机生成，不入库）
├─ LICENSE               GNU AGPL-3.0
├─ README.md             本文件
└─ .gitignore
```

后续新增平台时，在本仓库根下并列建立 `web/`、`windows/`、`ios/`、`macos/`、`linux/` 目录，各自独立成子项目。

---

## 二、Android 端概览

| 项 | 值 |
|---|---|
| 包名（applicationId） | `com.workspace.timetable` |
| 最低支持版本 | Android 8.0（API 26） |
| 目标 SDK | API 34 |
| 语言与 UI | Kotlin + Jetpack Compose（Material 3） |
| 本地存储 | Room |
| 依赖注入 | Hilt |
| 导航 | Navigation Compose |
| 构建 | Gradle + AGP |

### 功能范围

四个主标签页，共 23 个页面路由：

- **课程表** —— 周视图网格、横滑切周、缩放手势、课程详情浮层、课程编辑、课表设置、时间表管理、课程清单、节假日、课程导入
- **计划** —— 重复计划日程、五档频率规则、长期工程详情与进度
- **待办** —— 议程列表、当前事项卡、24 小时时间轴、待办编辑、提醒设置
- **用户** —— 头像与昵称、统计卡、设置首页、外观设置、数据管理、关于与许可

跨页面机制：提醒与通知调度、备份与恢复、CSV 导入导出。

---

## 三、构建与运行

### 环境要求

| 组件 | 版本 |
|---|---|
| JDK | 17 |
| Android SDK | API 34（含 Build-Tools 34.0.0） |
| Gradle | 由 `gradle/wrapper/gradle-wrapper.properties` 指定，无需单独安装 |
| Android Studio | Ladybug 或更新（支持 AGP 8.7+） |

### 方式一：Android Studio

1. 打开 Android Studio，选择 **Open**，指向本仓库的 `android/` 目录（不是仓库根目录）。
2. 等待 Gradle Sync 完成。首次会自动下载依赖。
3. 连接真机或启动模拟器，点击 Run。

### 方式二：命令行

**Windows（PowerShell）**

```powershell
$env:JAVA_HOME = "C:\Program Files\Java\jdk-17"   # 改成你的 JDK 17 路径
Set-Location android
.\gradlew.bat :app:assembleDebug
```

**macOS / Linux**

```bash
export JAVA_HOME=$(/usr/libexec/java_home -v 17)   # macOS
cd android
./gradlew :app:assembleDebug
```

产物位置：`android/app/build/outputs/apk/debug/app-debug.apk`

### 安装到设备

```bash
adb install -r android/app/build/outputs/apk/debug/app-debug.apk
```

### local.properties

`android/local.properties` 保存本机 SDK 路径，**已被 .gitignore 排除**，需要本机生成：

```properties
sdk.dir=/path/to/Android/Sdk
```

用 Android Studio 打开时会自动生成，通常无需手动创建。

---

## 四、版本号规则

版本号形如 `v<大版本>.<小版本>.<测试序号>-<阶段>`：

| 位置 | 含义 |
|---|---|
| 第一个数 | 大版本 |
| 第二个数 | 小版本，**已发行** |
| 第三个数 | 测试版序号或开发半途版本 |
| 后缀 `alpha` | 内测 |
| 后缀 `beta` | 公测 |
| 无后缀 | 正式发行 |

示例：`v0.0.1-alpha` = 大版本 0、小版本 0、第 1 个内测版。

**版本号变更必须经过项目负责人审批，不得自行迭代。**

关于 `versionCode`：本工程使用**日期码**（形如 `26121401`）而非语义公式计算。原因是语义公式会让新版本号小于历史版本（例如 `0.0.1` 算出 101，而历史上的 `0.1.89` 是 18901），导致 Android 系统以 `VERSION_DOWNGRADE` 拒绝覆盖安装。日期码保证单调递增，任何新包都能覆盖安装。

---

## 五、签名说明

仓库是公开的，因此**签名文件与密码一律不入库**：

- `keystore.properties`、`*.jks`、`*.keystore` 均已在 `.gitignore` 中排除。
- 未提供签名配置时，Gradle 会回退到 debug 签名，本地构建不受影响。
- 若需发布签名包，请在本机自行创建 keystore，并在 `android/keystore.properties` 填写（该文件不会进入版本库）。

```properties
storeFile=keystore/your-release.jks
storePassword=******
keyAlias=******
keyPassword=******
```

---

## 六、开发约定

- 提交粒度：**每完成一个可编译的小目标提交一次**，提交信息写清本次做了什么。
- 提交前必须保证 `assembleDebug` 通过，不提交编译不过的代码。
- 提交信息格式：

```
<范围>: <一句话做了什么>

- 具体改动
- 具体改动

验证: <执行的命令> -> <结果>
```

- 不提交 `build/`、`.gradle/`、`.idea/`、`local.properties`、签名文件。
- 不使用 `git push --force`。

---

## 七、许可证

本项目采用 **GNU Affero General Public License v3.0**，详见 [LICENSE](LICENSE)。

AGPL-3.0 要求：分发本软件或其修改版本时，必须以相同许可证公开完整源代码；若作为网络服务提供，也须向使用者提供源代码。
