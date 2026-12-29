package com.github.tvbox.osc.mobile.data.assignments

import com.github.tvbox.osc.api.ApiConfig
import com.github.tvbox.osc.bean.SourceBean
import com.github.tvbox.osc.mobile.data.shortdrama.ShortDramaRepository
import com.github.tvbox.osc.mobile.node.NodeJsApiStore
import com.github.tvbox.osc.util.HawkConfig
import com.orhanobut.hawk.Hawk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONObject

/**
 * 特殊源归类（短剧/小说/漫画/听书/音乐）：自动归类只认站源名前缀，
 * 旧的 category/genre 声明与「名称任意位置含标记」规则一律作废。
 *
 * 前缀表（Kimura 定版）：[短]短剧、[说]小说、[画]漫画、[听]/[书]听书。
 * 音乐归类页签保留五类（2026-12-29 Kimura 更正归类留着），[音] 源点条目直达 GD音乐。
 * 注意 [书] 是听书不是小说（喜马拉雅类），小说只认 [说]。
 *
 * 无任何前缀的源才可手动勾选加入某一类；有前缀的源只归它前缀那一类，
 * 不出现在其它类的手动列表里，旧版本误存的手动记录也不再生效（见 isAssigned）。
 * 手动记录按当前接口 scope 持久化到 Hawk，重启还在，重置手动清掉手动归类。
 *
 * 短剧手动记录与 ShortDramaRepository 共用同一 Hawk key：
 * SHORT 的 storagePrefix 取 "short_drama"，scoped() 拼出的
 * "short_drama_assignments_<md5(scope)>" 与 ShortDramaRepository.scoped("assignments")
 * 完全一致，旧手动数据原样兼容；写入统一委托 ShortDramaRepository，
 * 保证原生短剧页监听的 sourceRevision 同步刷新。
 */
enum class AssignmentKind(
    val label: String,
    val storagePrefix: String,
    /** 站源名前缀（名称 trim 后 startsWith 才算），一类可有多个前缀 */
    val prefixes: Set<String>,
    val pendingKey: String,
    val pluginPageId: String,
) {
    COMIC("漫画", "comic", setOf("[画]"),
        "gdcomic_pending", "gdcomic.page"),
    NOVEL("小说", "novel", setOf("[说]"),
        "gdnovel_pending", "gdnovel.page"),
    AUDIO("听书", "audiobook", setOf("[听]", "[书]"),
        "gdting_pending", "gdting.page"),
    SHORT("短剧", "short_drama", setOf("[短]"),
        "gdshua_pending", "gdshua.page"),
    MUSIC("音乐", "music", setOf("[音]"),
        "gdmusic_pending", "gdmusic.page"),
    ;

    /** 说明文案用：如听书显示「[听] / [书]」 */
    val prefixLabel: String get() = prefixes.joinToString(" / ")
}

object SourceAssignments {
    private val _sourceRevision = MutableStateFlow(0)
    val sourceRevision = _sourceRevision.asStateFlow()

    private fun scope() = Hawk.get(HawkConfig.API_URL, "").trim().ifEmpty { "__default__" }
    private fun scoped(kind: AssignmentKind) =
        "${kind.storagePrefix}_assignments_${NodeJsApiStore.md5(scope())}"

    fun allSources(): List<SourceBean> = ApiConfig.get().sourceBeanList.filter { it.hide != 1 }

    /** 自动归类只认站源名前缀：名称 trim 后以该类任一前缀开头。名称中间含标记不算。 */
    fun isAutomatic(kind: AssignmentKind, source: SourceBean): Boolean {
        val name = source.name.trim()
        return kind.prefixes.any { name.startsWith(it) }
    }

    /** 该源前缀命中的类别；无任何前缀返回 null（只有这类源可手动选择）。 */
    fun automaticKind(source: SourceBean): AssignmentKind? =
        AssignmentKind.values().firstOrNull { isAutomatic(it, source) }

    fun hasAnyPrefix(source: SourceBean): Boolean =
        automaticKind(source) != null || source.name.trim().startsWith("[音]")

    /** [音] 音乐源：不进归类页签，点条目直达 GD音乐（见 MobileRoot）。 */
    fun isMusicSource(sourceKey: String): Boolean {
        if (sourceKey.isEmpty()) return false
        val source = ApiConfig.get().getSource(sourceKey) ?: return false
        return source.name.trim().startsWith("[音]")
    }

    fun putMusicPending(sourceKey: String, vodId: String, name: String, pic: String) {
        val json = JSONObject()
            .put("sourceKey", sourceKey).put("vodId", vodId)
            .put("name", name).put("pic", pic)
            .put("sourceName", ApiConfig.get().getSource(sourceKey)?.name ?: sourceKey)
            .put("at", System.currentTimeMillis())
        Hawk.put("gdmusic_pending", json.toString())
    }

    fun isManual(kind: AssignmentKind, source: SourceBean): Boolean =
        if (kind == AssignmentKind.SHORT) ShortDramaRepository.isManual(source)
        else Hawk.get(scoped(kind), arrayListOf<String>()).contains(source.key)

    /**
     * 是否归入该类：前缀命中该类，或（无任何前缀且手动勾选）。
     * 有前缀的源即使旧版本在其它类存了手动记录，也不算归入其它类。
     */
    fun isAssigned(kind: AssignmentKind, source: SourceBean): Boolean =
        isAutomatic(kind, source) || (!hasAnyPrefix(source) && isManual(kind, source))

    /**
     * 详情拦截判定：sourceKey 对应源被归类为短剧/漫画/小说/听书时返回该 kind，否则 null。
     *
     * 四类都拦截：GD刷刷（gdshua.page）已接 pending 消费
     * （ext/gdshua /api/pending 读 Hawk gdshua_pending，JSON 同 putPending），
     * 点 [短]/手动短剧源条目写 pending 后跳 GD刷刷直达该剧；
     * 原生短剧页（Tab.ShortDrama）自己的详情链不经 openVodDetail，不受影响。
     * 插件没装时 MobileRoot 不拦截、走原影视详情。
     */
    fun kindOf(sourceKey: String): AssignmentKind? {
        if (sourceKey.isEmpty()) return null
        val source = ApiConfig.get().getSource(sourceKey) ?: return null
        return AssignmentKind.values()
            .firstOrNull { isAssigned(it, source) }
    }

    fun sources(kind: AssignmentKind): List<SourceBean> =
        if (kind == AssignmentKind.SHORT) ShortDramaRepository.sources()
        else allSources().filter { isAssigned(kind, it) }

    /**
     * 手动加入/移出。只有无任何前缀的源可手动加入；有前缀源拒绝加入任何类
     * （含它自己那类，自动归类已覆盖）。移出不拒绝，方便清掉旧版本误存记录。
     */
    fun setManual(kind: AssignmentKind, source: SourceBean, enabled: Boolean) {
        if (enabled && hasAnyPrefix(source)) return
        if (kind == AssignmentKind.SHORT) {
            ShortDramaRepository.setManual(source, enabled)
            _sourceRevision.update { it + 1 }
            return
        }
        val keys = Hawk.get(scoped(kind), arrayListOf<String>()).toMutableSet()
        if (enabled) keys.add(source.key) else keys.remove(source.key)
        Hawk.put(scoped(kind), ArrayList(keys.sorted()))
        _sourceRevision.update { it + 1 }
    }

    fun clearManual(kind: AssignmentKind) {
        if (kind == AssignmentKind.SHORT) {
            ShortDramaRepository.clearManual()
        } else {
            Hawk.delete(scoped(kind))
        }
        _sourceRevision.update { it + 1 }
    }

    /**
     * 归类源详情跳转：把待打开的条目写进 Hawk，插件打开时读走（读后清）。
     * GD刷刷/GD漫画/GD小说/GD听书插件消费同一 key（本地服务 /api/pending 或 Hawk 直读）。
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
