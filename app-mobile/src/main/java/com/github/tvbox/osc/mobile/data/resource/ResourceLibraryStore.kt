package com.github.tvbox.osc.mobile.data.resource

import com.github.tvbox.osc.mobile.data.LocalScriptSourceStore
import com.github.tvbox.osc.mobile.node.NodeJsApiStore
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.orhanobut.hawk.Hawk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.MessageDigest

enum class ResourceSort(val label: String) {
    ADDED_ASC("加入时间 ↑"),
    ADDED_DESC("加入时间 ↓"),
    SERVERS_ASC("服务器集数 ↑"),
    SERVERS_DESC("服务器集数 ↓"),
    PLAYED_ASC("最后播放时间 ↑"),
    PLAYED_DESC("最后播放时间 ↓"),
    MANUAL("手动排序"),
}

data class ResourcePrefs(
    val hiddenIds: Set<String> = emptySet(),
    val groupOverrides: Map<String, String> = emptyMap(),
    val customGroups: List<String> = emptyList(),
    val hiddenGroups: Set<String> = emptySet(),
    val icons: Map<String, String> = emptyMap(),
    val myIcons: List<String> = emptyList(),
    val circularIcons: Boolean = true,
    val sort: ResourceSort = ResourceSort.MANUAL,
    val showPrivacy: Boolean = false,
    val hideTipDismissed: Boolean = false,
    val addedAt: Map<String, Long> = emptyMap(),
    val lastPlayedAt: Map<String, Long> = emptyMap(),
    /** api scope -> 已关闭站点 key；默认空集 = 管理站点全部开启 */
    val disabledSites: Map<String, Set<String>> = emptyMap(),
)

/**
 * 资源库用户态：隐藏、分组、图标、排序、管理站点开关。
 * 接口/直播本身仍存原有 ApiConfigViewModel / LiveConfigStore，这里不复制一份资源数据。
 */
object ResourceLibraryStore {
    private const val KEY = "resource_library_prefs_v1"
    private val gson = Gson()
    private val _prefs = MutableStateFlow(read())
    val prefs: StateFlow<ResourcePrefs> = _prefs.asStateFlow()

    private fun read(): ResourcePrefs {
        val raw = Hawk.get<String>(KEY, "")
        if (raw.isNullOrBlank()) return ResourcePrefs()
        val type = object : TypeToken<ResourcePrefs>() {}.type
        return runCatching { gson.fromJson<ResourcePrefs>(raw, type) }.getOrNull() ?: ResourcePrefs()
    }

    private fun update(block: (ResourcePrefs) -> ResourcePrefs) {
        val next = block(_prefs.value)
        _prefs.value = next
        Hawk.put(KEY, gson.toJson(next))
    }

    fun touchAdded(id: String) {
        if (id in _prefs.value.addedAt) return
        update { it.copy(addedAt = it.addedAt + (id to System.currentTimeMillis())) }
    }

    fun touchPlayed(id: String) {
        update {
            it.copy(
                addedAt = if (id in it.addedAt) it.addedAt else it.addedAt + (id to System.currentTimeMillis()),
                lastPlayedAt = it.lastPlayedAt + (id to System.currentTimeMillis()),
            )
        }
    }

    fun setHidden(id: String, hidden: Boolean) = update {
        it.copy(hiddenIds = if (hidden) it.hiddenIds + id else it.hiddenIds - id)
    }

    fun setHidden(ids: Collection<String>, hidden: Boolean) = update {
        it.copy(hiddenIds = if (hidden) it.hiddenIds + ids else it.hiddenIds - ids.toSet())
    }

    fun setGroup(id: String, group: String?) = update {
        it.copy(
            groupOverrides = if (group.isNullOrBlank()) it.groupOverrides - id
            else it.groupOverrides + (id to group),
        )
    }

    fun addGroup(name: String): Boolean {
        val clean = name.trim()
        if (clean.isBlank() || clean in listOf("全部", "TVBox", "CatVod")) return false
        if (clean in _prefs.value.customGroups) return false
        update { it.copy(customGroups = it.customGroups + clean) }
        return true
    }

    fun renameGroup(old: String, new: String): Boolean {
        val clean = new.trim()
        if (clean.isBlank() || clean in listOf("全部", "TVBox", "CatVod")) return false
        if (clean != old && clean in _prefs.value.customGroups) return false
        update {
            it.copy(
                customGroups = it.customGroups.map { group -> if (group == old) clean else group },
                groupOverrides = it.groupOverrides.mapValues { (_, group) -> if (group == old) clean else group },
                hiddenGroups = it.hiddenGroups.map { group -> if (group == old) clean else group }.toSet(),
            )
        }
        return true
    }

    /** 删除分组：组内资源恢复自动分类。 */
    fun deleteGroup(name: String) = update {
        it.copy(
            customGroups = it.customGroups - name,
            groupOverrides = it.groupOverrides.filterValues { group -> group != name },
            hiddenGroups = it.hiddenGroups - name,
        )
    }

    fun setGroupHidden(name: String, hidden: Boolean) = update {
        it.copy(hiddenGroups = if (hidden) it.hiddenGroups + name else it.hiddenGroups - name)
    }

    fun setIcon(id: String, icon: String?) = update {
        it.copy(icons = if (icon.isNullOrBlank()) it.icons - id else it.icons + (id to icon))
    }

    fun addMyIcon(icon: String) {
        val clean = icon.trim()
        if (clean.isBlank()) return
        update { it.copy(myIcons = (listOf(clean) + it.myIcons).distinct()) }
    }

    fun setCircularIcons(value: Boolean) = update { it.copy(circularIcons = value) }
    fun setSort(sort: ResourceSort) = update { it.copy(sort = sort) }
    fun setShowPrivacy(value: Boolean) = update { it.copy(showPrivacy = value) }
    fun setHideTipDismissed(value: Boolean) = update { it.copy(hideTipDismissed = value) }

    fun apiScope(apiUrl: String): String {
        val digest = MessageDigest.getInstance("MD5").digest(apiUrl.trim().toByteArray())
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun disabledSiteKeys(apiUrl: String): Set<String> =
        _prefs.value.disabledSites[apiScope(apiUrl)].orEmpty()

    fun setDisabledSiteKeys(apiUrl: String, keys: Set<String>) = update {
        val scope = apiScope(apiUrl)
        it.copy(
            disabledSites = if (keys.isEmpty()) it.disabledSites - scope
            else it.disabledSites + (scope to keys),
        )
    }

    fun forget(id: String) = update {
        it.copy(
            hiddenIds = it.hiddenIds - id,
            groupOverrides = it.groupOverrides - id,
            icons = it.icons - id,
            addedAt = it.addedAt - id,
            lastPlayedAt = it.lastPlayedAt - id,
        )
    }
}

/**
 * 自动分组：index.js.md5 结尾进 CatVod，api.json 结尾进 TVBox，带参数也识别；
 * 本地文件同规则。自定义站源聚合是 TVBox JSON，先判避免误归。
 */
fun resourceAutoGroup(url: String): String {
    val clean = url.trim()
    if (LocalScriptSourceStore.isAggregate(clean)) return "TVBox"
    if (NodeJsApiStore.isNodeUrl(clean)) return "CatVod"
    val path = clean.substringBefore('#').substringBefore('?').trimEnd('/').lowercase()
    return when {
        path.endsWith("index.js.md5") -> "CatVod"
        path.endsWith("api.json") -> "TVBox"
        else -> "TVBox"
    }
}

fun resourceGroupOf(id: String, url: String, prefs: ResourcePrefs): String =
    prefs.groupOverrides[id]?.takeIf { it.isNotBlank() } ?: resourceAutoGroup(url)
