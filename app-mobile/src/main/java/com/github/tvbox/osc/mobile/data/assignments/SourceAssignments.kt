package com.github.tvbox.osc.mobile.data.assignments

import com.github.tvbox.osc.api.ApiConfig
import com.github.tvbox.osc.bean.SourceBean
import com.github.tvbox.osc.mobile.node.NodeJsApiStore
import com.github.tvbox.osc.util.HawkConfig
import com.orhanobut.hawk.Hawk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONObject

/**
 * 漫画/音乐/小说/听书源归类（照短剧源归类 ShortDramaRepository 的归类写法）：
 * 自动识别只读展示，其余源勾选手动加入；按当前接口 scope 持久化到 Hawk，
 * 重启还在，重置手动清掉手动归类。只对当前接口生效。
 */
enum class AssignmentKind(
    val label: String,
    val storagePrefix: String,
    val tags: Set<String>,
    val nameMark: String,
    val pendingKey: String,
    val pluginPageId: String,
) {
    COMIC("漫画", "comic", setOf("漫画", "comic", "manga"), "[漫]",
        "gdcomic_pending", "gdcomic.page"),
    MUSIC("音乐", "music", setOf("音乐", "music", "audio"), "[音]",
        "gdmusic_pending", "gdmusic.page"),
    NOVEL("小说", "novel", setOf("小说", "novel", "book"), "[书]",
        "gdnovel_pending", "gdnovel.page"),
    AUDIO("听书", "audiobook", setOf("听书", "audiobook", "tingshu"), "[听]",
        "gdting_pending", "gdting.page"),
}

object SourceAssignments {
    private val _sourceRevision = MutableStateFlow(0)
    val sourceRevision = _sourceRevision.asStateFlow()

    private fun scope() = Hawk.get(HawkConfig.API_URL, "").trim().ifEmpty { "__default__" }
    private fun scoped(kind: AssignmentKind) =
        "${kind.storagePrefix}_assignments_${NodeJsApiStore.md5(scope())}"

    fun allSources(): List<SourceBean> = ApiConfig.get().sourceBeanList.filter { it.hide != 1 }

    fun isAutomatic(kind: AssignmentKind, source: SourceBean): Boolean =
        source.category.trim().lowercase() in kind.tags ||
            source.genre.trim().lowercase() in kind.tags ||
            source.name.contains(kind.nameMark)

    fun isManual(kind: AssignmentKind, source: SourceBean): Boolean =
        Hawk.get(scoped(kind), arrayListOf<String>()).contains(source.key)

    fun isAssigned(kind: AssignmentKind, source: SourceBean): Boolean =
        isAutomatic(kind, source) || isManual(kind, source)

    /** 详情拦截判定：sourceKey 对应源被归类为漫画/音乐/小说/听书时返回该 kind，否则 null。 */
    fun kindOf(sourceKey: String): AssignmentKind? {
        if (sourceKey.isEmpty()) return null
        val source = ApiConfig.get().getSource(sourceKey) ?: return null
        return AssignmentKind.values().firstOrNull { isAssigned(it, source) }
    }

    fun sources(kind: AssignmentKind): List<SourceBean> =
        allSources().filter { isAssigned(kind, it) }

    fun setManual(kind: AssignmentKind, source: SourceBean, enabled: Boolean) {
        if (isAutomatic(kind, source)) return
        val keys = Hawk.get(scoped(kind), arrayListOf<String>()).toMutableSet()
        if (enabled) keys.add(source.key) else keys.remove(source.key)
        Hawk.put(scoped(kind), ArrayList(keys.sorted()))
        _sourceRevision.update { it + 1 }
    }

    fun clearManual(kind: AssignmentKind) {
        Hawk.delete(scoped(kind))
        _sourceRevision.update { it + 1 }
    }

    /**
     * 归类源详情跳转：把待打开的条目写进 Hawk，插件打开时读走（读后清）。
     * GD漫画/GD音乐/GD小说/GD听书插件本地服务 /api/pending 消费同一 key。
     */
    fun putPending(kind: AssignmentKind, sourceKey: String, vodId: String, name: String, pic: String) {
        val json = JSONObject()
            .put("sourceKey", sourceKey).put("vodId", vodId)
            .put("name", name).put("pic", pic)
            .put("sourceName", ApiConfig.get().getSource(sourceKey)?.name ?: sourceKey)
            .put("at", System.currentTimeMillis())
        Hawk.put(kind.pendingKey, json.toString())
    }
}
