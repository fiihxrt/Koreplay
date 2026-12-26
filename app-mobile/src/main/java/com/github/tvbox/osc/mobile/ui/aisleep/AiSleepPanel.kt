package com.github.tvbox.osc.mobile.ui.aisleep

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import coil3.compose.SubcomposeAsyncImage
import com.github.tvbox.osc.mobile.data.PlayRequest
import com.github.tvbox.osc.mobile.data.VodItem
import com.github.tvbox.osc.mobile.ui.image.rememberPicModel
import com.github.tvbox.osc.mobile.ui.player.BackgroundPlaybackService
import com.github.tvbox.osc.mobile.ui.player.PlayerSession
import kotlinx.coroutines.launch

/**
 * AI陪睡聊天面板（Kimura 2026-12-26 定：聊天式，不要白底表单大弹窗）：
 * 底部弹起圆角面板，顶部精灵头像+「AI陪睡」，对话气泡，挑到的片一张海报卡
 * （海报+片名+一句理由+「换一部」「就它」），底部输入框+麦克风，
 * 影视/听书两个小胶囊切换，继续陪睡入口保留，陪睡中醒目「停止陪睡」。
 * 逐步返回：先关键盘，再关面板。铺满底部无白条。
 */

private val SleepPurple = Color(0xFF5B4BC4)
private val SleepCobalt = Color(0xFF2456C8)

private sealed interface SleepMsg {
    data class User(val text: String) : SleepMsg
    data class Elf(val text: String) : SleepMsg
    data class Card(val pick: SleepPick) : SleepMsg
}

/** 挑到的一部：影视条目或听书一集，二选一 */
private data class SleepPick(
    val title: String,
    val reason: String,
    val pic: String,
    val item: VodItem? = null,
    val audio: SleepAudioPick? = null,
    val kind: SleepKind = SleepKind.Movie,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AiSleepPanel(
    historyTitles: List<String>,
    favoriteTitles: List<String>,
    /** 按片名搜源：指定站源只搜该源，没指定跨源；命中返回条目 */
    searchTitle: suspend (title: String, sourceName: String) -> VodItem?,
    /** 目录兜底：AI 挑的都搜不到时从站源分类目录挑真有的 */
    catalogPick: suspend (kindLabel: String, domestic: Boolean, sourceName: String) -> VodItem?,
    /** 打开条目详情并自动播放（陪睡钩子在 PlayerSession 起播时接管） */
    onOpenItem: (VodItem) -> Unit,
    /** 最近观看未看完的一部（继续陪睡其次续这个） */
    recentItem: VodItem? = null,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current
    var input by remember { mutableStateOf("") }
    var tab by remember { mutableStateOf(0) } // 0 影视 / 1 听书
    var forcedKind by remember { mutableStateOf<SleepKind?>(null) }
    var listening by remember { mutableStateOf(false) }
    var working by remember { mutableStateOf(false) }
    val messages = remember { mutableStateListOf<SleepMsg>() }
    val listState = rememberLazyListState()
    // 候选队列：换一部从这里接着找
    var pendingCandidates by remember { mutableStateOf<List<SleepCandidate>>(emptyList()) }
    var pendingIntent by remember { mutableStateOf<SleepIntent?>(null) }

    val playingTitle = AiSleepStore.playingTitle

    LaunchedEffect(Unit) {
        if (messages.isEmpty()) {
            messages += SleepMsg.Elf(
                if (playingTitle.isNotBlank()) "正在陪睡《$playingTitle》，想停点上面「停止陪睡」，也可以换一部。"
                else "今晚想听什么陪睡？电影、美剧、日漫都可以，说站源我就只在那个站源里找；想听故事切到听书。",
            )
        }
    }
    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) listState.animateScrollToItem(messages.size - 1)
    }

    // 逐步返回：键盘开着先关键盘，关了才关面板
    var keyboardVisible by remember { mutableStateOf(false) }
    BackHandler {
        if (keyboardVisible) {
            keyboard?.hide()
            keyboardVisible = false
        } else {
            onDismiss()
        }
    }

    val parsed = remember(input) { parseSleepIntent(input.ifBlank { "推荐一部电影陪睡" }) }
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

    fun elfSay(text: String) {
        messages += SleepMsg.Elf(text)
    }

    fun startListening() {
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            elfSay("这台手机没有可用的语音识别，可以打字。")
            return
        }
        runCatching { recognizer?.destroy() }
        val sr = SpeechRecognizer.createSpeechRecognizer(context)
        recognizer = sr
        sr.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) { listening = true }
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() { listening = false }
            override fun onError(error: Int) {
                listening = false
                elfSay(
                    when (error) {
                        SpeechRecognizer.ERROR_NO_MATCH -> "没听清，再说一次或打字。"
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "没听到声音，再试一次。"
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "麦克风权限没给，可以打字。"
                        else -> "语音识别失败（$error），可以打字。"
                    },
                )
            }
            override fun onResults(results: Bundle?) {
                listening = false
                val text = results
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull().orEmpty()
                if (text.isNotBlank()) {
                    input = text
                    val kind = parseSleepIntent(text).kind
                    tab = if (kind == SleepKind.Audiobook) 1 else 0
                    forcedKind = null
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
                elfSay("语音识别起不来，可以打字。")
            }
    }

    val micPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) startListening() else elfSay("麦克风权限没给，可以打字。")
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

    /** 停止陪睡：影视和听书都停，清状态，精灵退出睡觉态 */
    fun stopSleep() {
        AiSleepAudio.stop(context)
        BackgroundPlaybackService.stopActive(context)
        AiSleepStore.requestStop()
        elfSay("陪睡停了。想再听随时叫我。")
        Toast.makeText(context, "陪睡已停止", Toast.LENGTH_SHORT).show()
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

    /** 就它：起播（自动听视频+后台，播完停） */
    fun playPick(pick: SleepPick) {
        if (pick.audio != null) {
            AiSleepStore.arm(pick.audio.albumTitle)
            AiSleepStore.saveLastSleep(
                AiSleepStore.LastSleep(
                    kind = SleepKind.Audiobook, title = pick.audio.albumTitle,
                    audioUrl = pick.audio.url, episodeName = pick.audio.episodeName,
                    cover = pick.audio.cover,
                ),
            )
            AiSleepAudio.play(context, pick.audio)
            SleepTts.speak(context, "为你找到听书${pick.audio.albumTitle}，后台陪睡，播完自动停")
            Toast.makeText(context, "《${pick.audio.albumTitle}》后台陪睡，播完自动停", Toast.LENGTH_LONG).show()
            onDismiss()
            return
        }
        val item = pick.item ?: return
        AiSleepStore.arm(item.name)
        AiSleepStore.saveLastSleep(
            AiSleepStore.LastSleep(
                kind = pick.kind, title = item.name,
                sourceKey = item.sourceKey, vodId = item.id, pic = item.pic,
            ),
        )
        SleepTts.speak(context, "为你找到${item.name}，后台陪睡，播完自动停")
        onOpenItem(item)
        onDismiss()
    }

    /** 从候选队列接着找一部能播的，出海报卡；都搜不到走目录兜底 */
    suspend fun findNextPick() {
        val curIntent = pendingIntent ?: return
        while (pendingCandidates.isNotEmpty()) {
            val candidate = pendingCandidates.first()
            pendingCandidates = pendingCandidates.drop(1)
            elfSay(
                if (curIntent.sourceName.isNotBlank()) {
                    "挑了《${candidate.title}》，在「${curIntent.sourceName}」里找…"
                } else {
                    "挑了《${candidate.title}》，正在站源里找…"
                },
            )
            val item = runCatching { searchTitle(candidate.title, curIntent.sourceName) }.getOrNull()
            if (item != null) {
                messages += SleepMsg.Card(
                    SleepPick(
                        title = item.name, reason = candidate.reason,
                        pic = item.pic, item = item, kind = curIntent.kind,
                    ),
                )
                return
            }
            elfSay("《${candidate.title}》没找到源，换一部…")
        }
        // AI 挑的都搜不到：从站源目录里挑真有的，不让陪睡落空
        elfSay(
            if (curIntent.sourceName.isNotBlank()) {
                "挑的几部在「${curIntent.sourceName}」里都没有，我直接从它的${curIntent.regionLabel}${curIntent.kind.label}目录里给你挑一部真有的。"
            } else {
                "挑的几部都没找到源，我从你的鸭鸭${curIntent.regionLabel}${curIntent.kind.label}目录里挑一部真有的。"
            },
        )
        val item = runCatching {
            catalogPick(curIntent.kind.label, curIntent.domestic, curIntent.sourceName)
        }.getOrNull()
        if (item != null) {
            messages += SleepMsg.Card(
                SleepPick(
                    title = item.name,
                    reason = "从${if (curIntent.sourceName.isNotBlank()) curIntent.sourceName else "我的鸭鸭"}的${curIntent.regionLabel}${curIntent.kind.label}里挑的，安静适合睡前听",
                    pic = item.pic, item = item, kind = curIntent.kind,
                ),
            )
        } else {
            elfSay("这次没挑到能播的，再发一次我换一批。")
        }
    }

    fun startSleep() {
        if (working) return
        val userText = input.trim()
        if (userText.isNotBlank()) messages += SleepMsg.User(userText)
        input = ""
        keyboard?.hide()
        keyboardVisible = false
        if (listOf("继续陪睡", "接着上次", "继续播", "接着播", "继续听").any { userText.contains(it) }) {
            if (!continueSleep()) elfSay("没有没播完的陪睡，也没有最近观看，挑一部新的吧。")
            return
        }
        if (listOf("停止陪睡", "停下", "别播了", "关掉").any { userText.contains(it) }) {
            stopSleep()
            return
        }
        val requestText = userText.ifBlank {
            when (effectiveKind) {
                SleepKind.Movie -> "推荐一部电影陪睡"
                SleepKind.Tv -> "推荐一部电视剧陪睡"
                SleepKind.Anime -> "推荐一部动漫陪睡"
                SleepKind.Audiobook -> "讲个睡前故事"
            }
        }
        val curIntent = parseSleepIntent(requestText).copy(kind = effectiveKind)
        working = true
        scope.launch {
            try {
                if (effectiveKind == SleepKind.Audiobook) {
                    elfSay("正在听书源里找故事专辑…")
                    val pick = sleepAudiobookPick(curIntent.keyword)
                    messages += SleepMsg.Card(
                        SleepPick(
                            title = pick.albumTitle,
                            reason = "${pick.episodeName} · 真人声音，播完一集自动停",
                            pic = pick.cover, audio = pick, kind = SleepKind.Audiobook,
                        ),
                    )
                } else {
                    elfSay(
                        "好，挑${curIntent.regionLabel}${effectiveKind.label}" +
                            (if (curIntent.sourceName.isNotBlank()) "，只在「${curIntent.sourceName}」里找" else "") +
                            "，安静治愈的…",
                    )
                    pendingCandidates = sleepCandidates(
                        curIntent, requestText, historyTitles, favoriteTitles,
                    )
                    pendingIntent = curIntent
                    findNextPick()
                }
            } catch (e: Exception) {
                elfSay("陪睡没起来：${e.message ?: "未知错误"}，再试一次。")
            } finally {
                working = false
            }
        }
    }

    fun changePick() {
        if (working) return
        messages += SleepMsg.User("换一部")
        working = true
        scope.launch {
            try {
                if (pendingIntent?.kind == SleepKind.Audiobook || effectiveKind == SleepKind.Audiobook) {
                    elfSay("换一本听书…")
                    val pick = sleepAudiobookPick(intent.keyword.ifBlank { "睡前故事" })
                    messages += SleepMsg.Card(
                        SleepPick(
                            title = pick.albumTitle,
                            reason = "${pick.episodeName} · 真人声音，播完一集自动停",
                            pic = pick.cover, audio = pick, kind = SleepKind.Audiobook,
                        ),
                    )
                } else {
                    findNextPick()
                }
            } catch (e: Exception) {
                elfSay("换一部没换成：${e.message ?: "未知错误"}")
            } finally {
                working = false
            }
        }
    }

    val scheme = MaterialTheme.colorScheme
    // 横屏面板大小不变（撑满全高），对话区 weight 滚动让位，输入框保底不压扁；竖屏保持原样
    val landscape = LocalConfiguration.current.orientation ==
        android.content.res.Configuration.ORIENTATION_LANDSCAPE
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = scheme.surface,
        dragHandle = null,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .then(if (landscape) Modifier.fillMaxHeight() else Modifier)
                .imePadding()
                .navigationBarsPadding(),
        ) {
            // 顶部：精灵头像 + AI陪睡 + 停止陪睡（播放中醒目）+ 关闭
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(SleepPurple.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center,
                ) {
                    AiSleepElfAvatar(Modifier.size(44.dp))
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text("AI陪睡", fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    Text(
                        if (playingTitle.isNotBlank()) "陪睡中《$playingTitle》· 播完自动停"
                        else "影视默认国外源 · 听书真人声音",
                        fontSize = 12.sp,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (playingTitle.isNotBlank()) {
                    Button(
                        onClick = { stopSleep() },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFD64545)),
                        shape = RoundedCornerShape(18.dp),
                    ) {
                        Icon(Icons.Rounded.Stop, contentDescription = null, Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("停止陪睡", fontSize = 13.sp)
                    }
                    Spacer(Modifier.width(4.dp))
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, contentDescription = "关闭")
                }
            }

            // 影视 / 听书小胶囊 + 继续陪睡
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                listOf(0 to "影视陪睡", 1 to "听书陪睡").forEach { (index, label) ->
                    val selected = tab == index
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(16.dp))
                            .background(if (selected) SleepPurple else scheme.surfaceVariant)
                            .clickable {
                                tab = index
                                forcedKind = if (index == 1) SleepKind.Audiobook else null
                            }
                            .padding(horizontal = 14.dp, vertical = 7.dp),
                    ) {
                        Text(
                            label,
                            fontSize = 13.sp,
                            color = if (selected) Color.White else scheme.onSurfaceVariant,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                val lastSleep = remember(playingTitle) { AiSleepStore.lastSleep() }
                if (lastSleep != null || recentItem != null) {
                    Text(
                        "继续陪睡",
                        fontSize = 13.sp,
                        color = SleepCobalt,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(16.dp))
                            .clickable {
                                if (!continueSleep()) elfSay("续播没起来，挑一部新的吧。")
                            }
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                    )
                }
            }

            // 对话气泡 + 海报卡
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (landscape) Modifier.weight(1f)
                        else Modifier.heightIn(min = 220.dp, max = 430.dp),
                    )
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(messages) { msg ->
                    when (msg) {
                        is SleepMsg.User -> Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                        ) {
                            Box(
                                Modifier
                                    .clip(
                                        RoundedCornerShape(
                                            topStart = 16.dp, topEnd = 16.dp,
                                            bottomStart = 16.dp, bottomEnd = 4.dp,
                                        ),
                                    )
                                    .background(SleepCobalt)
                                    .padding(horizontal = 12.dp, vertical = 9.dp),
                            ) {
                                Text(msg.text, color = Color.White, fontSize = 14.sp)
                            }
                        }
                        is SleepMsg.Elf -> Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.Start,
                            verticalAlignment = Alignment.Top,
                        ) {
                            Box(
                                Modifier
                                    .size(30.dp)
                                    .clip(CircleShape)
                                    .background(SleepPurple.copy(alpha = 0.14f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                AiSleepElfAvatar(Modifier.size(27.dp))
                            }
                            Spacer(Modifier.width(8.dp))
                            Box(
                                Modifier
                                    .clip(
                                        RoundedCornerShape(
                                            topStart = 4.dp, topEnd = 16.dp,
                                            bottomStart = 16.dp, bottomEnd = 16.dp,
                                        ),
                                    )
                                    .background(scheme.surfaceVariant)
                                    .padding(horizontal = 12.dp, vertical = 9.dp),
                            ) {
                                Text(msg.text, fontSize = 14.sp, color = scheme.onSurface)
                            }
                        }
                        is SleepMsg.Card -> SleepPickCard(
                            pick = msg.pick,
                            working = working,
                            onChange = { changePick() },
                            onPlay = { playPick(msg.pick) },
                        )
                    }
                }
                if (working) {
                    item {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = SleepPurple)
                            Spacer(Modifier.width(8.dp))
                            Text("正在挑…", fontSize = 13.sp, color = scheme.onSurfaceVariant)
                        }
                    }
                }
            }

            // 底部输入框 + 麦克风 + 发送
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                TextField(
                    value = input,
                    onValueChange = { text ->
                        input = text
                        keyboardVisible = true
                        if (forcedKind == null && text.isNotBlank()) {
                            tab = if (parseSleepIntent(text).kind == SleepKind.Audiobook) 1 else 0
                        }
                    },
                    placeholder = {
                        Text(
                            if (tab == 1) "比如：讲个睡前故事"
                            else "比如：推荐一部动漫 站源我的鸭鸭",
                            fontSize = 13.sp,
                        )
                    },
                    singleLine = false,
                    maxLines = 3,
                    shape = RoundedCornerShape(22.dp),
                    colors = TextFieldDefaults.colors(
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                        disabledIndicatorColor = Color.Transparent,
                    ),
                    modifier = Modifier.weight(1f).heightIn(min = 52.dp),
                )
                IconButton(
                    onClick = { onMic() },
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(if (listening) Color(0xFFD64545) else SleepPurple.copy(alpha = 0.14f)),
                ) {
                    Icon(
                        if (listening) Icons.Rounded.Stop else Icons.Rounded.Mic,
                        contentDescription = if (listening) "停止识别" else "语音识别",
                        tint = if (listening) Color.White else SleepPurple,
                    )
                }
                IconButton(
                    onClick = { startSleep() },
                    enabled = !working,
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(if (working) scheme.surfaceVariant else SleepCobalt),
                ) {
                    Icon(
                        Icons.AutoMirrored.Rounded.Send,
                        contentDescription = "发送",
                        tint = Color.White,
                    )
                }
            }
            Text(
                "自动开听视频和后台播放，退桌面锁屏继续听，播完自动停不连播。",
                fontSize = 11.sp,
                color = scheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 10.dp),
            )
        }
    }
}

/** 海报卡：海报+片名+一句理由+「换一部」「就它」；海报拿不到精灵图占位不空白 */
@Composable
private fun SleepPickCard(
    pick: SleepPick,
    working: Boolean,
    onChange: () -> Unit,
    onPlay: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = scheme.surfaceVariant.copy(alpha = 0.55f),
        modifier = Modifier.fillMaxWidth().padding(start = 38.dp),
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.Top) {
            Box(
                Modifier
                    .size(width = 76.dp, height = 104.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(SleepPurple.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                if (pick.pic.isNotBlank()) {
                    SubcomposeAsyncImage(
                        model = rememberPicModel(pick.pic),
                        contentDescription = pick.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.matchParentSize(),
                        loading = { AiSleepElfAvatar(Modifier.size(56.dp)) },
                        error = { AiSleepElfAvatar(Modifier.size(56.dp)) },
                    )
                } else {
                    AiSleepElfAvatar(Modifier.size(56.dp))
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    pick.title,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    pick.reason,
                    fontSize = 13.sp,
                    color = scheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = onChange,
                        enabled = !working,
                        shape = RoundedCornerShape(16.dp),
                    ) { Text("换一部", fontSize = 13.sp) }
                    Button(
                        onClick = onPlay,
                        enabled = !working,
                        colors = ButtonDefaults.buttonColors(containerColor = SleepPurple),
                        shape = RoundedCornerShape(16.dp),
                    ) { Text("就它", fontSize = 13.sp) }
                }
            }
        }
    }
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
        AiSleepStore.registerStopper { stop(context) }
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
        player.updateBackgroundPlayback(false)
        BackgroundPlaybackService.disable(context.applicationContext, player)
        AiSleepStore.finished()
    }
}
