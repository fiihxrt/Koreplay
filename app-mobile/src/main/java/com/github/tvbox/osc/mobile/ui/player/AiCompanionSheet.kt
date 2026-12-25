package com.github.tvbox.osc.mobile.ui.player

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.mobile.ui.home.HubAiStore
import com.github.tvbox.osc.mobile.ui.home.hubAiCompanionAsk
import kotlinx.coroutines.launch

private val CompanionQuickQuestions = listOf(
    "这集讲了什么（不要剧透后面）",
    "人物关系梳理一下",
    "前面剧情回顾一下",
    "这部剧讲的是什么",
)

/**
 * AI伴看面板：播放页「更多设置 → AI伴看」。
 * 只把片名、集数和问题发给大模型，防剧透在系统提示里锁死（见 hubAiCompanionAsk）。
 */
@Composable
internal fun AiCompanionSheetContent(session: PlayerSession) {
    // session.title 是「片名 · 集名」整串，和弹幕匹配同一拆法
    AiCompanionSheetContent(
        title = session.title.substringBefore(" · ").trim(),
        episode = session.title.substringAfter(" · ", "").trim(),
    )
}

/** 详情页图标排与播放页共用同一面板：只传片名/集数，防剧透同口径。 */
@Composable
internal fun AiCompanionSheetContent(title: String, episode: String = "") {
    val scope = rememberCoroutineScope()
    var question by remember(title, episode) { mutableStateOf("") }
    var answer by remember(title, episode) { mutableStateOf("") }
    var error by remember(title, episode) { mutableStateOf("") }
    var loading by remember(title, episode) { mutableStateOf(false) }

    fun ask(q: String) {
        val text = q.trim()
        if (text.isEmpty() || loading) return
        loading = true
        error = ""
        answer = ""
        scope.launch {
            runCatching { hubAiCompanionAsk(title, episode, text) }
                .onSuccess { answer = it }
                .onFailure { error = it.message ?: "请求失败" }
            loading = false
        }
    }

    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        when {
            !HubAiStore.configured -> Text(
                "AI 大模型还没配置。去设置 → 播放 → AI 大模型，填好服务商、接口地址、模型和密钥后就能用。",
                fontSize = 14.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            !HubAiStore.enabled -> Text(
                "AI 总开关关着。去设置 → 播放 → AI 大模型打开总开关。",
                fontSize = 14.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            !HubAiStore.companionEnabled -> Text(
                "AI伴看关着。去设置 → 播放 → AI 大模型打开「AI 伴看 · 防剧透」。",
                fontSize = 14.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            else -> {
                Text(
                    if (episode.isBlank()) "陪你看《$title》，只聊当前集及之前，不剧透后面。"
                    else "陪你看《$title》$episode，只聊当前集及之前，不剧透后面。",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CompanionQuickQuestions.forEach { q ->
                        PanelChip(q, selected = false) { question = q; ask(q) }
                    }
                }
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = question,
                        onValueChange = { question = it },
                        label = { Text("问AI伴看") },
                        placeholder = { Text("比如：这个角色是谁") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        enabled = !loading && question.isNotBlank(),
                        onClick = { ask(question) },
                    ) { Text("发送") }
                }
                when {
                    loading -> Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        CircularProgressIndicator()
                        Text("想想怎么说不剧透…", fontSize = 14.sp)
                    }
                    error.isNotEmpty() -> Text("回答失败：$error", fontSize = 14.sp)
                    answer.isNotEmpty() -> Column(
                        Modifier
                            .heightIn(max = 320.dp)
                            .verticalScroll(rememberScrollState()),
                    ) {
                        Text(answer, fontSize = 15.sp, lineHeight = 22.sp)
                    }
                }
            }
        }
    }
}
