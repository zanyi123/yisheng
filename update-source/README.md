# 更新源仓库使用说明（D20 应用内更新）

App 里的"检查更新"会拉取本仓库 `version.json` 这个静态文件，比较版本号后提示下载。
**App 内置的更新源地址**（在 `shared/src/commonMain/kotlin/com/yisheng/app/core/update/UpdateManager.kt` 的
`MANIFEST_URL` / `RELEASE_PAGE_URL`，默认 `gitee.com/zanyi123/yisheng-update`）——
如果你建仓库用的不是这个用户名/仓库名，**改完代码常量要重新发版才生效**，所以第一次就定对。

## 一次性准备（用户做）

1. 在 Gitee 建一个**公开**仓库，名字 `yisheng-update`（公开才能免登录拉 raw 文件）。
2. 把本目录的 `version.json` 传到仓库 master 分支根目录。若你的 Gitee 用户名不是 `zanyi123`：
   - 改 `version.json` 里两处下载链接的用户名；
   - 改 `UpdateManager.kt` 的 `MANIFEST_URL` / `RELEASE_PAGE_URL` 用户名，重新构建。

## 每次发新版

1. 改版本号（三处一起）：
   - `androidApp/build.gradle.kts` 的 `versionCode`（+1）与 `versionName`
   - `UpdateManager.kt` 的 `VERSION_CODE` / `VERSION_NAME`
2. 构建：Android `:androidApp:assembleDebug` 出 APK；桌面 `createDistributable` 出压缩包。
3. 命名传仓库 Releases（如 `v1.2.0` 标签）：`yisheng-1.2.0.apk`、`yisheng-1.2.0-windows.zip`。
4. 改 `version.json`：`versionCode` 改成新数字、`notes` 写更新说明、两个下载地址指向新附件，提交推送到 master。
5. 用户下次打开 App 就会收到"发现新版本"提示。

## version.json 字段

| 字段 | 说明 |
|---|---|
| versionName | 展示用版本名（如 1.2.0） |
| versionCode | 整数，App 用它判断是否有新版（必须比当前大才提示） |
| notes | 更新说明，弹窗里展示给用户 |
| apkUrl | Android 新版 APK 的下载直链 |
| desktopUrl | 桌面新版压缩包的下载直链 |
