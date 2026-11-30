# 易声 · 开发日志

> 模板见开发文档附录 D。每个里程碑结束、每次小验证结束追加一条。
> 只记事实与决定，不写时间预估。

## [2026-11-30] 工程初始化（M0 前置）

- 做了什么：
  - 用 JetBrains KMP 向导官方生成接口（`GET https://kmp.jetbrains.com/generateKmtProject`，向导页脚 `/SKILL.md` 提供文档）生成工程，参数：`name=YiSheng`、`id=com.yisheng.app`、目标 `android + desktop`（共享 Compose UI）、`include_tests=true`、`min_android_sdk=26`、`locale=zh-cn`。工程落位 `E:\项目储存\易声app\yisheng-kmp\`。
  - 新版向导生成 **三模块结构**：`shared/`（共享代码，桌面源码集叫 `jvmMain`）+ `androidApp/` + `desktopApp/`，与旧版单 `composeApp` 模块不同。后续 Gradle 任务名以 `:androidApp:`、`:desktopApp:`、`:shared:` 为前缀。
  - 版本：Gradle 9.5.1、AGP 9.1.1、Kotlin 2.4.21、Compose Multiplatform 1.12.2、compileSdk/targetSdk 37、minSdk 26（符合开发文档 4.1）。
- 我定的（技术小决定，按最常规做法）：
  1. **包名 `com.yisheng.app`**。简单、无歧义；Android applicationId 同名。
  2. **Gradle 发行包改用腾讯镜像** `mirrors.cloud.tencent.com/gradle/`：官方源在本机实测不可达（307 后极慢），腾讯镜像实测 ~520KB/s，SHA256 校验保留不变。
  3. **`gradle-daemon-jvm.properties` 删除 `toolchainVendor=AZUL`**：向导默认限定 Azul JDK 21，本机已有 OpenJDK 21（scoop），去掉厂商限定可避免再下载 ~200MB 的 JDK，版本要求 21 不变。
  4. **settings.gradle.kts 加阿里云镜像**（google/public/gradle-plugin 三个仓库，置于官方仓库之前），官方仓库保留作兜底。镜像均实测可用。
  5. **`local.properties` 写入本机 SDK 路径** `C:/Users/Lenovo/AppData/Local/Android/Sdk`（该文件在 .gitignore 里，不提交）。
  6. **Android 应用名改为「易声」**（`androidApp/src/main/res/values/strings.xml`），符合"界面文字用简体中文"。
  7. **.gitignore 追加 `*.keystore`、`*.jks`**（开发文档 4.1 要求）。
- 结果：工程创建完成，待两端构建验证（见下一条）。
- 发现：
  - 开发文档 4.1/第 8 章提到的任务名 `:composeApp:*` 在新版向导结构下应读作 `:androidApp:*` / `:desktopApp:*` / `:shared:*`。这是向导当前生成结构，不属于"手写配置"。
  - 工作区路径含中文（`E:\项目储存\易声app\yisheng-kmp`）。10.9 要求实测：本次构建在此路径进行，结果见下一条；若出现无法解释的报错，移到纯英文路径重试。
- 下一步：两端构建验证 → 汇报用户 → 等下令进入 M0（V1–V6）。
