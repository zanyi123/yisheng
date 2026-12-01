package com.yisheng.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.awt.FileDialog
import java.awt.Frame

/** 阻塞式 AWT 文件选择框（必须在 IO 线程调用，否则会卡住界面） */
private fun pickFile(filterExt: String): String? {
    val dialog = FileDialog(null as Frame?, "选择文件", FileDialog.LOAD)
    dialog.setFilenameFilter { _, name -> name.endsWith(filterExt) }
    dialog.file = "*.$filterExt"
    dialog.isVisible = true // 阻塞直到用户选择/取消
    val dir = dialog.directory ?: return null
    val file = dialog.file ?: return null
    return dir + file
}

@Composable
actual fun rememberAudioFilePicker(onPicked: (String?) -> Unit): () -> Unit {
    val scope = rememberCoroutineScope()
    return {
        scope.launch(Dispatchers.IO) {
            val path = pickFile("wav")
            onPicked(path)
        }
    }
}

@Composable
actual fun rememberTextFilePicker(onPicked: (String?) -> Unit): () -> Unit {
    val scope = rememberCoroutineScope()
    return {
        scope.launch(Dispatchers.IO) {
            val path = pickFile("txt")
            onPicked(path?.let { java.io.File(it).readText() })
        }
    }
}
