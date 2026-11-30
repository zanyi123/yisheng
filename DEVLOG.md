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

## [2026-11-30] 两端构建验证 + 工程迁移到纯英文路径

- 做了什么：
  - 在原中文路径 `E:\项目储存\易声app\yisheng-kmp\` 尝试两端构建（对应未核实事项 10.9 的实测）。
  - **Android 端：中文路径下构建成功**（`androidApp-debug.apk`，12.4MB）。AGP 9 的非 ASCII 路径检查用 `android.overridePathCheck=true` 关闭后，其余任务全部正常。
  - **桌面端：中文路径下失败**。根因已查明并复现：
    - Compose Desktop 的 `createRuntimeImage` 任务调用 `jlink.exe @参数文件`；jlink 的原生启动器用系统 GBK 代码页解码参数文件（UTF-8），把 `E:\项目储存\易声app\...` 读成乱码路径。
    - 第一次运行：静默"成功"，实际把整个运行时镜像写到了乱码目录 `E:\椤*...\`（E 盘根目录出现乱码名目录树，136 个文件全是运行时镜像，已确认无源码后删除）。
    - 复现实验：手动跑 jlink 指向中文输出路径 → 退出码 0 但零产出；指向纯 ASCII 路径 → 正常产出。加 `JDK_JLINK_OPTIONS=-J-Dfile.encoding=UTF-8 -J-Dsun.jnu.encoding=UTF-8` 无效（解码发生在原生层，JVM 参数管不到）。
    - junction 别名方案（`E:\yisheng-link` → 真实目录）也无效：Gradle 会把工程目录规范回真实中文路径，参数文件里仍是中文。
  - **按开发文档 4.1 的预案，把工程迁到纯英文路径 `E:\yisheng-kmp\`**（同盘根目录，git 仓库随目录整体迁移）。原工作区位置留了 `yisheng-kmp/迁移说明.md` 指路。
  - 迁移后清理构建缓存，重新构建：`:androidApp:assembleDebug` + `:desktopApp:createDistributable` + `:shared:jvmTest` **全部通过**（41 秒）。桌面分发目录 `desktopApp/build/compose/binaries/main/app/com.yisheng.app`，APK 在 `androidApp/build/outputs/apk/debug/`。E 盘无乱码目录复发。
- 结果：通过（迁移后）。中文路径结论：Android 可用，桌面端不可用，与 10.9 的预判一致。
- 我定的（技术小决定）：
  1. Gradle 发行包改用**华为云镜像**（`mirrors.huaweicloud.com/gradle/`）。腾讯镜像的 gradle-9.5.1-bin.zip SHA256 与官方不符（官方/华为均为 `bafc141b...`，腾讯实为 `330654ab...`），判定不可信，弃用。wrapper 的 `networkTimeout` 10s→60s、`retries` 0→2，避免长下载被掐断。
  2. `gradle-daemon-jvm.properties` 删除 `toolchainVendor=AZUL`（前一条已记）。
  3. 桌面分发任务名：新版插件没有 `installDist`，产出文件夹用 `createDistributable`（与 skill 的命令表一致）。
- 发现：
  - 新版向导的 AGP 9.1.1 强制非 ASCII 路径检查（可用 `android.overridePathCheck` 关闭），但关闭只解决 Android 端；桌面端 jlink 的 GBK 解码问题无法在中文路径下绕过。**后续所有构建、运行都在 `E:\yisheng-kmp\` 进行**；Android Studio 打开工程也用这个路径。
  - 本机 `C:\Users\Lenovo\.gradle\wrapper\dists` 里的 Gradle 9.5.1 已就位（官方校验和通过），后续构建不再下载。
- 下一步：汇报用户，等下令进入 M0（V1 先在两端各跑一次 Hello 界面并截图）。

## [2026-11-30] M0-V1 工程能跑

- 做了什么：
  - 启动本机现成的 Pixel_7 模拟器（API 37.2 镜像），`gradlew :androidApp:installDebug` 安装，启动 MainActivity。
  - 桌面端 `gradlew :desktopApp:run` 启动窗口「YiSheng」。
- 结果：**通过**
  - Android：界面正常渲染「点击我！」按钮（locale=zh-cn 生效），点击后显示 Compose 图 + "Compose: Hello, Android 37!"，交互正常。截图 `devlog-assets/v1-android-1.png`、`v1-android-2.png`。
  - 桌面：窗口正常显示同一共享 UI，按钮渲染一致。截图 `devlog-assets/v1-desktop-1.png`（已裁剪为仅窗口区域）。
  - 两端构建均成功（见上条）。
- 发现：
  - 桌面端验证截图时发现：后台进程调用 `SetForegroundWindow` 会被 Windows 拦截，无法把窗口拉到前台再点击/截图。以后桌面端的界面验收改为：程序化验证（进程、窗口标题存在）+ 用户在场时人工看效果，不做屏幕坐标点击（本次误点两次，未造成可见影响，已停止）。
  - Android 截图走 `adb exec-out screencap`（无头，不占屏幕），后续里程碑沿用。
- 下一步：V2 接口连通（LLM 调用 + 系统音色合成；复刻音色等用户素材）→ V5 桌面播放 → V6 下载器移植。V3/V4 需要用户素材和看额度页。

## [2026-11-30] M0-V6 下载器移植 + 实测（V2/V3/V4 阻塞待用户，V5 预检通过）

- 做了什么：
  - 完整读完 bili_novel_packer（MIT）的 9 个 Dart 文件（chapterlog/restore/source/base 模型与接口/限速/重试/重定向/重定向拦截/html 工具），按开发文档第 8 章移植为 Kotlin。
  - 新增包 `shared/src/commonMain/kotlin/com/yisheng/app/downloader/`：
    - `NovelSource.kt`：对外唯一接口（supportsUrl/getNovel/getCatalog/getChapter + DownloaderException），其余代码只准 import 它。
    - `core/model/Models.kt`：Work/Volume/Chapter（kotlinx.serialization）。**我定的**：Volume 加了 chapters 字段（卷-章一起返回），比文档 4.2 多一个字段，方便"卷章列表"界面；getCatalog 返回 List<Volume> 而非 List<Chapter>，卷名不丢。
    - `bilinovel/ChapterLog.kt`：chapterlog.js 下载/缓存/参数解析，含**递归下降整数表达式解析器**（^、位移、四则、一元、括号、十六进制，与 Dart 的 ~/ 和 % 对齐）。
    - `bilinovel/Restore.kt`：乱序还原（Fisher–Yates + LCG；seed/mod *(i+1) 用浮点除法再 floor，文档 8.3 的关键点）。
    - `bilinovel/Http.kt`：限速 15 次/分（固定间隔）、失败 3 秒延迟重试 3 次、301/302 手动跟随并自动换域名。
    - `bilinovel/BiliNovelSource.kt`：详情页/目录/章节分页解析、正文清理（div/ins/figure/script/.tp/.bd、类名字母+4位数字）、乱序还原、翻页导航（url_previous/url_next + #footlink 文字判断页/章）。
    - `bilinovel/HtmlUtil.kt`：反转义表（含全角变体）、去换行、按标签名正则删节点。
  - 新依赖（均宽松许可，已核实）：Ktor 3.6.2 + OkHttp 引擎（Apache-2.0）、KSoup 0.2.6（MIT，fleeksoft/ksoup 官方仓库核实）、kotlinx-serialization-json 1.13.0（Apache-2.0）。
  - 测试：离线回归 16 个全绿（用原仓库保存的真实混淆版 chapterlog.js 作 fixture：fixedLength=20、seed=chapterId*891+403、a=9302、c=49397、mod=233280；乱序还原用测试内独立算法实现双向验证；空段落/文本节点不被移动；短章节不洗牌）。
  - **实测**（`YISHENG_V6=1 :shared:jvmTest`）：从首页排行榜发现作品《春夏秋冬代行者》（id=3177，作者晓佳奈），9 卷 97 章；抽「春之舞〔上〕」卷的 3 章：插图(25 段)、序章(20 段)、第一章(1132 段)，全部通过清理与断言；产物在 `devlog-assets/v6/`。人工比对了序章全文与第一章开头/中段洗牌区，段落顺序通顺（还原生效）。
- 我定的（技术小决定）：
  1. **目录里 href 是 javascript: 的旧版章节**（本次实测真遇到了：「序」）：按 Dart 版兜底逻辑移植——用下一章第一页的"上一章"反推；没有下一章则从上一章沿"下一页"走到末页取"下一章"。实测反推成功（序章 id=161577）。
  2. **章节 URL 反推放在 getCatalog 时做**（Dart 版是下载章节时惰性做）：目录多花 0–2 个请求（限速内），换来接口返回的章节 ID 全部真实可用，下游不用管占位符。
  3. **旧版"从上/下一章缺 URL 反推"的更多兜底**（详情页补目录、从下一章往回翻页找上一章链接）未移植完整链路，只移植了实测命中的路径；将来真遇到再补。
  4. getChapter 返回"清理+还原后的正文 HTML"（只有 <p> 与 <img>），原始网页落盘是 M1 的事（htmlPath 字段）。
  5. 新版向导的 `System.currentTimeMillis()` 在 commonMain 不可用，加了 `platform/nowMs()` expect/actual（两端各 3 行）。
- 结果：**V6 通过**（离线回归 16/16 + 真实下载 3 章全过、乱序还原人工比对通顺）。
- 其他验证：
  - **V2/V3/V4 阻塞**：`DASHSCOPE_API_KEY` 未设置（用户级/机器级都没有），素材目录也不存在。这是只有用户能做的事，已汇报。设置好 Key 后 V2（旧域名连通性、LLM 调用、建音色、合成）和 V3（听感选模型）可立即开跑。
  - **V5 预检通过**：javax.sound.sampled 生成/读回 24kHz 16-bit 单声道 wav，Clip 打开与解码路径正常（0.5s 测试音未外放）。正式 V5（播 V2 合成的 wav 并出声）等 V2。
- 发现：
  - 哔哩轻小说移动端首页的作品链接是相对地址（`/novel/{id}.html`），Dart 版也是按相对拼接处理的，移植时保持一致。
  - 网站当前对直连请求无 Cloudflare/验证码（curl 直连失败但 JVM 正常，原因未深究，Ktor/OkHttp 请求一直稳定）。
- 下一步：等用户设置 `DASHSCOPE_API_KEY` → V2 接口连通 → V3 听感选模型（需素材）→ V4 看额度 → V5 正式验证。
