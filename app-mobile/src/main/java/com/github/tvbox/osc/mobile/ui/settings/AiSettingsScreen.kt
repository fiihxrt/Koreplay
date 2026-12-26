package com.github.tvbox.osc.mobile.ui.settings

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.github.tvbox.osc.mobile.ui.home.HubAiStore
import com.github.tvbox.osc.mobile.ui.home.hubAiFetchModels
import com.github.tvbox.osc.mobile.ui.home.hubAiTestConnection
import com.github.tvbox.osc.mobile.ui.player.SubtitleTranslator
import kotlinx.coroutines.launch

/** 服务商预设：选了自动填接口地址（自定义不填），模型手填或获取列表选 */
private data class AiProviderPreset(val id: String, val label: String, val baseUrl: String)

private val AiProviders = listOf(
    AiProviderPreset("custom", "自定义 OpenAI 兼容网关", ""),
    AiProviderPreset("openai", "OpenAI", "https://api.openai.com/v1"),
    AiProviderPreset("deepseek", "DeepSeek", "https://api.deepseek.com/v1"),
    AiProviderPreset("openrouter", "OpenRouter", "https://openrouter.ai/api/v1"),
    AiProviderPreset("ollama", "Ollama 本地", "http://127.0.0.1:11434/v1"),
)

/**
 * 设置 → AI 大模型：做三项——大模型配置、观影助手、缓存清理（字幕翻译等重做规格）。
 * 配置与「今天看什么」共用同一份（HubAiStore），密钥 AndroidKeyStore 加密存本机。
 */
@Composable
fun AiSettingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var tick by remember { mutableIntStateOf(0) }
    var showConfig by remember { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }
    var testResult by remember { mutableStateOf("") }

    val configured = tick.let { HubAiStore.configured }
    val aiCacheBytes = tick.let { HubAiStore.cacheSizeBytes() }

    fun toast(text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()

    SettingsPage(title = "AI 大模型", onBack = onBack) {
        SettingsGroup(
            "大模型",
            footer = "填自己的服务商与 API Key，全部 AI 功能共用这一份配置；保存后总开关自动打开。" +
                "密钥加密保存在本机，不进入备份与云同步。",
        ) {
            SettingsRow(
                icon = Icons.Rounded.AutoAwesome, iconColor = SettingsTint.Purple,
                title = "当前状态",
                value = if (configured) "已配置 · ${HubAiStore.providerLabel}" else "未配置",
                onClick = { showConfig = true },
            )
            SettingsRow(
                icon = Icons.Rounded.Settings, iconColor = SettingsTint.Purple,
                title = "配置服务商 / Key",
                value = HubAiStore.model.ifBlank { "未填模型" },
                onClick = { showConfig = true },
            )
            SettingsRow(
                icon = Icons.Rounded.CheckCircle, iconColor = SettingsTint.Green,
                title = "测试连接",
                value = when {
                    testing -> "测试中…"
                    testResult.isNotEmpty() -> testResult
                    else -> null
                },
                onClick = {
                    if (!configured) {
                        showConfig = true
                    } else if (!testing) {
                        testing = true
                        testResult = ""
                        scope.launch {
                            runCatching { hubAiTestConnection() }
                                .onSuccess { testResult = "连接正常"; toast("连接正常") }
                                .onFailure {
                                    testResult = "失败"
                                    toast("测试失败：${it.message ?: "请求失败"}")
                                }
                            testing = false
                        }
                    }
                },
            )
            SettingsSwitchRow(
                title = "AI 总开关",
                icon = Icons.Rounded.AutoAwesome, iconColor = SettingsTint.Purple,
                subtitle = "关了伴看不调大模型",
                checked = tick.let { HubAiStore.enabled },
                onCheckedChange = { HubAiStore.enabled = it; tick++ },
                divider = false,
            )
        }

        SettingsGroup(
            "伴看",
            footer = "没有单独入口开关之外的设置：配置好大模型后直接可用，入口在播放器「更多设置 → 伴看」。" +
                "只把片名、集数和问题发给大模型，严格防剧透。",
        ) {
            SettingsSwitchRow(
                title = "伴看 · 防剧透",
                icon = Icons.Rounded.AutoAwesome, iconColor = SettingsTint.Purple,
                subtitle = if (configured) "已可用 · 人物关系 / 剧情回顾" else "先配置大模型",
                checked = tick.let { HubAiStore.companionEnabled },
                onCheckedChange = { HubAiStore.companionEnabled = it; tick++ },
                divider = false,
            )
        }

        SettingsGroup(
            "陪睡",
            footer = "点悬浮精灵说话或打字下令：影视默认国外源（电影欧美/电视剧美剧/动漫日漫，" +
                "明说国产才推国产），听书走真人声音；自动听视频+后台播放，播完停。" +
                "AI总开关关了陪睡不调大模型，改按分类挑片。长按精灵可隐藏。",
        ) {
            SettingsSwitchRow(
                title = "AI陪睡",
                icon = Icons.Rounded.AutoAwesome, iconColor = SettingsTint.Purple,
                subtitle = "影视/听书后台陪睡，播完停",
                checked = tick.let { com.github.tvbox.osc.mobile.ui.aisleep.AiSleepStore.enabled },
                onCheckedChange = {
                    com.github.tvbox.osc.mobile.ui.aisleep.AiSleepStore.chooseEnabled(it)
                    tick++
                },
            )
            com.github.tvbox.osc.mobile.ui.aisleep.ElfKind.entries.forEach { elf ->
                SettingsRadioRow(
                    title = "3D精灵 · ${elf.label}",
                    subtitle = when (elf) {
                        com.github.tvbox.osc.mobile.ui.aisleep.ElfKind.Sheep -> "照 GDriplay 图标的小羊，悬浮可拖动"
                        com.github.tvbox.osc.mobile.ui.aisleep.ElfKind.Girl -> "小女孩精灵，悬浮可拖动"
                        com.github.tvbox.osc.mobile.ui.aisleep.ElfKind.Off -> "不显示精灵"
                    },
                    selected = tick.let {
                        com.github.tvbox.osc.mobile.ui.aisleep.AiSleepStore.elf == elf
                    },
                    onClick = {
                        com.github.tvbox.osc.mobile.ui.aisleep.AiSleepStore.chooseElf(elf)
                        tick++
                    },
                    divider = elf != com.github.tvbox.osc.mobile.ui.aisleep.ElfKind.Off,
                )
            }
        }

        SettingsGroup(
            "缓存",
            footer = "AI 缓存是字幕译文等整理结果，清除后下次打开会重新请求大模型。" +
                "图片与接口缓存在设置 → 服务与存储 → 存储与缓存里清。",
        ) {
            SettingsRow(
                icon = Icons.Rounded.DeleteSweep, iconColor = SettingsTint.Red,
                title = "清除 AI 整理缓存",
                value = formatBytes(aiCacheBytes),
                onClick = {
                    val freed = HubAiStore.cacheClear()
                    SubtitleTranslator.clearCache()
                    toast("已清除 AI 缓存 ${formatBytes(freed)}")
                    tick++
                },
                divider = false,
            )
        }
    }

    if (showConfig) {
        AiProviderConfigDialog(
            onDismiss = { showConfig = false },
            onSaved = {
                showConfig = false
                HubAiStore.enabled = true
                testResult = ""
                tick++
                toast("AI 配置已保存")
            },
        )
    }

}

/** 配置 AI 大模型：服务商 / 接口地址 / API Key / 模型，获取模型列表 + 检测连接 */
@Composable
private fun AiProviderConfigDialog(onDismiss: () -> Unit, onSaved: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var provider by remember { mutableStateOf(HubAiStore.provider) }
    var baseUrl by remember { mutableStateOf(HubAiStore.baseUrl) }
    var model by remember { mutableStateOf(HubAiStore.model) }
    var apiKey by remember { mutableStateOf(HubAiStore.apiKey()) }
    var busy by remember { mutableStateOf(false) }
    var models by remember { mutableStateOf<List<String>>(emptyList()) }
    var status by remember { mutableStateOf("") }

    fun toast(text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("配置 AI 大模型") },
        text = {
            Column(
                Modifier
                    .heightIn(max = 560.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("API Key 只存本机，服务商与接口域名绑定，不会发给其他网站。保存后直接使用，不用再逐个功能启用。")
                Text("服务商")
                AiProviders.forEach { preset ->
                    SettingsRadioRow(
                        title = preset.label,
                        selected = provider == preset.id,
                        divider = false,
                        onClick = {
                            provider = preset.id
                            if (preset.baseUrl.isNotBlank()) baseUrl = preset.baseUrl
                        },
                    )
                }
                OutlinedTextField(
                    value = baseUrl,
                    onValueChange = { baseUrl = it },
                    label = { Text("接口地址（留空用官方默认）") },
                    placeholder = { Text("https://api.example.com/v1") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = apiKey,
                    onValueChange = { apiKey = it },
                    label = { Text("API Key（Ollama 本地可留空）") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = model,
                    onValueChange = { model = it },
                    label = { Text("模型") },
                    placeholder = { Text("gpt-4o-mini") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (models.isNotEmpty()) {
                    Text("选一个模型")
                    Column(Modifier.heightIn(max = 180.dp).verticalScroll(rememberScrollState())) {
                        models.forEach { id ->
                            SettingsRadioRow(
                                title = id,
                                selected = model == id,
                                divider = false,
                                onClick = { model = id },
                            )
                        }
                    }
                }
                if (busy) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        CircularProgressIndicator()
                        Text(status.ifBlank { "请求中…" })
                    }
                } else if (status.isNotEmpty()) {
                    Text(status)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TextButton(
                        enabled = !busy,
                        onClick = {
                            HubAiStore.save(baseUrl, model, apiKey, provider)
                            busy = true
                            status = "获取模型列表…"
                            scope.launch {
                                runCatching { hubAiFetchModels() }
                                    .onSuccess {
                                        models = it
                                        status = if (it.isEmpty()) "接口没返回模型，手填模型名" else "共 ${it.size} 个模型"
                                    }
                                    .onFailure { status = "获取失败：${it.message ?: "请求失败"}" }
                                busy = false
                            }
                        },
                    ) { Text("获取模型列表") }
                    TextButton(
                        enabled = !busy,
                        onClick = {
                            HubAiStore.save(baseUrl, model, apiKey, provider)
                            busy = true
                            status = "检测连接…"
                            scope.launch {
                                runCatching { hubAiTestConnection() }
                                    .onSuccess { status = "连接正常" }
                                    .onFailure { status = "连接失败：${it.message ?: "请求失败"}" }
                                busy = false
                            }
                        },
                    ) { Text("检测连接") }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                HubAiStore.save(baseUrl, model, apiKey, provider)
                onSaved()
            }) { Text("保存并继续") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}
