package com.yisheng.app.platform

import android.content.Intent
import android.os.Environment
import androidx.core.content.FileProvider
import com.yisheng.app.core.update.downloadToFile
import java.io.File

actual suspend fun downloadAndOfferUpdate(apkUrl: String, desktopUrl: String, onProgress: (Float) -> Unit): String {
    val context = OpenUrlHelper.appContext
        ?: throw IllegalStateException("更新需要 App Context（MainActivity 里 init）")
    val dir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir
    val dest = File(dir, "yisheng-update.apk")
    downloadToFile(apkUrl, dest, onProgress)

    val uri = FileProvider.getUriForFile(context, context.packageName + ".fileprovider", dest)
    val intent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, "application/vnd.android.package-archive")
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    context.startActivity(intent)
    return dest.path
}
