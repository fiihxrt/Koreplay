package com.github.tvbox.osc.mobile.data

/**
* 真三排（网盘 / 线路 / 画质）的壳子侧分组：不改猫包协议，
* 只把播放源名（vod_play_from 的 flag）按网盘变体前缀归组。
* 第一排选网盘组，第二排选组内原子线路，第三排仍是原画质行数据。
*
* 例：夸克免登-2、夸克免登-3 → 组「夸克免登」；夸克(免登)-2 同组；
* 夸克无限、夸克、光鸭无限、光鸭 → 各自成组；无网盘特征的线路归「其他」组，不丢线路。
*/
internal data class PanSourceGroup(
val name: String,
/** 组内原子线路在 sources 里的原始下标，顺序与源一致 */
val sourceIndices: List<Int>,
/** true = 推荐聚合搜的站源组（第一排标题「站源」）；false = 网盘组（标题「网盘」） */
val aggregate: Boolean = false,
)

/** 前缀 → 组名；长前缀在前，夸克免登/百度无限/UC免登与普通版分开成组 */
private val PAN_PREFIXES: List<Pair<String, String>> = listOf(
// 变体必须各自成组 (第一排网盘): 缺夸克无限/光鸭无限时它们落进
// 夸克/光鸭组, 第二排剥前缀同名重复 (Kimura 2026-12-30 三排错位)。
"夸克免登" to "夸克免登",
"夸克无限" to "夸克无限",
"百度无限" to "百度无限",
"百度免登" to "百度免登",
"UC免登" to "UC免登",
"UC无限" to "UC无限",
"光鸭无限" to "光鸭无限",
"光鸭免登" to "光鸭免登",
"天翼无限" to "天翼无限",
"天翼免登" to "天翼免登",
"移动无限" to "移动无限",
"移动免登" to "移动免登",
"阿里无限" to "阿里无限",
"阿里免登" to "阿里免登",
"115无限" to "115无限",
"115免登" to "115免登",
"123无限" to "123无限",
"123免登" to "123免登",
"迅雷无限" to "迅雷无限",
"迅雷免登" to "迅雷免登",
"中国移动云盘" to "移动",
"移动云盘" to "移动",
"天翼云盘" to "天翼",
"阿里云盘" to "阿里",
"阿里云" to "阿里",
"迅雷云盘" to "迅雷",
"UC网盘" to "UC",
"115网盘" to "115",
"123云盘" to "123",
"123网盘" to "123",
"PIKPAK" to "PikPak",
"夸克" to "夸克",
"百度" to "百度",
"光鸭" to "光鸭",
"天翼" to "天翼",
"阿里" to "阿里",
"移动" to "移动",
"迅雷" to "迅雷",
"UC" to "UC",
"115" to "115",
"123" to "123",
)

/**
* 前缀后允许直接跟的后缀词：夸克网盘、光鸭云磁、115秒传、百度VIP 等仍算该网盘；
* 百度百科、移动端这类跟其它汉字的名字不算，避免误伤普通线路名。
*/
private val PAN_SUFFIXES = listOf(
"免登", "无限", "云盘", "网盘", "云磁", "秒传", "云播", "影视",
"极速", "高清", "超清", "蓝光", "专线", "备用", "默认", "正片", "线路", "官方", "分享", "云", "盘",
)

/** 识别一条线路名的网盘组名，无网盘特征返回 null */
internal fun panGroupName(flag: String): String? {
// 夸克(免登)-2 / 【百度】无限 / UC 免登 → 去括号空格后按前缀认，含 -2 复合后缀
val normalized = flag.trim()
.filterNot { it.isWhitespace() || it in "()（）[]《》"}
.uppercase()
if (normalized.isEmpty()) return null
for ((prefix, group) in PAN_PREFIXES) {
if (!normalized.startsWith(prefix)) continue
val rest = normalized.removePrefix(prefix)
if (rest.isEmpty()) return group
val first = rest.first()
if (first.isDigit() || first in "-_·.：:丨|/\\~～+＋") return group
if (first in 'A'..'Z') return group // 百度VIP、夸克4K 已由数字分支覆盖
if (PAN_SUFFIXES.any { rest.startsWith(it)}) return group
// 前缀命中但后缀是无关汉字（如百度百科）：不是网盘线，不再试更短前缀
return null
}
return null
}

/**
* 按网盘变体分组；不适合三排时返回 null，调用方保持原两排不回归：
* 单条变体·纯名也分组出两排；带网盘特征不足 2 条的混合线（如单条夸克 + 一条官方线）不分组。
* 分组时无网盘特征的线路归「其他」组，组序按各组首条线路的出现顺序。
*/
internal fun panSourceGroups(sources: List<PlaySource>): List<PanSourceGroup>? {
// 推荐聚合搜四排：第一排站源、第二排网盘、第三排线路、第四排画质。
// 单站源也出站源+线路两排，与聚合形态一致；无站源名的线路归「其他」不丢。
if (sources.any { it.siteName.isNotBlank() }) {
val grouped = LinkedHashMap<String, MutableList<Int>>()
sources.forEachIndexed { index, source ->
grouped.getOrPut(source.siteName.ifBlank { "其他" }) { mutableListOf() } += index
}
return grouped.map { (name, indices) -> PanSourceGroup(name, indices, aggregate = true) }
}
// 单变体单线路（夸克·正片）也出网盘+线路两排，不折叠成播放源一条
// （Kimura 2026-12-25 真机《末路兼职》）；非网盘单线保持原显示。
if (sources.size == 1) {
val flag = sources[0].flag.trim()
val group = panGroupName(flag)
val dot = flag.indexOf('·')
if (group != null && dot > 0 && flag.substring(dot + 1).trim().isNotEmpty()) {
return listOf(PanSourceGroup(group, listOf(0)))
}
return null
}
if (sources.isEmpty()) return null
val names = sources.map { panGroupName(it.flag)}
if (names.count { it!= null} < 2) return null
val grouped = LinkedHashMap<String, MutableList<Int>>()
names.forEachIndexed { index, name ->
grouped.getOrPut(name?: "其他") { mutableListOf()} += index
}
return grouped.map { (name, indices) -> PanSourceGroup(name, indices)}
}

/** 聚合四排第二排：选中站源内按原线路网盘变体分组（夸克(免登)/百度(无限)/百度分开）；
 * 非网盘线路归「其他」，第三排显示原线路名，不丢线路。 */
internal fun aggregatePanGroups(sources: List<PlaySource>, indices: List<Int>): List<PanSourceGroup> {
val grouped = LinkedHashMap<String, MutableList<Int>>()
indices.forEach { index ->
val source = sources[index]
val name = panGroupName(source.origFlag.ifBlank { source.flag }) ?: "其他"
grouped.getOrPut(name) { mutableListOf() } += index
}
return grouped.map { (name, list) -> PanSourceGroup(name, list) }
}

/** 当前线路所在组下标；sourceIndex 越界时回第一组 */
internal fun panGroupIndex(groups: List<PanSourceGroup>, sourceIndex: Int): Int =
groups.indexOfFirst { sourceIndex in it.sourceIndices}.takeIf { it >= 0}?: 0

/**
 * 第二排线路纯名：flag「变体·纯名」只显示纯名（夸克无限·正片2 → 正片2，
 * 百度无限·4K → 4K）；旧 flag 无纯名时派生（夸克(无限)-2 → 正片2，
 * 夸克免登 → 正片，光鸭云磁 → 云磁）。非网盘线原样返回。
 * 第一排已显示网盘组，第二排再带变体名是重复（Kimura 2026-12-25 真机）。
 */
/** 聚合线路第三排显示纯名：原线路「变体·纯名」剥变体（第二排已显示网盘），
 * 旧 flag 派生纯名（夸克(免登)→正片）；非网盘原样。普通线路同理。 */
internal fun panLineLabel(source: PlaySource): String =
if (source.siteName.isNotBlank()) panLineLabel(source.origFlag.ifBlank { source.flag }) else panLineLabel(source.flag)

internal fun panLineLabel(flag: String): String {
val t = flag.trim()
if (t.isEmpty()) return t
if (panGroupName(t) == null) return t
val dot = t.indexOf('·')
if (dot > 0) {
val pure = t.substring(dot + 1).trim()
if (pure.isNotEmpty()) return pure
}
val normalized = t.filterNot { it.isWhitespace() || it in "()（）[]《》" }.uppercase()
for ((prefix, _) in PAN_PREFIXES) {
if (!normalized.startsWith(prefix)) continue
var rest = normalized.removePrefix(prefix)
for (suffix in listOf("免登", "无限")) {
if (rest.startsWith(suffix)) { rest = rest.removePrefix(suffix); break }
}
if (rest.isEmpty()) return "正片"
val num = Regex("^-([0-9]+)$").matchEntire(rest)
if (num != null) return "正片" + num.groupValues[1]
val restPure = rest.trimStart('-', '_', '·', '.', '：', ':', '丨', '|', '/', '\\', '~', '～', '+', '＋')
return when (restPure) {
"", "云盘", "网盘", "分享", "云", "盘" -> "正片"
"TO123" -> "秒传123"
else -> restPure
}
}
return t
}
