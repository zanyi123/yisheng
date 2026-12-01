package com.yisheng.app.ui

import androidx.compose.runtime.Composable

/**
 * 选一个音频文件（音色创建用）。返回选择器的"打开"动作；
 * onPicked 收到可读的文件路径（平台已复制到应用数据目录，路径长期有效），取消传 null。
 */
@Composable
expect fun rememberAudioFilePicker(onPicked: (String?) -> Unit): () -> Unit

/** 选一个 txt 文件（导入作品兜底用）。onPicked 收到文本内容，取消传 null */
@Composable
expect fun rememberTextFilePicker(onPicked: (String?) -> Unit): () -> Unit
