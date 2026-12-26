package com.github.tvbox.osc.mobile.ui.download

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.github.tvbox.osc.mobile.ui.settings.SettingsGroup
import com.github.tvbox.osc.mobile.ui.settings.SettingsPage
import com.github.tvbox.osc.mobile.ui.settings.SettingsRow
import com.github.tvbox.osc.mobile.ui.settings.SettingsTint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

fun formatDownloadSize(bytes: Long): String = when {
    bytes <= 0 -> "0 B"
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> "%.1f KB".format(bytes / 1024f)
    bytes < 1024L * 1024 * 1024 -> "%.1f MB".format(bytes / 1024f / 1024f)
    else -> "%.2f GB".format(bytes / 1024f / 1024f / 1024f)
}

/** 设置 → 服务与存储 → 离线下载：列表/进度/播放/删除 + 自定义存储位置 + 已用空间 */
@Composable
fun OfflineDownloadScreen(
    onBack: () -> Unit,
    onPlayTask: (DownloadTask) -> Unit,
) {
    val context = LocalContext.current
    LaunchedEffect(Unit) { OfflineDownloads.init(context) }
    val tasks = OfflineDownloads.tasks
    var usedBytes by remember { mutableLongStateOf(0L) }
    var confirmDelete by remember { mutableStateOf<DownloadTask?>(null) }
    LaunchedEffect(tasks) {
        usedBytes = withContext(Dispatchers.IO) { OfflineDownloads.usedBytes() }
    }
    val folderPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree(),
    ) { uri: Uri? ->
        if (uri != null) {
            OfflineDownloads.setTreeUri(uri)
            Toast.makeText(context, "新下载将存到所选文件夹，旧文件仍可播可删", Toast.LENGTH_LONG).show()
        }
    }

    SettingsPage(title = "离线下载", onBack = onBack) {
        SettingsGroup(
            "存储位置",
            footer = "默认存壳子文件夹；可选任意位置（含 SD 卡）。换位置后新下载存新处，旧文件仍可播放可删除。",
        ) {
            SettingsRow(
                icon = Icons.Rounded.FolderOpen, iconColor = SettingsTint.Blue,
                title = OfflineDownloads.storageLabel,
                value = "已用 ${formatDownloadSize(usedBytes)} · ${tasks.size} 个文件",
                onClick = { folderPicker.launch(null) },
            )
            if (OfflineDownloads.treeUri() != null) {
                SettingsRow(
                    icon = Icons.Rounded.Download, iconColor = SettingsTint.Teal,
                    title = "恢复默认位置",
                    value = "壳子文件夹",
                    onClick = { OfflineDownloads.setTreeUri(null) },
                    divider = false,
                )
            }
        }

        if (tasks.isEmpty()) {
            Text(
                "还没有离线下载。去详情页点合集行第一个下载图标，选集下载。",
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 13.sp,
            )
        } else {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                tasks.forEach { task ->
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (task.pic.isNotBlank()) {
                                AsyncImage(
                                    model = task.pic,
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.size(width = 54.dp, height = 72.dp)
                                        .clip(RoundedCornerShape(8.dp)),
                                )
                                Spacer(Modifier.width(12.dp))
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    task.title,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    listOf(task.episodeName, task.fileName)
                                        .filter { it.isNotBlank() }.distinct().joinToString(" · "),
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Spacer(Modifier.height(6.dp))
                                if (task.status != DownloadStatus.Done) {
                                    LinearProgressIndicator(
                                        progress = { task.progress },
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                    Spacer(Modifier.height(4.dp))
                                }
                                Text(
                                    when (task.status) {
                                        DownloadStatus.Done ->
                                            "已完成 · ${formatDownloadSize(task.downloadedBytes)}"
                                        DownloadStatus.Downloading ->
                                            "下载中 ${(task.progress * 100).toInt()}% · " +
                                                "${formatDownloadSize(task.downloadedBytes)}" +
                                                if (task.totalBytes > 0) " / ${formatDownloadSize(task.totalBytes)}" else ""
                                        DownloadStatus.Queued -> "排队中"
                                        DownloadStatus.Paused ->
                                            "已暂停 ${(task.progress * 100).toInt()}% · ${formatDownloadSize(task.downloadedBytes)}"
                                        DownloadStatus.Failed -> "失败：${task.error}"
                                    },
                                    fontSize = 12.sp,
                                    color = if (task.status == DownloadStatus.Failed) {
                                        MaterialTheme.colorScheme.error
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                )
                            }
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                if (task.status == DownloadStatus.Done) {
                                    IconButton(onClick = { onPlayTask(task) }) {
                                        Icon(Icons.Rounded.PlayArrow, contentDescription = "播放")
                                    }
                                } else if (task.status == DownloadStatus.Downloading ||
                                    task.status == DownloadStatus.Queued
                                ) {
                                    IconButton(onClick = { OfflineDownloads.pause(task.id) }) {
                                        Icon(Icons.Rounded.Pause, contentDescription = "暂停")
                                    }
                                } else {
                                    IconButton(onClick = { OfflineDownloads.resume(task.id) }) {
                                        Icon(Icons.Rounded.Download, contentDescription = "继续下载")
                                    }
                                }
                                IconButton(onClick = { confirmDelete = task }) {
                                    Icon(Icons.Rounded.Delete, contentDescription = "删除")
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }

    confirmDelete?.let { task ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("删除下载") },
            text = { Text("删除《${task.title}》${task.episodeName} 的离线文件？") },
            confirmButton = {
                Button(onClick = {
                    OfflineDownloads.remove(task.id)
                    confirmDelete = null
                }) { Text("删除") }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = null }) { Text("取消") }
            },
        )
    }
}
