package com.github.tvbox.osc.mobile.ui.download

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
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
import androidx.compose.ui.graphics.Color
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

private val DownloadCobalt = Color(0xFF2456C8)

/**
 * 设置 → 服务与存储 → 离线下载（Kimura 2026-12-26 定）：
 * 按剧分组，一部剧一张卡（海报+剧名+整部总进度），点进去才是每一集；
 * 整部一键删、二级多选批量删，都带确认；自定义存储位置+已用空间。
 */
@Composable
fun OfflineDownloadScreen(
    onBack: () -> Unit,
    onPlayTask: (DownloadTask) -> Unit,
) {
    val context = LocalContext.current
    LaunchedEffect(Unit) { OfflineDownloads.init(context) }
    val tasks = OfflineDownloads.tasks
    var usedBytes by remember { mutableLongStateOf(0L) }
    var openTitle by remember { mutableStateOf<String?>(null) }
    var confirmDeleteGroup by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(tasks) {
        usedBytes = withContext(Dispatchers.IO) { OfflineDownloads.usedBytes() }
    }
    // 打开的剧被删完自动回分组列表
    LaunchedEffect(tasks, openTitle) {
        if (openTitle != null && tasks.none { it.title == openTitle }) openTitle = null
    }
    val folderPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree(),
    ) { uri: Uri? ->
        if (uri != null) {
            OfflineDownloads.setTreeUri(uri)
            Toast.makeText(context, "新下载将存到所选文件夹，旧文件仍可播可删", Toast.LENGTH_LONG).show()
        }
    }

    val groups = remember(tasks) {
        tasks.groupBy { it.title }.entries
            .sortedByDescending { entry -> entry.value.maxOf { it.createdAt } }
    }

    if (openTitle != null) {
        val title = openTitle!!
        BackHandler { openTitle = null }
        DownloadGroupScreen(
            title = title,
            tasks = tasks.filter { it.title == title }
                .sortedBy { it.episodeName.toIntOrNull() ?: Int.MAX_VALUE },
            onBack = { openTitle = null },
            onPlayTask = onPlayTask,
            onDeleteGroup = { confirmDeleteGroup = title },
        )
    } else {
        SettingsPage(title = "离线下载", onBack = onBack) {
            SettingsGroup(
                "存储位置",
                footer = "默认存壳子文件夹；可选任意位置（含 SD 卡）。下载按剧名建文件夹，文件放里面。换位置后新下载存新处，旧文件仍可播放可删除。",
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
                    groups.forEach { (title, group) ->
                        DownloadGroupCard(
                            title = title,
                            group = group,
                            onOpen = { openTitle = title },
                            onDeleteGroup = { confirmDeleteGroup = title },
                        )
                    }
                    Spacer(Modifier.height(24.dp))
                }
            }
        }
    }

    confirmDeleteGroup?.let { title ->
        val count = tasks.count { it.title == title }
        AlertDialog(
            onDismissRequest = { confirmDeleteGroup = null },
            title = { Text("删除整部下载") },
            text = { Text("删除《$title》全部 $count 集离线文件？剧名文件夹会一起删。") },
            confirmButton = {
                Button(
                    onClick = {
                        OfflineDownloads.removeGroup(title)
                        confirmDeleteGroup = null
                        if (openTitle == title) openTitle = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFD64545)),
                ) { Text("删除整部") }
            },
            dismissButton = {
                TextButton(onClick = { confirmDeleteGroup = null }) { Text("取消") }
            },
        )
    }
}

/** 一部剧一张卡：海报+剧名+整部总进度（已下/总大小、完成 x/y 集） */
@Composable
private fun DownloadGroupCard(
    title: String,
    group: List<DownloadTask>,
    onOpen: () -> Unit,
    onDeleteGroup: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val done = group.count { it.status == DownloadStatus.Done }
    val downloaded = group.sumOf { it.downloadedBytes }
    val total = group.sumOf { maxOf(it.totalBytes, it.downloadedBytes) }
    val progress = if (total > 0) (downloaded.toFloat() / total).coerceIn(0f, 1f) else 0f
    val downloading = group.any {
        it.status == DownloadStatus.Downloading || it.status == DownloadStatus.Queued
    }
    Card(modifier = Modifier.fillMaxWidth().clickable(onClick = onOpen)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val pic = group.firstOrNull { it.pic.isNotBlank() }?.pic.orEmpty()
            if (pic.isNotBlank()) {
                AsyncImage(
                    model = pic,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(width = 54.dp, height = 72.dp)
                        .clip(RoundedCornerShape(8.dp)),
                )
                Spacer(Modifier.width(12.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    title,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "完成 $done/${group.size} 集 · " +
                        "${formatDownloadSize(downloaded)}" +
                        if (total > downloaded) " / ${formatDownloadSize(total)}" else "",
                    fontSize = 12.sp,
                    color = scheme.onSurfaceVariant,
                )
                if (downloading || done < group.size) {
                    Spacer(Modifier.height(6.dp))
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier.fillMaxWidth(),
                        color = DownloadCobalt,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        if (downloading) "下载中 ${(progress * 100).toInt()}% · 点进去看每一集"
                        else "未下完 · 点进去看每一集",
                        fontSize = 12.sp,
                        color = scheme.onSurfaceVariant,
                    )
                } else {
                    Spacer(Modifier.height(4.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = Color(0xFF2E9E5B),
                            modifier = Modifier.size(15.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("全部完成 · 点进去选集播放", fontSize = 12.sp, color = scheme.onSurfaceVariant)
                    }
                }
            }
            IconButton(onClick = onDeleteGroup) {
                Icon(Icons.Rounded.Delete, contentDescription = "删除整部")
            }
        }
    }
}

/** 二级：具体每一集的进度/暂停/继续/播放/删除 + 多选批量删 */
@Composable
private fun DownloadGroupScreen(
    title: String,
    tasks: List<DownloadTask>,
    onBack: () -> Unit,
    onPlayTask: (DownloadTask) -> Unit,
    onDeleteGroup: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    var selecting by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<Set<String>>(emptySet()) }
    var confirmDelete by remember { mutableStateOf<DownloadTask?>(null) }
    var confirmBatch by remember { mutableStateOf(false) }
    val done = tasks.count { it.status == DownloadStatus.Done }

    SettingsPage(title = title, onBack = onBack) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "完成 $done/${tasks.size} 集",
                    fontSize = 13.sp,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                if (selecting) {
                    TextButton(onClick = {
                        selected = if (selected.size == tasks.size) emptySet()
                        else tasks.map { it.id }.toSet()
                    }) {
                        Text(
                            if (selected.size == tasks.size && tasks.isNotEmpty()) "取消全选" else "全选",
                            color = DownloadCobalt, fontWeight = FontWeight.Bold,
                        )
                    }
                    TextButton(
                        onClick = { if (selected.isNotEmpty()) confirmBatch = true },
                        enabled = selected.isNotEmpty(),
                    ) {
                        Text("删除所选（${selected.size}）", color = Color(0xFFD64545), fontWeight = FontWeight.Bold)
                    }
                    TextButton(onClick = { selecting = false; selected = emptySet() }) { Text("完成") }
                } else {
                    TextButton(onClick = { selecting = true }) {
                        Text("多选删除", color = DownloadCobalt, fontWeight = FontWeight.Bold)
                    }
                    TextButton(onClick = onDeleteGroup) {
                        Text("删除整部", color = Color(0xFFD64545), fontWeight = FontWeight.Bold)
                    }
                }
            }
            tasks.forEach { task ->
                Card(
                    modifier = Modifier.fillMaxWidth()
                        .clickable(enabled = selecting) {
                            selected = if (task.id in selected) selected - task.id else selected + task.id
                        },
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (selecting) {
                            Checkbox(
                                checked = task.id in selected,
                                onCheckedChange = { checked ->
                                    selected = if (checked) selected + task.id else selected - task.id
                                },
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                task.episodeName.ifBlank { task.fileName },
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                task.fileName,
                                fontSize = 12.sp,
                                color = scheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(6.dp))
                            if (task.status != DownloadStatus.Done) {
                                LinearProgressIndicator(
                                    progress = { task.progress },
                                    modifier = Modifier.fillMaxWidth(),
                                    color = DownloadCobalt,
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
                                    scheme.error
                                } else {
                                    scheme.onSurfaceVariant
                                },
                            )
                        }
                        if (!selecting) {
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
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    confirmDelete?.let { task ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("删除下载") },
            text = { Text("删除《${task.title}》${task.episodeName} 的离线文件？") },
            confirmButton = {
                Button(
                    onClick = {
                        OfflineDownloads.remove(task.id)
                        confirmDelete = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFD64545)),
                ) { Text("删除") }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = null }) { Text("取消") }
            },
        )
    }
    if (confirmBatch) {
        AlertDialog(
            onDismissRequest = { confirmBatch = false },
            title = { Text("批量删除") },
            text = { Text("删除所选 ${selected.size} 集离线文件？") },
            confirmButton = {
                Button(
                    onClick = {
                        OfflineDownloads.removeMany(selected)
                        selected = emptySet()
                        selecting = false
                        confirmBatch = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFD64545)),
                ) { Text("删除所选") }
            },
            dismissButton = {
                TextButton(onClick = { confirmBatch = false }) { Text("取消") }
            },
        )
    }
}
