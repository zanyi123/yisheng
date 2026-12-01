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

## [2026-11-30] 工程迁回用户指定目录 + Gradle 升级修复中文路径测试

- 背景：用户指出工程应放在 `E:\项目储存\易声app\yisheng-kmp\`（与开发文档等同级），不应外移。已把工程从 `E:\yisheng-kmp\` 移回原位，git 仓库随迁完好，占位文件已删。
- 做了什么：
  - **根因定位（测试 worker）**：中文路径下 `:shared:jvmTest` 报 `ClassNotFoundException`。经查是 Gradle 官方已知 bug [#30304](https://github.com/gradle/gradle/issues/30304)：Gradle 给测试 worker 写的类路径 @argfile 是 UTF-8，Windows 上 JVM 按 GBK（native encoding）读 argfile，中文类路径全部乱码。9.7.0 起修复（改为按 native.encoding 写 argfile）。
  - **修复**：wrapper 从 Gradle 9.5.1 升级到 **9.7.1**。本机 `~/.gradle/wrapper/dists` 里已有 9.7.1 完整安装（缓存目录名 = 官方 URL 的 MD5/base36，已算出匹配），wrapper 指向官方 URL 后零下载直接复用；SHA256 校验和取自华为云镜像（`acd53f1e...`），与该镜像一贯与官方一致的表现相符。
  - 撤掉了先前无效的 jlink 参数文件转码钩子（参数文件是任务执行时由插件重新生成的，doFirst 转换会被覆盖；且触发过配置缓存不兼容报错），构建脚本已还原干净。
- 结果：**中文路径下全绿**——`:androidApp:assembleDebug`（APK 14.8MB）+ `:shared:jvmTest`（16/16 通过，含下载器回归 13 个）+ `:desktopApp:jar`，E 盘无乱码目录复发。
- 我定的（技术小决定）：
  1. Gradle 9.7.1 兼容 AGP 9.1.1（实测通过）；构建日志有"部分特性 Gradle 10 弃用"警告，来自向导生成的插件配置，不影响构建，暂不处理。
  2. **打包分发（createDistributable/packageMsi）在中文路径下仍不可用**：这是 Compose Multiplatform 插件自己写 argfile 的同类编码问题（jlink/jpackage 的参数文件插件自管，Gradle 升级管不到），且之前实测它还会静默把运行时镜像写到乱码目录。日常开发与运行（`:desktopApp:run`）不经过 jlink，完全不受影响。打包是 M3 分发阶段才需要，到时给用户二选一：① Windows 开启"Beta: 使用 UTF-8 提供全球语言支持"系统选项（一次设置全局解决，个别老软件可能乱码）；② 打包时临时把工程复制到英文路径构建完再拿回产物。**待用户到时选**。
- 发现：
  - `E:\yisheng-kmp` 已清空删除；E 盘根目录两次误生成的乱码垃圾目录均已清理并确认工作区完好。
  - 教训记一条：涉及用户目录结构、项目位置的事，先问再做；开发文档的"建议"和用户实际意愿冲突时以用户为准。
- 下一步：等用户设置 `DASHSCOPE_API_KEY` 与声优素材 → V2/V3/V4；V1/V5/V6 已完成。

## [2026-11-30] M1 界面与基础设施第一版（用户下令开工 M1）

- 做了什么（用户验收日的 M1 首批交付）：
  - **七个页面**全部替换向导示例页：接入向导、书架、作品详情、音色、合成、播放页、设置，导航栈 + Material3 简洁主题，全部简体中文。
  - **基础设施**：
    - `core/model`：Segment/Character/Voice/Settings/UsageRecord 补全（字段按 4.2，标注相关字段留默认值给 M2）。
    - `core/store/AppStore`：settings.json、book.json（原子写：临时文件+改名）、voices.json、usage.jsonl（追加）、音频/章节目录布局（4.6）。
    - `platform`：AppStorage（Android filesDir / 桌面 %APPDATA%\YiSheng）、SecretStore（**Android 用 Android Keystore AES-256-GCM 加密后落盘**；桌面 Base64 存文件并在界面提示风险）、openUrl、AudioPlayer expect/actual、文件选择器 expect/actual（Android SAF / 桌面 AWT FileDialog）。
    - `core/bailian/BailianClient`：建音色/查询音色（每秒轮询至多 60 秒）、合成（wav/24000Hz，429/5xx 按 1s/2s/4s… 退避最多 5 次，音频 URL 立即下载）、Key 验证（系统音色 longanhuan_v3.1 合成 10 字测试语）、LLM chat（M2 用）、错误转中文提示（401/403 额度/429/欠费）。
    - `core/pipeline/Splitter`：附录 C 切分规则（引号内对白/跨段对白/120 字按句切/speakText 去引号与破折号/括号注音清理）。
    - `core/pipeline/SynthOrchestrator`：一键合成一章，缓存键 sha256(模型+音色+speakText+指令+seed) 命中即跳过（不重复计费），并发 1-2，单段失败不阻塞，状态回写 book.json。
  - **真实数据打通**：书架 → 粘贴网址 → 下载器拉取《春夏秋冬代行者》目录 → 作品详情显示真实卷章（9 卷 97 章结构）→「下载本卷」带限速进度。
- 我定的（技术小决定）：
  1. 不引入 material-icons 库（向导工程不带，icons-extended 体积大且版本耦合），控件全部用文字符号（← 音色 设置 + ⏮ ⏸ ▶ ⏭）。
  2. 导航用手写状态栈（不引入 navigation 库），页面间 Crossfade。
  3. 合成用应用内协程跑（4.4 的 Android 前台服务 + dataSync 权限推迟到 M1 收尾/需要后台时再做；"中途退出续做"靠缓存键天然支持）。记一条偏离。
  4. txt 导入：按「第X章/卷/回」标题行切章，无标题则整本一章。
  5. Android 播放器用 Media3 播放列表 + SilenceMediaSource 插停顿；桌面用 javax.sound 逐段播 + 计时停顿，暂停记录段内位置可续。
  6. wizard 加"先不填，随便看看"跳过入口。
- 结果：两端编译通过，`:shared:jvmTest` 16/16；模拟器实测：向导 → 跳过 → 书架空态 → 粘贴网址下载真实作品 → 详情页卷章 → 本卷下载进度，全流程走通（截图 devlog-assets/m1/）。
- 已知待办（M1 收尾前）：音色创建需 Key（等用户设 Key）；合成与播放页联调需 Key + 音色；设置页费用统计已就绪待数据；Android 前台服务未做。

## [2026-12-01] 按开发文档 v1.2 重构：数据库/三库/工作台/标签标注

- 背景：开发文档升级到 v1.2（D12 三库、D13 工作台、D14 标签标注法、D15 档案、D16 本地数据库）。实现前按用户命令提交并推送了当时的全部工作（`4ec1d1a→5dceeb5`）。
- 做了什么：
  - **10.11 先验证**（文档要求 M1 做存储前验证）：Room 2.8.5 多平台 + BundledSQLiteDriver 在桌面 JVM 建表/写入/查询全部通过（RoomSmokeTest 3/3）。**结论：Room 桌面端可用，不换 SQLDelight**。KSP 用 2.3.12（适配 Kotlin 2.4.21）。
  - **数据层**：4.2 全部类变成 Room 表（`core/model/Entities.kt`），v1.2 新字段全带：Work.stage（三库阶段）、Segment.tagId/tagSource/confidence、Character.sortOrder、Voice.originName、Profile、UsageRecord.profileId/workId。app.db + profiles/<档案ID>/ 文件布局（4.6）。M1 自动创建默认档案（"default"），档案管理界面留 M2。
  - **仓库层** `core/store/Repositories.kt`：界面不直接碰数据库（4.6 要求）；导入作品、章节内容落盘、标签增删改、贴标/拆标、片段拆分/合并/改类型、锁定、确认完成、声线增删改名、费用记录全部走 Repos。
  - **UI 重构（7.1–7.4）**：四入口（文本库/配音库/声线库/设置；手机底栏、桌面侧栏按宽度自适应）；工作台五页签（文本/标注/声线/生成/预览）；标注界面 = 标签栏（彩色小牌+声线绑定小字+新建）+ 已标注 x/y + 只看未标注 + 点选贴标 + **长按标签拖到片段吸附**（两种操作都实现）+ "标签名：台词"竖条显示 + 拆分（滑条选位置）/合并/改旁白台词菜单；生成阶段支持 本章/本卷/全部未生成的 范围、预检提示未标注与未绑声线数量、失败段单独重试、锁定段批量不覆盖；预览页签确认完成入配音库。
  - 术语跟随文档：音色→声线（界面叫法），提取新声线流程不变。
  - 系统音色兜底保留：无素材时可勾"用系统音色"合成整章。
- 结果：两端编译通过；测试 19/19 全绿（RoomSmoke 3 + 下载器回归 13 + 向导样例 2 + V6 跳过）。模拟器走查到：向导 → 底部四入口 → 文本库空态 → 粘贴网址拉目录 → 工作台五页签显示（截图 devlog-assets/m1-v12/）。真实卷下载走查进行中被截断（见拆分）。
- 我定的（技术小决定）：
  1. NovelSource 接口 getCatalog 返回 `CatalogData(volumes, chapters)`（Volume 实体不再内嵌 chapters，与数据库表结构一致）。
  2. Room 实体即模型（放 core/model），不再单独维护一套 kotlinx.serialization 模型；AudioCandidate 等复杂字段存 JSON 列。
  3. 卷下载任务用全局后台作用域（页面离开不中断）；目录拉取仍用页面作用域以便显示 busy。
  4. 旁白片段未显式贴标签时，合成自动用"旁白"标签绑定的声线（旁白标签仍是唯一的声线入口，符合 7.2 声线页签说明）。
  5. 静音段（只有标点，附录 A.4）在切分与合成两端都跳过。
- 已知问题 / 拆分到下一批：
  - 走查剩余：真实卷下载 → 标注页签实操截图（贴标签/拆分/合并）→ 声线绑定 → 生成预览（需 Key+声线或系统音色）→ 配音库确认完成 → 桌面端同流程。
  - 向导页底部与导航栏重叠的小瑕疵；Android 前台服务（4.4）仍未做；Room 迁移策略（version=1 暂无）。
- 下一步：完成上述走查拆分任务 → 等 Key 跑 V2/V3/V4/V7 → M1 完成标准 1–12 逐项验收。

## [2026-12-01] 工作台标注走查（模拟器实操）

- 做了什么：修了工作台未调用切分的缺陷（换章时 ensureSegments 幂等切分+建旁白标签）；修了卷下载任务被页面作用域取消的问题（改全局后台作用域）。随后模拟器实操：
  - 文本库 → 春之舞〔上〕下载本卷 → 全部章变为已下载（限速约 5 分钟）。
  - 开始配音 → 工作台 → 选「序章」：旁白标签自动创建，正文按规则切分为旁白段（纯旁白章 已标注 0/0 合理）。
  - 选「第一章」：共 531 句台词；新建标签「Mio」（红色）→ 点选台词「您没事吧？」→ 点标签 → 显示「Mio：台词」+ 红色竖条，进度变 已标注 1/531；长按「雏菊大人。」→ 菜单（拆分/合并/改旁白/改台词/拆下标签）全部显示。
- 结果：7.3 标注界面的核心交互（新建标签、点选贴标、长按修正菜单）实测通过。截图 devlog-assets/m1-v12/ui-9~ui-14。
- 发现：adb 自动化无法输入中文（input text 限 ASCII），人工使用时用输入法输入中文不受影响。
- 待办（不变）：生成→预览→配音库联调需 Key；声线提取需素材；桌面端走查。
