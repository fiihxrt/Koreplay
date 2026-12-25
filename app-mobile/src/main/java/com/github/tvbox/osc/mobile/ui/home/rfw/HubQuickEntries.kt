package com.github.tvbox.osc.mobile.ui.home.rfw

import com.orhanobut.hawk.Hawk

/**
 * 个人中枢抽屉「快捷入口」目录与自定义配置。
 *
 * 主题只负责画：data.home.quickEntries（已添加，按用户顺序）、
 * quickAvailablePages / quickAvailableActions（可添加，分「页面 / 快捷入口」两组）；
 * 增删、↑↓ 调序、长按拖动分别发 quickAdd / quickRemove / quickMove / quickReorder 事件，
 * 壳子在这里改顺序并落盘（Hawk），重启保留，改完 data 立即重算、抽屉四列重排不留空。
 *
 * 默认顺序 = 个人中枢抽屉版现在的 12 格；设置 / AI 配置 / 各真页面在可添加区，
 * 用户自己加。横版/竖版分段不属于瓷砖格，不受自定义影响。
 */
data class HubQuickEntry(
    val id: String,
    val label: String,
    /** MaterialIcons 码位（与 Flutter Icons 相同，主题 Icon 直接用） */
    val icon: Long,
    /** 可添加区的分组名：「页面」或「快捷入口」 */
    val group: String,
)

object HubQuickEntries {

    const val GROUP_PAGE = "页面"
    const val GROUP_ACTION = "快捷入口"

    /** 现有全部快捷入口（不含页面类；页面类由宿主按真实 tab 传入，见 [catalog]） */
    val ACTIONS: List<HubQuickEntry> = listOf(
        HubQuickEntry("favorite", "收藏", 0xe5fa, GROUP_ACTION),
        HubQuickEntry("history", "历史", 0xe314, GROUP_ACTION),
        HubQuickEntry("search", "搜索", 0xe567, GROUP_ACTION),
        HubQuickEntry("push", "推送播放", 0xe053, GROUP_ACTION),
        HubQuickEntry("api", "换接口", 0xe62f, GROUP_ACTION),
        HubQuickEntry("style", "样式", 0xf0d7, GROUP_ACTION),
        HubQuickEntry("refresh", "刷新", 0xe514, GROUP_ACTION),
        HubQuickEntry("aiToday", "今天看什么", 0xe0b7, GROUP_ACTION),
        HubQuickEntry("source", "站源", 0xe36d, GROUP_ACTION),
        HubQuickEntry("category", "全部分类", 0xf0d7, GROUP_ACTION),
        HubQuickEntry("color", "颜色", 0xef6b, GROUP_ACTION),
        HubQuickEntry("height", "高度调节", 0xe683, GROUP_ACTION),
        HubQuickEntry("aiConfig", "AI 配置", 0xe5c5, GROUP_ACTION),
    )

    /** 本体自带真页面；扩展插件 tab 由宿主追加（id 形如 page:ext:<tabId>） */
    val BUILTIN_PAGES: List<HubQuickEntry> = listOf(
        HubQuickEntry("page:home", "首页", 0xe4ce, GROUP_PAGE),
        HubQuickEntry("page:channel", "频道", 0xe387, GROUP_PAGE),
        HubQuickEntry("page:shortDrama", "短剧", 0xe40d, GROUP_PAGE),
        HubQuickEntry("settings", "设置", 0xe57f, GROUP_PAGE),
    )

    /** 默认 12 格，顺序与个人中枢抽屉版现状一致 */
    val DEFAULT_IDS: List<String> = listOf(
        "favorite", "history", "search", "push",
        "api", "style", "refresh", "aiToday",
        "source", "category", "color", "height",
    )

    /** 全部可添加目录：页面组在前（照参照图「页面 / 首页」在可添加区最上面），快捷入口组在后 */
    fun catalog(pageEntries: List<HubQuickEntry> = BUILTIN_PAGES): List<HubQuickEntry> =
        pageEntries + ACTIONS

    /**
     * 清洗存下来的顺序：去掉目录里已不存在的 id（插件卸载等）、去重，保留用户顺序。
     * 用户删光了就是空列表，不回填默认——只有从没存过才用 [DEFAULT_IDS]。
     */
    fun sanitize(ids: List<String>, catalog: List<HubQuickEntry>): List<String> {
        val known = catalog.mapTo(HashSet()) { it.id }
        return ids.filter { it in known }.distinct()
    }

    fun add(ids: List<String>, id: String, catalog: List<HubQuickEntry>): List<String> =
        if (id in ids || catalog.none { it.id == id }) sanitize(ids, catalog)
        else sanitize(ids, catalog) + id

    fun remove(ids: List<String>, id: String): List<String> = ids.filter { it != id }

    /** ↑↓ 微调：dir = -1 上移、+1 下移；到头不动 */
    fun move(ids: List<String>, id: String, dir: Int): List<String> {
        val from = ids.indexOf(id)
        if (from < 0 || dir == 0) return ids
        val to = (from + if (dir < 0) -1 else 1).coerceIn(0, ids.lastIndex)
        return reorder(ids, from, to)
    }

    /** 长按拖动落点：把 from 处的瓷砖挪到 to 处，其余依次补位 */
    fun reorder(ids: List<String>, from: Int, to: Int): List<String> {
        if (from !in ids.indices || to !in ids.indices || from == to) return ids
        val next = ids.toMutableList()
        next.add(to, next.removeAt(from))
        return next
    }

    /** 已添加条目（带下标与首尾标记，面板 ↑↓ 到头置灰用） */
    fun addedItems(ids: List<String>, catalog: List<HubQuickEntry>): List<Map<String, Any?>> {
        val byId = catalog.associateBy { it.id }
        val clean = sanitize(ids, catalog)
        return clean.mapIndexed { index, id ->
            val entry = byId.getValue(id)
            linkedMapOf(
                "index" to index.toLong(),
                "id" to entry.id,
                "label" to entry.label,
                "icon" to entry.icon,
                "group" to entry.group,
                "isFirst" to (index == 0),
                "isLast" to (index == clean.lastIndex),
            )
        }
    }

    /** 可添加条目：目录里还没加的，按组拆开给面板画「页面 / 快捷入口」两段 */
    fun availableItems(ids: List<String>, catalog: List<HubQuickEntry>, group: String): List<Map<String, Any?>> {
        val added = sanitize(ids, catalog).toSet()
        return catalog.filter { it.group == group && it.id !in added }.mapIndexed { index, entry ->
            linkedMapOf(
                "index" to index.toLong(),
                "id" to entry.id,
                "label" to entry.label,
                "icon" to entry.icon,
                "group" to entry.group,
                "isFirst" to false,
                "isLast" to false,
            )
        }
    }
}

/** 快捷入口顺序落盘：逗号分隔 id 串；没存过用默认 12 格，存了空串就是用户删光了 */
object HubQuickStore {
    private const val KEY = "hub_quick_entries_v1"
    private const val UNSET = "__unset__"

    fun load(catalog: List<HubQuickEntry>): List<String> {
        val raw = runCatching { Hawk.get<String>(KEY, UNSET) }.getOrNull()
        if (raw == null || raw == UNSET) return HubQuickEntries.sanitize(HubQuickEntries.DEFAULT_IDS, catalog)
        return HubQuickEntries.sanitize(raw.split(',').map { it.trim() }.filter { it.isNotEmpty() }, catalog)
    }

    fun save(ids: List<String>) {
        runCatching { Hawk.put(KEY, ids.joinToString(",")) }
    }
}
