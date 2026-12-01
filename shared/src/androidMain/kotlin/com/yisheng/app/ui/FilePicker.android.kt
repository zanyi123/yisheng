package com.yisheng.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import com.yisheng.app.platform.OpenUrlHelper
import com.yisheng.app.platform.appSubDir
import java.io.File

private fun copyUriToAppDir(uri: android.net.Uri, subDir: String, suffix: String): String? {
    val ctx = OpenUrlHelper.appContext ?: return null
    val dir = File(subDir).apply { mkdirs() }
    val target = File(dir, "pick_${System.currentTimeMillis()}.$suffix")
    ctx.contentResolver.openInputStream(uri)?.use { input ->
        target.outputStream().use { output -> input.copyTo(output) }
    } ?: return null
    return target.path
}

@Composable
actual fun rememberAudioFilePicker(onPicked: (String?) -> Unit): () -> Unit {
    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        onPicked(uri?.let { copyUriToAppDir(it, appSubDir("voices", "import"), "wav") })
    }
    return { launcher.launch("audio/*") }
}

@Composable
actual fun rememberTextFilePicker(onPicked: (String?) -> Unit): () -> Unit {
    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        val text = uri?.let { u ->
            OpenUrlHelper.appContext?.contentResolver?.openInputStream(u)?.use { input ->
                input.readBytes().decodeToString()
            }
        }
        onPicked(text)
    }
    return { launcher.launch("text/*") }
}
