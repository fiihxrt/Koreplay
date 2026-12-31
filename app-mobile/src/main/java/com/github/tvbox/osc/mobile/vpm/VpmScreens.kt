package com.github.tvbox.osc.mobile.vpm

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Rect
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.fongmi.vodplus.module.ExternalResult
import com.fongmi.vodplus.module.ModulePage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.function.Consumer
import java.util.function.IntConsumer

// ---------- 共用安装流程（三处入口共用同一安装器与指纹确认弹窗） ----------

class VpmInstallerState {
    var busy by mutableStateOf(false)
    var pending by mutableStateOf<VpmRuntime.InstallResult.NeedsConfirm?>(null)
    var message by mutableStateOf<String?>(null)

    fun start(context: Context, uri: Uri, scope: kotlinx.coroutines.CoroutineScope) {
        if (busy) return
        busy = true
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    VpmRuntime.init(context)
                    val cache = File(context.cacheDir, "vpm-import-${System.currentTimeMillis()}.vpm")
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        cache.outputStream().use { input.copyTo(it) }
                    } ?: throw IllegalStateException("无法读取所选文件")
                    VpmRuntime.inspect(cache)
                }.getOrElse { VpmRuntime.InstallResult.Failed(it.message ?: "读取失败") }
            }
            busy = false
            when (result) {
                is VpmRuntime.InstallResult.NeedsConfirm -> pending = result
                is VpmRuntime.InstallResult.Failed -> message = result.message
                is VpmRuntime.InstallResult.Done -> Unit
            }
        }
    }

    fun confirm(scope: kotlinx.coroutines.CoroutineScope) {
        val current = pending ?: return
        pending = null
        busy = true
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                VpmRuntime.install(current.verified, current.archive)
            }
            busy = false
            message = when (result) {
                is VpmRuntime.InstallResult.Done ->
                    if (result.needsRestart) {
                        "${result.module.manifest.name} 已更新，含原生库，需完整退出并重新打开 App 后生效"
                    } else {
                        "${result.module.manifest.name} v${result.module.manifest.version} 安装完成"
                    }
                is VpmRuntime.InstallResult.Failed -> result.message
                is VpmRuntime.InstallResult.NeedsConfirm -> null
            }
        }
    }
}

@Composable
fun rememberVpmInstaller(): VpmInstallerState = remember { VpmInstallerState() }

@Composable
fun VpmInstallDialogs(state: VpmInstallerState) {
    val scope = rememberCoroutineScope()
    if (state.busy) {
        AlertDialog(
            onDismissRequest = {},
            confirmButton = {},
            title = { Text("VPM 模块") },
            text = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(22.dp))
                    Spacer(Modifier.width(12.dp))
                    Text("正在校验签名与文件哈希…")
                }
            },
        )
    }
    state.pending?.let { pending ->
        val manifest = pending.verified.manifest
        AlertDialog(
            onDismissRequest = { state.pending = null },
            title = { Text(if (pending.isUpdate) "更新模块" else "安装模块") },
            text = {
                Column {
                    Text("${manifest.name} v${manifest.version}", fontWeight = FontWeight.Bold)
                    if (manifest.developer.isNotBlank()) Text("发布者：${manifest.developer}")
                    if (manifest.description.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text(manifest.description)
                    }
                    Spacer(Modifier.height(10.dp))
                    Text("发布者公钥指纹（SHA-256）：", style = MaterialTheme.typography.labelMedium)
                    Text(
                        manifest.fingerprint,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "模块运行在 GDriplay 进程内，是受信任代码扩展，不是安全沙箱。" +
                            if (pending.isUpdate) "同 ID 更新沿用发布者密钥，版本不倒退。" else "首次安装请确认指纹来源可信。",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { state.confirm(scope) }) { Text("确认安装") }
            },
            dismissButton = {
                TextButton(onClick = { state.pending = null }) { Text("取消") }
            },
        )
    }
    state.message?.let { message ->
        AlertDialog(
            onDismissRequest = { state.message = null },
            title = { Text("VPM 模块") },
            text = { Text(message) },
            confirmButton = {
                TextButton(onClick = { state.message = null }) { Text("好") }
            },
        )
    }
}

// ---------- 模块管理页 ----------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VpmManagerScreen(
    onBack: () -> Unit,
    onOpenModulePage: (moduleId: String, route: String, instanceId: String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val installer = rememberVpmInstaller()
    val version by VpmRuntime.version.collectAsState()
    val modules = remember(version) { VpmRuntime.installedModules() }
    val sources = remember(version) { VpmRuntime.registeredSources() }
    var uninstallTarget by remember { mutableStateOf<VpmRuntime.VpmModule?>(null) }
    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri -> if (uri != null) installer.start(context, uri, scope) }

    BackHandler { onBack() }
    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
    ) {
        Row(
            Modifier.fillMaxWidth()
                .padding(top = WindowInsets.statusBars.asPaddingValuesTop())
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回")
            }
            Column(Modifier.weight(1f)) {
                Text("VPM 模块", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text(
                    "影视＋ .vpm 插件原样装入 · 已装 ${modules.size} 个",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Button(onClick = { picker.launch(arrayOf("*/*")) }) {
                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("导入 .vpm")
            }
        }
        LazyColumn(
            Modifier.fillMaxSize()
                .padding(bottom = WindowInsets.navigationBars.asPaddingValuesBottom()),
        ) {
            if (modules.isEmpty()) {
                item {
                    Text(
                        "还没有装 VPM 模块。点右上角「导入 .vpm」选本地文件安装，" +
                            "也可以在插件市场顶部导入，或在文件管理器里点 .vpm 用 GDriplay 打开。",
                        modifier = Modifier.padding(20.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(modules, key = { it.manifest.id }) { module ->
                VpmModuleRow(
                    module = module,
                    onOpen = {
                        val entry = module.entry
                        val route = runCatching { entry?.pages()?.settingsRoute() }
                            .getOrNull()?.takeIf { it.isNotBlank() }
                            ?: module.manifest.desktopRoute.takeIf { it.isNotBlank() }
                            ?: "home"
                        onOpenModulePage(module.manifest.id, route, "")
                    },
                    onEnabledChange = { enabled ->
                        scope.launch(Dispatchers.IO) {
                            VpmRuntime.setEnabled(module.manifest.id, enabled)
                        }
                    },
                    onUninstall = { uninstallTarget = module },
                )
            }
            if (sources.isNotEmpty()) {
                item {
                    Text(
                        "模块注册的站源",
                        modifier = Modifier.padding(start = 20.dp, top = 18.dp, bottom = 6.dp),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        "一期注册表在此展示并可打开模块首页；引擎站源（CrawlerEngine）二期接入，未注入点播站源列表。",
                        modifier = Modifier.padding(horizontal = 20.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                items(sources, key = { "${it.moduleId}/${it.instanceId}" }) { source ->
                    Row(
                        Modifier.fillMaxWidth().clickable {
                            val module = VpmRuntime.module(source.moduleId)
                            val route = runCatching {
                                module?.entry?.pages()?.homeRoute(source.instanceId)
                            }.getOrNull()?.takeIf { it.isNotBlank() } ?: "home"
                            onOpenModulePage(source.moduleId, route, source.instanceId)
                        }.padding(horizontal = 20.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.Extension, contentDescription = null)
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(source.name)
                            Text(
                                source.moduleId,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
            item {
                Text(
                    "一期已接：安装验签、页面/Tab、生命周期与共享任务、VPN、内部代理、" +
                        "HostServices 日志/请求/注册站源。二期未接：引擎站源、详情/内容/目录/" +
                        "音乐/字体/设置/配置宿主、插槽、浏览器、字体包（supports 如实返回不支持）。" +
                        "桌面图标一期不做，desktopRoute 从管理页点模块打开。",
                    modifier = Modifier.padding(20.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
    uninstallTarget?.let { module ->
        AlertDialog(
            onDismissRequest = { uninstallTarget = null },
            title = { Text("卸载 ${module.manifest.name}？") },
            text = { Text("模块包会被删除，模块数据保留，重装后可继续使用。") },
            confirmButton = {
                TextButton(onClick = {
                    uninstallTarget = null
                    scope.launch(Dispatchers.IO) { VpmRuntime.uninstall(module.manifest.id) }
                }) { Text("卸载") }
            },
            dismissButton = {
                TextButton(onClick = { uninstallTarget = null }) { Text("取消") }
            },
        )
    }
    VpmInstallDialogs(installer)
}

/**
 * 「扩展」Tab 页（照影视＋截图形态）：大标题「扩展」+ 副标题真实可用计数 +
 * 右上「管理模块」；已启用模块白底圆角卡（图标/名称+版本胶囊/kind/描述两行/箭头），
 * 点卡打开模块主页面；无可用模块时空状态 + 导入按钮，不放假卡。
 * 顶部无遮挡：状态栏 inset padding、背景与页面同色；底部留导航栏与底栏空间。
 */
@Composable
fun VpmExtensionScreen(
    onManage: () -> Unit,
    onOpenModulePage: (moduleId: String, route: String, instanceId: String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val installer = rememberVpmInstaller()
    val version by VpmRuntime.version.collectAsState()
    val modules = remember(version) {
        VpmRuntime.installedModules().filter { it.enabled }
    }
    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri -> if (uri != null) installer.start(context, uri, scope) }

    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
    ) {
        Row(
            Modifier.fillMaxWidth()
                .padding(top = WindowInsets.statusBars.asPaddingValuesTop())
                .padding(start = 20.dp, end = 8.dp, top = 16.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    "扩展",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    "VPM 模块 · ${modules.size} 个可用",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            TextButton(onClick = onManage) { Text("管理模块") }
        }
        if (modules.isEmpty()) {
            Column(
                Modifier.fillMaxSize().padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Spacer(Modifier.height(64.dp))
                Icon(
                    Icons.Rounded.Extension, contentDescription = null,
                    modifier = Modifier.size(56.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(16.dp))
                Text(
                    "还没有可用的 VPM 模块",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    "导入影视＋ .vpm 模块后会出现在这里，点卡片打开模块页面。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(20.dp))
                Button(onClick = { picker.launch(arrayOf("*/*")) }) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("导入 .vpm")
                }
            }
        } else {
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 16.dp, end = 16.dp, top = 8.dp,
                    bottom = 96.dp + WindowInsets.navigationBars.asPaddingValuesBottom(),
                ),
            ) {
                items(modules, key = { it.manifest.id }) { module ->
                    VpmExtensionCard(module) {
                        val route = module.manifest.desktopRoute.takeIf { it.isNotBlank() }
                            ?: runCatching { module.entry?.pages()?.homeRoute("") }
                                .getOrNull()?.takeIf { it.isNotBlank() }
                            ?: "home"
                        onOpenModulePage(module.manifest.id, route, "")
                    }
                }
            }
        }
    }
    VpmInstallDialogs(installer)
}

@Composable
private fun VpmExtensionCard(
    module: VpmRuntime.VpmModule,
    onOpen: () -> Unit,
) {
    val manifest = module.manifest
    Card(
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)
            .clickable { onOpen() },
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(16.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val iconBitmap = remember(manifest.id, manifest.versionCode) {
                module.iconFile()?.let { BitmapFactory.decodeFile(it.absolutePath) }
            }
            if (iconBitmap != null) {
                Image(
                    bitmap = iconBitmap.asImageBitmap(),
                    contentDescription = null,
                    modifier = Modifier.size(52.dp).clip(RoundedCornerShape(12.dp)),
                )
            } else {
                Icon(
                    Icons.Rounded.Extension, contentDescription = null,
                    modifier = Modifier.size(52.dp),
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        manifest.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Spacer(Modifier.width(8.dp))
                    Box(
                        Modifier.clip(RoundedCornerShape(50))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Text(
                            "v${manifest.version}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (manifest.kind.isNotBlank()) {
                    Text(
                        manifest.kind,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (manifest.description.isNotBlank()) {
                    Text(
                        manifest.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (module.loadError.isNotBlank()) {
                    Text(
                        "加载失败：${module.loadError}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Icon(
                Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = "打开",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun VpmModuleRow(
    module: VpmRuntime.VpmModule,
    onOpen: () -> Unit,
    onEnabledChange: (Boolean) -> Unit,
    onUninstall: () -> Unit,
) {
    val manifest = module.manifest
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)
            .clickable { onOpen() },
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(16.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val iconBitmap = remember(module.manifest.id, module.manifest.versionCode) {
                module.iconFile()?.let { BitmapFactory.decodeFile(it.absolutePath) }
            }
            if (iconBitmap != null) {
                Image(
                    bitmap = iconBitmap.asImageBitmap(),
                    contentDescription = null,
                    modifier = Modifier.size(44.dp).clip(RoundedCornerShape(10.dp)),
                )
            } else {
                Icon(
                    Icons.Rounded.Extension, contentDescription = null,
                    modifier = Modifier.size(44.dp),
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    "${manifest.name} v${manifest.version}",
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    "${manifest.developer} · SDK ${manifest.sdk} · ${manifest.kind} · ${manifest.abi}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    "指纹 ${manifest.fingerprint.take(16)}…",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (module.loadError.isNotBlank()) {
                    Text(
                        "加载失败：${module.loadError}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
            // module.enabled 是普通字段非 snapshot 状态，行会被 Compose 跳过重绘，
            // 开关当下不显示变化。用行内状态即时刷新，落盘走 onEnabledChange。
            var checked by remember(module.manifest.id) { mutableStateOf(module.enabled) }
            Switch(checked = checked, onCheckedChange = { value ->
                checked = value
                onEnabledChange(value)
            })
            IconButton(onClick = onUninstall) {
                Icon(Icons.Rounded.Delete, contentDescription = "卸载")
            }
        }
    }
}

@Composable
private fun WindowInsets.asPaddingValuesTop(): Dp =
    with(LocalDensity.current) { getTop(this).toDp() }

@Composable
private fun WindowInsets.asPaddingValuesBottom(): Dp =
    with(LocalDensity.current) { getBottom(this).toDp() }

// ---------- 模块页面容器 ----------

private class PageSession(
    val moduleId: String,
    val route: String,
    val instanceId: String,
    val sheet: Boolean = false,
)

@Composable
fun VpmModulePageScreen(
    moduleId: String,
    route: String,
    instanceId: String,
    bottomPadding: Dp = 0.dp,
    onBack: () -> Unit,
) {
    val stack = remember(moduleId, route, instanceId) {
        mutableStateListOf(PageSession(moduleId, route, instanceId))
    }
    var sheet by remember(moduleId) { mutableStateOf<PageSession?>(null) }
    val current = stack.lastOrNull()
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        if (current != null) {
            VpmPageSessionHost(
                session = current,
                bottomPadding = bottomPadding,
                onOpenPage = { nextRoute, nextInstance ->
                    stack.add(PageSession(moduleId, nextRoute, nextInstance))
                },
                onOpenSheet = { nextRoute, nextInstance ->
                    sheet = PageSession(moduleId, nextRoute, nextInstance, sheet = true)
                },
                onBack = {
                    if (stack.size > 1) stack.removeAt(stack.lastIndex) else onBack()
                },
            )
        }
        sheet?.let { sheetSession ->
            val module = VpmRuntime.module(moduleId)
            val compact = module?.manifest?.compactSheets?.contains(sheetSession.route) == true
            VpmSheetHost(
                session = sheetSession,
                compact = compact,
                onOpenPage = { nextRoute, nextInstance ->
                    sheet = null
                    stack.add(PageSession(moduleId, nextRoute, nextInstance))
                },
                onOpenSheet = { nextRoute, nextInstance ->
                    sheet = PageSession(moduleId, nextRoute, nextInstance, sheet = true)
                },
                onDismiss = { sheet = null },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VpmSheetHost(
    session: PageSession,
    compact: Boolean,
    onOpenPage: (String, String) -> Unit,
    onOpenSheet: (String, String) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Box(
            Modifier.fillMaxWidth()
                .then(if (compact) Modifier.heightIn(max = 560.dp) else Modifier.height(640.dp)),
        ) {
            VpmPageSessionHost(
                session = session,
                bottomPadding = 0.dp,
                onOpenPage = onOpenPage,
                onOpenSheet = onOpenSheet,
                onBack = onDismiss,
            )
        }
    }
}

@Composable
private fun VpmPageSessionHost(
    session: PageSession,
    bottomPadding: Dp,
    onOpenPage: (String, String) -> Unit,
    onOpenSheet: (String, String) -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    // ModalBottomSheet 在 Dialog 窗口里，LocalContext 是 ContextThemeWrapper 包装层，
    // 直接 as? Activity 必为 null（真机 sheet 误报「模块未启用或已卸载」根因），
    // 须穿透 ContextWrapper 找 Activity（照 HuijingScreen/MobileRoot 现成写法）。
    val activity = remember(context) {
        var ctx: android.content.Context? = context
        var found: Activity? = null
        while (ctx != null && found == null) {
            if (ctx is Activity) found = ctx
            else ctx = (ctx as? android.content.ContextWrapper)?.baseContext
        }
        found
    }
    val module = VpmRuntime.module(session.moduleId)
    if (activity == null || module == null || !module.enabled) {
        android.util.Log.w(
            "VpmScreens",
            "page host blocked module=${session.moduleId} route=${session.route} " +
                "activity=${activity != null} moduleFound=${module != null} enabled=${module?.enabled}",
        )
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("模块未启用或已卸载")
        }
        return
    }
    // 模块页固定深色：DayNight 在系统浅色下把模块深色配色冲成浅底灰卡、文字发灰
    // （Mihomo 真机实测）。themeColors 一律给深色方案，VpmModuleTheme 同为 Dark。
    val scheme = androidx.compose.material3.darkColorScheme()
    val colors = remember(scheme) {
        mapOf(
            "background" to scheme.background.toArgb(),
            "surface" to scheme.surface.toArgb(),
            "onBackground" to scheme.onBackground.toArgb(),
            "onSurface" to scheme.onSurface.toArgb(),
            "onSurfaceVariant" to scheme.onSurfaceVariant.toArgb(),
            "primary" to scheme.primary.toArgb(),
            "onPrimary" to scheme.onPrimary.toArgb(),
            "outline" to scheme.outline.toArgb(),
        )
    }
    val density = LocalDensity.current
    val insets = WindowInsets.statusBars.union(WindowInsets.navigationBars)
        .union(WindowInsets.ime).union(WindowInsets.displayCutout)
    val insetsRect = with(density) {
        Rect(
            insets.getLeft(this, androidx.compose.ui.unit.LayoutDirection.Ltr),
            insets.getTop(this),
            insets.getRight(this, androidx.compose.ui.unit.LayoutDirection.Ltr),
            insets.getBottom(this),
        )
    }
    val statusTop = with(density) { WindowInsets.statusBars.getTop(this).toDp() }
    val navigationBottom = with(density) { WindowInsets.navigationBars.getBottom(this).toDp() }

    val pageState = remember(session) { mutableStateOf<ModulePage?>(null) }
    var page by pageState
    var pageView by remember(session) { mutableStateOf<View?>(null) }
    var error by remember(session) { mutableStateOf<String?>(null) }
    var destroyed by remember(session) { mutableStateOf(false) }
    var toolbarActions by remember(session) { mutableStateOf<View?>(null) }
    var dialogState by remember(session) {
        mutableStateOf<Triple<String, View?, Pair<String, Runnable?>>?>(null)
    }
    var chooseState by remember(session) {
        mutableStateOf<Triple<String, Array<String>, IntConsumer>?>(null)
    }
    val insetsListeners = remember(session) { mutableListOf<Consumer<Rect>>() }
    val insetsState = remember(session) { mutableStateOf(Rect()) }
    insetsState.value = insetsRect
    val savedState = remember(session) { Bundle() }

    var launchCallback by remember(session) { mutableStateOf<Consumer<ExternalResult>?>(null) }
    val launchLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        launchCallback?.accept(ExternalResult(result.resultCode, result.data))
        launchCallback = null
    }
    var permissionCallback by remember(session) {
        mutableStateOf<Consumer<Map<String, Boolean>>?>(null)
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { result ->
        permissionCallback?.accept(result)
        permissionCallback = null
    }

    // container 只按 session 建一次（host 在 LaunchedEffect 里拿它）；page/insets 走 holder 现读，
    // 否则捕获 page=null 旧值，setToolbarActions 恒 false、back/safeInsets 全是旧的。
    val container = remember(session) {
        object : VpmPageContainer {
            override fun openPage(route: String, instanceId: String) {
                runCatching { onOpenPage(route, instanceId) }
                    .onFailure { moduleCallbackFailed(activity, "打开模块页面", it) }
            }
            override fun openSheet(route: String, instanceId: String) {
                runCatching { onOpenSheet(route, instanceId) }
                    .onFailure { moduleCallbackFailed(activity, "打开模块面板", it) }
            }
            override fun back() {
                if (pageState.value?.onBack() != true) onBack()
            }
            override fun showDialog(
                title: String, content: View?, action: String, confirm: Runnable?,
            ) {
                runCatching { dialogState = Triple(title, content, action to confirm) }
                    .onFailure { moduleCallbackFailed(activity, "打开模块弹窗", it) }
            }
            override fun showChoose(title: String, items: Array<String>, selected: IntConsumer) {
                runCatching { chooseState = Triple(title, items, selected) }
                    .onFailure { moduleCallbackFailed(activity, "打开模块菜单", it) }
            }
            override fun launch(intent: Intent, result: Consumer<ExternalResult>) {
                launchCallback = result
                runCatching { launchLauncher.launch(intent) }
                    .onFailure { result.accept(ExternalResult(Activity.RESULT_CANCELED, null)) }
            }
            override fun permissions(
                names: Array<String>,
                result: Consumer<Map<String, Boolean>>,
            ) {
                permissionCallback = result
                permissionLauncher.launch(names)
            }
            override fun setToolbarActions(actions: View): Boolean {
                if (pageState.value?.showHostToolbar() != true) return false
                toolbarActions = actions
                return true
            }
            override fun safeInsets(): Rect {
                val current = pageState.value ?: return Rect()
                if (!current.edgeToEdge()) return Rect()
                val rect = Rect(insetsState.value)
                if (current.showHostToolbar()) rect.top = 0
                return rect
            }
            override fun onSafeInsetsChanged(listener: Consumer<Rect>): AutoCloseable {
                insetsListeners.add(listener)
                listener.accept(safeInsets())
                return AutoCloseable { insetsListeners.remove(listener) }
            }
            override fun systemBars(status: Int, navigation: Int, darkIcons: Boolean): Boolean {
                val window = activity.window
                if (status != 0) window.statusBarColor = status
                if (navigation != 0) window.navigationBarColor = navigation
                val controller = androidx.core.view.WindowCompat
                    .getInsetsController(window, window.decorView)
                controller.isAppearanceLightStatusBars = darkIcons
                controller.isAppearanceLightNavigationBars = darkIcons
                return true
            }
            override fun isDestroyed(): Boolean = destroyed
        }
    }

    LaunchedEffect(session) {
        withContext(Dispatchers.IO) {
            runCatching {
                val entry = module.entry
                    ?: throw IllegalStateException("模块入口未加载")
                val provider = entry.pages()
                    ?: throw IllegalStateException("模块没有页面")
                provider.create(session.route, session.instanceId)
            }
        }.onSuccess { created ->
            page = created
            runCatching {
                val host = VpmPageHost(activity, module, session.instanceId, container, colors)
                pageView = created.createView(host, savedState)
                created.onVisible()
            }.onFailure { error = it.message ?: "页面创建失败" }
        }.onFailure { error = it.message ?: "页面创建失败" }
    }

    LaunchedEffect(insetsRect) {
        insetsListeners.toList().forEach { listener ->
            runCatching { listener.accept(container.safeInsets()) }
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(session, lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> runCatching { page?.onVisible() }
                Lifecycle.Event.ON_PAUSE -> runCatching { page?.onHidden() }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            VpmWebFullscreen.exit()
            destroyed = true
            runCatching { page?.saveState(savedState) }
            runCatching { page?.onHidden() }
            runCatching { page?.destroy() }
            pageView?.let { view -> (view.parent as? ViewGroup)?.removeView(view) }
        }
    }

    BackHandler {
        // WebView 全屏中返回先退出全屏，不退页面。
        if (!VpmWebFullscreen.exit() && page?.onBack() != true) onBack()
    }

    val currentPage = page
    val edgeToEdge = currentPage?.edgeToEdge() == true
    val showToolbar = currentPage?.showHostToolbar() == true && !session.sheet
    // 顶部灰带修复：容器背景取模块页面自身背景色（Mihomo 深色页），状态栏区同色沉浸、
    // 图标明暗按背景亮度，底部同色无白条；取不到才用宿主背景。
    val pageBackground = remember(pageView) { moduleBackgroundColor(pageView) }
    val containerBackground = pageBackground?.let { androidx.compose.ui.graphics.Color(it) }
        ?: scheme.background
    DisposableEffect(pageBackground) {
        val window = activity.window
        val oldStatus = window.statusBarColor
        val oldNav = window.navigationBarColor
        if (pageBackground != null) {
            window.statusBarColor = pageBackground
            window.navigationBarColor = pageBackground
            val controller = androidx.core.view.WindowCompat
                .getInsetsController(window, window.decorView)
            val light = isLightColor(pageBackground)
            controller.isAppearanceLightStatusBars = light
            controller.isAppearanceLightNavigationBars = light
        }
        onDispose {
            window.statusBarColor = oldStatus
            window.navigationBarColor = oldNav
        }
    }
    // 容器铺满全窗（含状态栏/导航栏区），背景与页面同色，底部无白条；
    // edgeToEdge 模块自己按 safeInsets 避让，老模块宿主加状态栏/导航栏 padding，
    // padding 区同背景色不留色带。宿主不叠加自己的顶栏（工具栏按 SDK12 声明走）。
    Column(
        Modifier.fillMaxSize().background(containerBackground)
            .padding(
                top = if (edgeToEdge || showToolbar) 0.dp else statusTop,
                bottom = if (edgeToEdge) 0.dp else maxOf(navigationBottom, bottomPadding),
            ),
    ) {
        if (showToolbar) {
            Row(
                Modifier.fillMaxWidth().padding(top = statusTop)
                    .height(56.dp).padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { if (page?.onBack() != true) onBack() }) {
                    Icon(
                        Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "返回",
                        tint = scheme.onBackground,
                    )
                }
                Text(
                    currentPage?.title()?.takeIf { it.isNotBlank() } ?: module.manifest.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = scheme.onBackground,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                toolbarActions?.let { actions ->
                    AndroidView(factory = { (actions.parent as? ViewGroup)?.removeView(actions); actions })
                }
            }
        }
        Box(Modifier.fillMaxSize()) {
            when {
                error != null -> Text(
                    "模块页面打开失败：$error",
                    modifier = Modifier.align(Alignment.Center).padding(24.dp),
                    color = scheme.error,
                )
                pageView != null -> AndroidView(
                    factory = {
                        val v = pageView!!
                        (v.parent as? ViewGroup)?.removeView(v)
                        // 模块 WebView 的 <video> 全屏由宿主接 custom view，
                        // 否则点全屏黑屏（蘑菇视频实测）。
                        VpmWebFullscreen.install(v, activity)
                        v
                    },
                    modifier = Modifier.fillMaxSize(),
                    update = { view ->
                        if (view !== pageView) {
                            (view.parent as? ViewGroup)?.removeView(view)
                        } else {
                            VpmWebFullscreen.install(view, activity)
                        }
                    },
                )
                else -> CircularProgressIndicator(Modifier.align(Alignment.Center))
            }
        }
    }

    // 模块 dialog/choose 用原生 AlertDialog（包 Material 主题）渲染：Compose AlertDialog
    // 对模块 AndroidView 内容做 intrinsic 测量会抛异常整 App 闪退（订阅行链接图标实测）。
    dialogState?.let { (title, content, actionPair) ->
        DisposableEffect(dialogState) {
            val dialog = runCatching {
                val builder = android.app.AlertDialog.Builder(
                    android.view.ContextThemeWrapper(
                        activity, com.github.tvbox.osc.mobile.R.style.VpmModuleTheme,
                    ),
                ).setTitle(title)
                if (content != null) {
                    (content.parent as? ViewGroup)?.removeView(content)
                    builder.setView(content)
                }
                if (actionPair.second != null) {
                    builder.setPositiveButton(actionPair.first.ifBlank { "确定" }) { _, _ ->
                        dialogState = null
                        runCatching { actionPair.second?.run() }
                            .onFailure { moduleCallbackFailed(activity, "模块操作", it) }
                    }
                    builder.setNegativeButton("取消") { _, _ -> dialogState = null }
                } else {
                    builder.setPositiveButton("关闭") { _, _ -> dialogState = null }
                }
                builder.setOnDismissListener { if (dialogState != null) dialogState = null }
                builder.show()
            }.onFailure { moduleCallbackFailed(activity, "打开模块弹窗", it) }.getOrNull()
            onDispose { runCatching { dialog?.dismiss() } }
        }
    }
    chooseState?.let { (title, items, selected) ->
        DisposableEffect(chooseState) {
            val dialog = runCatching {
                android.app.AlertDialog.Builder(
                    android.view.ContextThemeWrapper(
                        activity, com.github.tvbox.osc.mobile.R.style.VpmModuleTheme,
                    ),
                ).setTitle(title)
                    .setItems(items) { _, which ->
                        chooseState = null
                        runCatching { selected.accept(which) }
                            .onFailure { moduleCallbackFailed(activity, "模块菜单", it) }
                    }
                    .setOnDismissListener { if (chooseState != null) chooseState = null }
                    .show()
            }.onFailure { moduleCallbackFailed(activity, "打开模块菜单", it) }.getOrNull()
            onDispose { runCatching { dialog?.dismiss() } }
        }
    }

}

/** 模块回调异常只 toast+日志，不许整 App 闪退。 */
private fun moduleCallbackFailed(activity: Activity, what: String, error: Throwable) {
    android.util.Log.e("VpmModule", "$what failed", error)
    toastVpm(activity, "$what 失败：${error.message ?: error.javaClass.simpleName}")
}

/** 取模块页面根背景色（递归找第一个 ColorDrawable），供顶部/底部同色沉浸。 */
private fun moduleBackgroundColor(view: View?): Int? {
    if (view == null) return null
    (view.background as? android.graphics.drawable.ColorDrawable)?.let { return it.color }
    if (view is ViewGroup) {
        for (i in 0 until view.childCount) {
            moduleBackgroundColor(view.getChildAt(i))?.let { return it }
        }
    }
    return null
}

private fun isLightColor(color: Int): Boolean {
    val r = android.graphics.Color.red(color) / 255.0
    val g = android.graphics.Color.green(color) / 255.0
    val b = android.graphics.Color.blue(color) / 255.0
    return 0.2126 * r + 0.7152 * g + 0.0722 * b > 0.6
}

fun toastVpm(context: Context, message: String) {
    Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
}
