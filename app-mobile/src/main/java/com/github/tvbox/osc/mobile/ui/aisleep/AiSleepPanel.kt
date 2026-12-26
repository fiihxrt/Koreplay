package com.github.tvbox.osc.mobile.ui.aisleep

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.github.tvbox.osc.mobile.data.PlayRequest
import com.github.tvbox.osc.mobile.data.VodItem
import com.github.tvbox.osc.mobile.ui.player.BackgroundPlaybackService
import com.github.tvbox.osc.mobile.ui.player.PlayerSession
import kotlinx.coroutines.launch

/**
 * AI陪睡面板：点精灵打开。双页签（影视/听书）可手动切，输入自动识别模式，
 * 播前显示识别结果（类型+地区口径）可点页签/类型纠正。
 * 打字和语音识别两个入口都要：麦克风识别结果填进输入框，可改再发。
 */
@Composable
fun AiSleepPanel(
    historyTitles: List<String>,
    favoriteTitles: List<String>,
    /** 按片名跨站源搜，命中返回条目；搜不到返回 null（引擎换一部） */
    searchTitle: suspend (String) -> VodItem?,
    /** 打开条目详情并自动播放（陪睡钩子在 PlayerSession 起播时接管） */
    onOpenItem: (VodItem) -> Unit,
    /** 最近观看未看完的一部（继续陪睡其次续这个，详情自动从历史进度续） */
    recentItem: VodItem? = null,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var input by remember { mutableStateOf("") }
    var tab by remember { mutableStateOf(0) } // 0 影视 / 1 听书
    var forcedKind by remember { mutableStateOf<SleepKind?>(null) }
    var listening by remember { mutableStateOf(false) }
    var working by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }

    val parsed = remember(input) { parseSleepIntent(input.ifBlank { "推荐一部电影陪睡" }) }
    // 页签手动切优先；没手动切时按识别结果
    val effectiveKind = forcedKind
        ?: if (tab == 1) SleepKind.Audiobook
        else if (parsed.kind == SleepKind.Audiobook) SleepKind.Movie
        else parsed.kind
    val intent = parsed.copy(kind = effectiveKind)

    var recognizer by remember { mutableStateOf<SpeechRecognizer?>(null) }
    DisposableEffect(Unit) {
        onDispose {
            runCatching { recognizer?.destroy() }
            recognizer = null
        }
    }

    fun startListening() {
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            status = "这台手机没有可用的语音识别，可以打字"
            return
        }
        runCatching { recognizer?.destroy() }
        val sr = SpeechRecognizer.createSpeechRecognizer(context)
        recognizer = sr
        sr.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) { listening = true; status = "正在听，你说…" }
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() { listening = false }
            override fun onError(error: Int) {
                listening = false
                status = when (error) {
                    SpeechRecognizer.ERROR_NO_MATCH -> "没听清，再说一次或打字"
                    SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "没听到声音，再试一次"
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "麦克风权限没给，可以打字"
                    else -> "语音识别失败（$error），可以打字"
                }
            }
            override fun onResults(results: Bundle?) {
                listening = false
                val text = results
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull().orEmpty()
                if (text.isNotBlank()) {
                    input = text
                    // 识别到听书/故事自动切听书页签，影视切影视页签
                    val kind = parseSleepIntent(text).kind
                    tab = if (kind == SleepKind.Audiobook) 1 else 0
                    forcedKind = null
                    status = "听到了，检查一下对不对，点开始陪睡"
                }
            }
            override fun onPartialResults(partialResults: Bundle?) {
                val text = partialResults
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull().orEmpty()
                if (text.isNotBlank()) input = text
            }
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        val intentSpeech = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "zh-CN")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }
        runCatching { sr.startListening(intentSpeech) }
            .onFailure {
                listening = false
                status = "语音识别起不来，可以打字"
            }
    }

    val micPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) startListening() else status = "麦克风权限没给，可以打字"
    }

    fun onMic() {
        if (listening) {
            runCatching { recognizer?.stopListening() }
            listening = false
            return
        }
        val granted = ContextCompat.checkSelfPermission(
            context, Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) startListening() else micPermission.launch(Manifest.permission.RECORD_AUDIO)
    }

    /** 继续陪睡：优先上次陪睡没播完的，其次最近观看未看完的 */
    fun continueSleep(): Boolean {
        val last = AiSleepStore.lastSleep()
        if (last != null) {
            AiSleepStore.arm(last.title)
            if (last.kind == SleepKind.Audiobook && last.audioUrl.isNotBlank()) {
                AiSleepAudio.play(
                    context,
                    SleepAudioPick(last.title, last.episodeName, last.audioUrl, last.cover),
                    startPositionMs = last.positionMs,
                )
                Toast.makeText(context, "继续陪睡《${last.title}》，播完自动停", Toast.LENGTH_LONG).show()
                onDismiss()
                return true
            }
            if (last.vodId.isNotBlank() && last.sourceKey.isNotBlank()) {
                SleepTts.speak(context, "继续陪睡${last.title}")
                onOpenItem(
                    VodItem(
                        id = last.vodId, name = last.title, pic = last.pic, note = "",
                        year = 0, type = "", area = "", sourceKey = last.sourceKey, tag = "",
                    ),
                )
                onDismiss()
                return true
            }
            AiSleepStore.clearArm()
        }
        val recent = recentItem ?: return false
        AiSleepStore.arm(recent.name)
        AiSleepStore.saveLastSleep(
            AiSleepStore.LastSleep(
                kind = SleepKind.Movie, title = recent.name,
                sourceKey = recent.sourceKey, vodId = recent.id, pic = recent.pic,
            ),
        )
        SleepTts.speak(context, "继续陪睡${recent.name}")
        onOpenItem(recent)
        onDismiss()
        return true
    }

    fun startSleep() {
        if (working) return
        // 说「继续陪睡/接着上次」直接续播，不重新挑片
        if (listOf("继续陪睡", "接着上次", "继续播", "接着播", "继续听").any { input.contains(it) }) {
            if (continueSleep()) return
            status = "没有没播完的陪睡，也没有最近观看，挑一部新的吧"
            return
        }
        val userText = input.ifBlank {
            when (effectiveKind) {
                SleepKind.Movie -> "推荐一部电影陪睡"
                SleepKind.Tv -> "推荐一部电视剧陪睡"
                SleepKind.Anime -> "推荐一部动漫陪睡"
                SleepKind.Audiobook -> "讲个睡前故事"
            }
        }
        working = true
        scope.launch {
            try {
                if (effectiveKind == SleepKind.Audiobook) {
                    status = "正在听书源里找故事专辑…"
                    val pick = sleepAudiobookPick(intent.keyword)
                    AiSleepStore.arm(pick.albumTitle)
                    AiSleepStore.saveLastSleep(
                        AiSleepStore.LastSleep(
                            kind = SleepKind.Audiobook, title = pick.albumTitle,
                            audioUrl = pick.url, episodeName = pick.episodeName, cover = pick.cover,
                        ),
                    )
                    AiSleepAudio.play(context, pick)
                    status = "《${pick.albumTitle}》${pick.episodeName}，后台陪睡，播完自动停"
                    SleepTts.speak(context, "为你找到听书${pick.albumTitle}，后台陪睡，播完自动停")
                    Toast.makeText(context, status, Toast.LENGTH_LONG).show()
                    onDismiss()
                } else {
                    status = "正在挑${intent.regionLabel}${effectiveKind.label}…"
                    val titles = sleepCandidateTitles(intent, userText, historyTitles, favoriteTitles)
                    var opened = false
                    for (title in titles) {
                        status = "挑了《$title》，正在站源里找…"
                        val item = runCatching { searchTitle(title) }.getOrNull()
                        if (item != null) {
                            AiSleepStore.arm(title)
                            AiSleepStore.saveLastSleep(
                                AiSleepStore.LastSleep(
                                    kind = effectiveKind, title = title,
                                    sourceKey = item.sourceKey, vodId = item.id, pic = item.pic,
                                ),
                            )
                            status = "《$title》后台陪睡，播完自动停"
                            SleepTts.speak(context, "为你找到${title}，后台陪睡，播完自动停")
                            onOpenItem(item)
                            opened = true
                            onDismiss()
                            break
                        }
                        status = "《$title》没找到源，换一部…"
                    }
                    if (!opened) {
                        AiSleepStore.clearArm()
                        status = "挑的几部都没找到可播的源，再点一次换一批"
                    }
                }
            } catch (e: Exception) {
                AiSleepStore.clearArm()
                status = "陪睡没起来：${e.message ?: "未知错误"}"
            } finally {
                working = false
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("AI陪睡") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                TabRow(selectedTabIndex = tab) {
                    Tab(
                        selected = tab == 0,
                        onClick = { tab = 0; forcedKind = null },
                        text = { Text("影视陪睡") },
                    )
                    Tab(
                        selected = tab == 1,
                        onClick = { tab = 1; forcedKind = SleepKind.Audiobook },
                        text = { Text("听书陪睡") },
                    )
                }
                if (tab == 0) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(SleepKind.Movie, SleepKind.Tv, SleepKind.Anime).forEach { kind ->
                            FilterChip(
                                selected = effectiveKind == kind,
                                onClick = { forcedKind = kind },
                                label = { Text(kind.label) },
                            )
                        }
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    OutlinedTextField(
                        value = input,
                        onValueChange = { text ->
                            input = text
                            // 打字也自动识别模式切页签（手动切过就不抢）
                            if (forcedKind == null && text.isNotBlank()) {
                                tab = if (parseSleepIntent(text).kind == SleepKind.Audiobook) 1 else 0
                            }
                        },
                        placeholder = {
                            Text(
                                if (tab == 1) "比如：讲个睡前故事"
                                else "比如：推荐一部电影陪睡",
                            )
                        },
                        singleLine = false,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = { onMic() }) {
                        Icon(
                            if (listening) Icons.Rounded.Stop else Icons.Rounded.Mic,
                            contentDescription = if (listening) "停止识别" else "语音识别",
                        )
                    }
                }
                // 播前识别结果，可纠正：点上面页签/类型改
                Text(
                    "识别：${if (effectiveKind == SleepKind.Audiobook) "听书" else "影视"} · " +
                        "${effectiveKind.label} · ${intent.regionLabel}" +
                        if (intent.domestic) "（你明说了国产）" else "（默认国外，明说国产才推国产）",
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("推荐一部电影陪睡", "推荐一部美剧陪睡", "推荐一部日漫陪睡", "讲个睡前故事")
                        .forEach { sample ->
                            AssistChip(
                                onClick = {
                                    input = sample
                                    forcedKind = null
                                    tab = if (parseSleepIntent(sample).kind == SleepKind.Audiobook) 1 else 0
                                },
                                label = { Text(sample.removePrefix("推荐一部").removeSuffix("陪睡")) },
                                shape = RoundedCornerShape(16.dp),
                            )
                        }
                }
                if (working) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        CircularProgressIndicator(Modifier.padding(2.dp))
                        Text(status.ifBlank { "正在准备…" })
                    }
                } else if (status.isNotBlank()) {
                    Text(status)
                }
                val lastSleep = remember { AiSleepStore.lastSleep() }
                val continueLabel = when {
                    lastSleep != null -> "继续陪睡《${lastSleep.title}》"
                    recentItem != null -> "继续陪睡《${recentItem.name}》（最近观看）"
                    else -> null
                }
                if (continueLabel != null) {
                    Button(
                        onClick = { if (!continueSleep()) status = "续播没起来，挑一部新的吧" },
                        enabled = !working,
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(continueLabel) }
                }
                Text("自动开听视频和后台播放，退桌面锁屏继续听，播完自动停不连播。")
            }
        },
        confirmButton = {
            Button(onClick = { startSleep() }, enabled = !working) { Text("开始陪睡") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

/**
 * 听书陪睡播放器：保留单实例（照音乐/听书保活），后台播放服务接管通知栏，
 * 播完停由 PlayerSession 陪睡钩子收口，不连播下一集。
 */
object AiSleepAudio {
    @Volatile
    private var session: PlayerSession? = null

    fun play(context: android.content.Context, pick: SleepAudioPick, startPositionMs: Long = 0L) {
        val app = context.applicationContext
        val player = session ?: PlayerSession(app).also { session = it }
        player.updateBackgroundPlayback(true)
        BackgroundPlaybackService.enable(app, player, {}, {})
        player.play(
            PlayRequest(
                title = "${pick.albumTitle} · ${pick.episodeName}",
                url = pick.url,
                headers = mapOf("Referer" to "https://www.kuwo.cn/"),
                audioOnly = true,
                startPositionMs = startPositionMs,
            ).apply { poster = pick.cover },
        )
    }

    fun stop(context: android.content.Context) {
        val player = session ?: return
        player.pause()
        BackgroundPlaybackService.disable(context.applicationContext, player)
        AiSleepStore.finished()
    }
}
