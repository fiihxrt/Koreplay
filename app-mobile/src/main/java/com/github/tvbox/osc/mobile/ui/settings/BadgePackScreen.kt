package com.github.tvbox.osc.mobile.ui.settings

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.mobile.ui.badges.BadgeClusterRow
import com.github.tvbox.osc.mobile.ui.badges.BadgePackInfo
import com.github.tvbox.osc.mobile.ui.badges.BadgeStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val BadgeOrange = Color(0xFFF59E0B)

/** 设置 → 徽章包：照参照形态——显示三开关、徽章包列表、添加、效果预览。 */
@Composable
fun BadgePackScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showAdd by remember { mutableStateOf(false) }
    var showFullPreview by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var managePack by remember { mutableStateOf<BadgePackInfo?>(null) }
    // 安装进度（已下/总数）与取消标记：大包预下载规格图时真显示、真可取消
    var installDone by remember { mutableStateOf(0) }
    var installTotal by remember { mutableStateOf(0) }
    var installCancelled by remember { mutableStateOf(false) }

    fun toast(text: String) = Toast.makeText(context, text, Toast.LENGTH_LONG).show()

    val packs = BadgeStore.revision.let { BadgeStore.list(context) }
    val current = packs.firstOrNull { it.id == BadgeStore.packId } ?: packs.first()
    val loaded = remember(current.id, BadgeStore.revision) { BadgeStore.load(context, current.id) }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null || busy) return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: throw IllegalStateException("文件读不出来")
                    val name = uri.lastPathSegment?.substringAfterLast('/') ?: "徽章包.zip"
                    BadgeStore.installFromFile(context, bytes, name)
                }
            }
            busy = false
            result.onSuccess {
                BadgeStore.updatePackId(it.id)
                toast("已安装并启用「${it.name}」")
            }.onFailure { toast("安装失败：${it.message ?: "文件不对"}") }
        }
    }

    SettingsPage(title = "徽章包", onBack = onBack) {
        SettingsGroup(
            "显示",
            footer = "关闭“启用媒体徽章”后，全站不再绘制徽章。规格与字幕语言徽章在播放器左下一排、平台 Logo 在右上角，三个开关各开各关；随播放控件只管左下一排。",
        ) {
            BadgeSwitchRow(
                icon = Icons.Rounded.Star, iconColor = SettingsTint.Red,
                title = "启用媒体徽章",
                checked = BadgeStore.enabled,
                onCheckedChange = { BadgeStore.updateEnabled(it) },
            )
            BadgeSwitchRow(
                icon = Icons.Rounded.PlayCircle, iconColor = SettingsTint.Green,
                title = "在播放器中显示",
                checked = BadgeStore.inPlayer,
                onCheckedChange = { BadgeStore.updateInPlayer(it) },
            )
            BadgeSwitchRow(
                icon = Icons.Rounded.NotificationsActive, iconColor = SettingsTint.Green,
                title = "随播放控件显示或隐藏",
                checked = BadgeStore.followControls,
                onCheckedChange = { BadgeStore.updateFollowControls(it) },
            )
            BadgeSwitchRow(
                icon = Icons.Rounded.Star, iconColor = SettingsTint.Purple,
                title = "显示规格徽章",
                checked = BadgeStore.showSpecs,
                onCheckedChange = { BadgeStore.updateShowSpecs(it) },
            )
            BadgeSwitchRow(
                icon = Icons.Rounded.PlayCircle, iconColor = SettingsTint.Red,
                title = "显示平台 Logo",
                checked = BadgeStore.showPlatform,
                onCheckedChange = { BadgeStore.updateShowPlatform(it) },
            )
            BadgeSwitchRow(
                icon = Icons.Rounded.Search, iconColor = SettingsTint.Green,
                title = "显示字幕语言徽章",
                checked = BadgeStore.showSubLang,
                onCheckedChange = { BadgeStore.updateShowSubLang(it) },
                divider = false,
            )
        }

        SettingsGroup(
            "徽章包",
            footer = "徽章包是轻量资源包（manifest.json + 图标），不是代码插件，支持 .zip 包和 Nuvio .json 包。" +
                "粘贴链接后自动下载并使用；已下载的包保存在本机，直接读本地文件绘制，只有点击“更新”时才重新下载。",
        ) {
            packs.forEachIndexed { index, pack ->
                val selected = pack.id == current.id
                SettingsRow(
                    icon = Icons.Rounded.AutoAwesome,
                    iconColor = SettingsTint.Purple,
                    title = pack.name,
                    subtitle = pack.subtitle,
                    value = if (selected) "已选择" else null,
                    divider = true,
                    onClick = {
                        if (selected && !pack.builtin) managePack = pack
                        else BadgeStore.updatePackId(pack.id)
                    },
                )
            }
            SettingsRow(
                icon = Icons.Rounded.Add,
                iconColor = SettingsTint.Red,
                title = "添加徽章包",
                value = if (busy) "安装中…" else null,
                divider = false,
                onClick = { if (!busy) showAdd = true },
            )
        }

        SettingsGroup("效果预览") {
            if (loaded != null) {
                val previewNames = listOf(
                    listOf("Netflix"), listOf("4K", "4K Ultra HD"), listOf("Remux", "REMUX"),
                    listOf("x265", "HEVC"), listOf("Dolby Vision"),
                    listOf("Atmos", "Dolby Atmos"), listOf("7.1", "7.1 Audio"),
                )
                val preview = previewNames.mapNotNull { names ->
                    loaded.filters.firstOrNull { it.name in names }
                }.map { listOf(it) }
                Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                    BadgeClusterRow(
                        pack = loaded,
                        clusters = preview,
                        height = 24.dp,
                        groupGap = 7.dp,
                        itemGap = 7.dp,
                        shadow = false,
                    )
                }
                SettingsDivider()
            }
            SettingsRow(
                icon = Icons.Rounded.Search,
                iconColor = SettingsTint.Green,
                title = "查看完整预览",
                divider = false,
                onClick = { showFullPreview = true },
            )
        }
        SettingsFootnote("当前使用：${current.name}")
        Spacer(Modifier.height(24.dp))
    }

    if (showAdd) {
        var url by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { if (!busy) showAdd = false },
            title = { Text("添加徽章包", fontWeight = FontWeight.Bold) },
            text = {
                Column {
                    Text(
                        "粘贴链接后自动下载并使用（支持 .zip 徽章包和 Nuvio .json 徽章包）；" +
                            "也可以导入已下载好的 .zip 文件。",
                        fontSize = 14.sp,
                        lineHeight = 20.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(14.dp))
                    TextField(
                        value = url,
                        onValueChange = { url = it },
                        placeholder = { Text("粘贴徽章包下载地址（.zip 或 .json）") },
                        singleLine = true,
                        enabled = !busy,
                        shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp),
                        colors = TextFieldDefaults.colors(
                            focusedIndicatorColor = Color.Transparent,
                            unfocusedIndicatorColor = Color.Transparent,
                            disabledIndicatorColor = Color.Transparent,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (busy) {
                        Spacer(Modifier.height(12.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                if (installTotal > 0) {
                                    "下载规格徽章 $installDone/$installTotal（其余按需下载）"
                                } else "下载安装中…",
                                fontSize = 13.sp,
                            )
                        }
                        if (installTotal > 0) {
                            Spacer(Modifier.height(8.dp))
                            LinearProgressIndicator(
                                progress = { installDone.toFloat() / installTotal.coerceAtLeast(1) },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = !busy && url.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = BadgeOrange),
                    onClick = {
                        busy = true
                        installDone = 0
                        installTotal = 0
                        installCancelled = false
                        scope.launch {
                            val result = runCatching {
                                withContext(Dispatchers.IO) {
                                    BadgeStore.installFromUrl(
                                        context, url,
                                        onProgress = { done, total ->
                                            installDone = done
                                            installTotal = total
                                        },
                                        isCancelled = { installCancelled },
                                    )
                                }
                            }
                            busy = false
                            result.onSuccess {
                                BadgeStore.updatePackId(it.id)
                                showAdd = false
                                toast(
                                    "已安装并启用「${it.name}」" +
                                        if (it.installNote.isNotBlank()) "（${it.installNote}）" else ""
                                )
                            }.onFailure {
                                toast(
                                    if (installCancelled) "已取消安装"
                                    else "安装失败：${it.message ?: "链接不对"}"
                                )
                            }
                        }
                    },
                ) { Text("下载并安装") }
            },
            dismissButton = {
                Row {
                    TextButton(
                        enabled = !busy,
                        onClick = {
                            showAdd = false
                            filePicker.launch(arrayOf("application/zip", "application/json", "*/*"))
                        },
                    ) { Text("从文件导入") }
                    TextButton(
                        onClick = {
                            if (busy) installCancelled = true else showAdd = false
                        },
                    ) { Text(if (busy) "取消安装" else "取消") }
                }
            },
        )
    }

    managePack?.let { pack ->
        AlertDialog(
            onDismissRequest = { managePack = null },
            title = { Text(pack.name, fontWeight = FontWeight.Bold) },
            text = { Text(pack.subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant) },
            confirmButton = {
                TextButton(
                    enabled = !busy && pack.sourceUrl.isNotBlank(),
                    onClick = {
                        busy = true
                        scope.launch {
                            val result = runCatching {
                                withContext(Dispatchers.IO) { BadgeStore.update(context, pack) }
                            }
                            busy = false
                            managePack = null
                            result.onSuccess { toast("「${it.name}」已更新") }
                                .onFailure { toast("更新失败：${it.message ?: "下载失败"}") }
                        }
                    },
                ) { Text("更新") }
            },
            dismissButton = {
                Row {
                    TextButton(
                        enabled = !busy,
                        onClick = {
                            BadgeStore.delete(context, pack)
                            managePack = null
                            toast("已删除「${pack.name}」")
                        },
                    ) { Text("删除", color = MaterialTheme.colorScheme.error) }
                    TextButton(onClick = { managePack = null }) { Text("取消") }
                }
            },
        )
    }

    if (showFullPreview && loaded != null) {
        AlertDialog(
            onDismissRequest = { showFullPreview = false },
            title = { Text("${current.name} · 全部徽章", fontWeight = FontWeight.Bold) },
            text = {
                Column(
                    Modifier
                        .height(420.dp)
                        .padding(top = 4.dp),
                ) {
                    // 上千条的大包用懒加载网格，只组合可见项，图片按需加载
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(minSize = 72.dp),
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        items(loaded.filters, key = { it.id }) { filter ->
                            BadgeClusterRow(
                                pack = loaded,
                                clusters = listOf(listOf(filter)),
                                height = 24.dp,
                                shadow = false,
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "共 ${loaded.filters.size} 个徽章",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showFullPreview = false }) { Text("关闭") }
            },
        )
    }
}

@Composable
private fun BadgeSwitchRow(
    icon: ImageVector,
    iconColor: Color,
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    divider: Boolean = true,
) {
    SettingsRow(
        icon = icon,
        iconColor = iconColor,
        title = title,
        divider = divider,
        onClick = { onCheckedChange(!checked) },
        trailing = {
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                // 与字幕描边等现有设置开关同色（钴蓝 primary）
                colors = settingsSwitchColors(),
            )
        },
    )
}
