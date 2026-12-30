#!/usr/bin/env python3
"""GDriplay 发布门禁 (Kimura 2026-12-29 令, 学 CatTV/Ds 门禁思路自写).

推市场前逐项跑, 任一 FAIL 退出非 0, CI 里门禁不过不发布.
每道门禁对应一次真实事故, 不是口头清单:

1. version-bump  改了某组件 scope 代码却没升它的版本 -> FAIL.
   (归类页签在 ui 插件里、改了 ui 没升 ui 版, 手机吃旧 ui;
    汇璟白边修复在 ui 里 ui 停 1.0.4 没发到手机.)
   scope 划分照 tools/mobile-protection.gradle 的 classCapability:
   ext/<id> -> 扩展插件; ui/(除 theme)+data/+BuiltinMobileUiPlugin -> ui;
   extension/+vpm/+gdvpn/+plugins/(除 Builtin)+ui/theme/+security/
   +bootstrap+入口 Activity -> host; node/ -> node; 其余 mobile/ -> ui.
   res/ 与 build 脚本同时进 host 与 ui scope (改资源两边都受影响).
   与 gate-baseline.json (上次发布时的版本+scope 哈希) 比对:
   scope 变了且版本没变 = FAIL; 版本降级 = FAIL;
   scope 变了且版本升了 = PASS 并提醒发布后更新基线.
2. cache-version  带 HTML 资产 (*Assets.kt) 的扩展插件必须有
   PLUGIN_CACHE_VERSION 且等于插件版本, 或明确 LOAD_NO_CACHE.
   (漫画定位/预加载写了没生效: WebView 缓存版本号停在旧版吃旧 HTML.)
3. contract  插件引用本体缺失符号: 有构建产物时调
   check-plugin-contracts.py (递归扫、0 文件 FAIL、android_asset
   引用真在包里、对上一代已发布本体也过检). 无产物时明说 SKIP.
   (ui 1.0.16 引用被 R8 裁掉的本体成员真机拒装.)
4. catalog  catalog 每条 size/sha256 与将发布文件逐一对上;
   文件名必须带内容哈希 (不可变 URL). (市场安装校验失败:
   catalog 与 CDN 文件字节对不上.)
5. same-version-bytes  与基线已发布 catalog 比: 同 id+abi+版本
   字节变了且 scope 也变了 = FAIL (改了代码同版重发, 手机看不到
   更新); scope 没变纯重构建字节变 = WARN (不可变哈希名保护).
6. minhost  ui 与 GD 扩展在 catalog 里必须带 minHostVersion 且
   等于当前 hostVersion; 工作流绑定名单必须覆盖全部 GD 扩展.
   (插件引用新本体符号 minHost 没绑, 旧本体装了崩.)
7. catalog-nocache  市场拉 catalog 必须带时间戳防缓存参数且
   请求带 Cache-Control: no-cache. (市场只有 1.0.61: raw CDN
   缓存 max-age=300 没防缓存头.)
8. versions-consistency  versions.json 双 ABI 版本一致; ext/ 目录
   与 versions.json extensions 对得上 (已知存量进基线只减不增).
9. landscape  推荐页三块 (盲盒/心情/新剧速递) 必须有横屏适配分支,
   竖屏照定版不变 (Kimura 2026-12-30 令横屏适配加门控).
10. mood-marquee  心情原生定版数值 (固定宽/75-85秒/触摸暂停/Coil Referer
   flex:0 0 auto/75-85秒慢滚/触摸暂停) 必须原样在 HTML 里.
   (2026-12-30 真机: 原生 Row 没写等价, 右边治愈/下饭被屏幕宽
   挤成窄条, 横屏门控只查分支存在漏检; 改整块 WebView 搬定版.)

基线只减不增 (CatTV 思路): gate-baseline.json 的 knownViolations
记录现存违规, 命中只 WARN; 不在基线里的新违规一律 FAIL.
发布成功后 CI 跑 --update-baseline 把基线推进到本次发布状态,
否则下次同版改代码会漏检.

用法:
  gate.py [--root .] [--catalog plugins-dist/catalog.json --dist plugins-dist]
          [--apk app.apk --plugins-dir dir --previous-host prev.apk]
          [--online-catalog] [--update-baseline]
"""
import argparse
import hashlib
import json
import os
import re
import subprocess
import sys
import urllib.request

MOBILE = "app-mobile/src/main/java/com/github/tvbox/osc/mobile"
BASELINE = "tools/ci/gate-baseline.json"
GD_EXTS = ("gdmusic", "gdcomic", "gdnovel", "gdting", "gdshua")  # gdvpn 2026-12-30 市场下架

results = []  # (gate, status, detail) status: PASS/FAIL/WARN/SKIP


def report(gate, status, detail):
    results.append((gate, status, detail))
    print(f"[{status}] {gate}: {detail}")


def ver_tuple(v):
    return tuple(int(x) for x in str(v).split("."))


def scope_of(rel):
    """rel 相对仓库根, 返回组件 id 或 None. 照 classCapability."""
    if rel.startswith("app-mobile/src/main/res/"):
        return ("host", "ui")
    if rel in ("app-mobile/build.gradle", "tools/mobile-protection.gradle"):
        return ("host", "ui")
    if not rel.startswith(MOBILE + "/"):
        return ()
    p = rel[len(MOBILE) + 1:]
    m = re.match(r"ext/([a-z][a-z0-9]*)/", p)
    if m:
        return (m.group(1),)
    if p.startswith("plugins/BuiltinMobileUiPlugin"):
        return ("ui",)
    if p.startswith(("plugins/", "extension/", "vpm/", "gdvpn/",
                     "ui/theme/", "security/", "bootstrap/")):
        return ("host",)
    if p.startswith(("MainActivity", "MobileApp", "OAuthCallbackActivity")):
        return ("host",)
    if p.startswith("node/"):
        base = os.path.basename(p)
        if base.startswith(("NodeJsApi", "NodeUiEvents", "NodeSpiderRegistry",
                            "NodeConfigNavigation")):
            return ("ui",)
        return ("node",)
    return ("ui",)  # ui/ data/ cache/ tmdb/ 等默认进 ui (classCapability)


def scope_hashes(root):
    hashes = {}
    counts = {}
    for base in (MOBILE, "app-mobile/src/main/res"):
        for dirpath, dirs, files in os.walk(os.path.join(root, base)):
            # 目录遍历顺序必须确定: 不排序时哈希随文件系统顺序变,
            # 同一棵树在 CI 两次运行会算出不同 scopeHash 误报没升版.
            dirs[:] = sorted(d for d in dirs if d != "__pycache__")
            for name in sorted(files):
                full = os.path.join(dirpath, name)
                rel = os.path.relpath(full, root).replace(os.sep, "/")
                # ChangelogData.kt 由 syncChangelog 构建时按 git log 生成,
                # 每次构建都变; 进 scope 哈希会让 ui 每次都误报改代码没升版.
                if rel.endswith("/ui/settings/ChangelogData.kt"):
                    continue
                data = open(full, "rb").read()
                for comp in scope_of(rel):
                    h = hashes.setdefault(comp, hashlib.sha256())
                    h.update(rel.encode())
                    h.update(b"\0")
                    h.update(hashlib.sha256(data).digest())
                    counts[comp] = counts.get(comp, 0) + 1
    for rel in ("app-mobile/build.gradle", "tools/mobile-protection.gradle"):
        full = os.path.join(root, rel)
        if os.path.isfile(full):
            data = open(full, "rb").read()
            for comp in scope_of(rel):
                h = hashes.setdefault(comp, hashlib.sha256())
                h.update(rel.encode())
                h.update(b"\0")
                h.update(hashlib.sha256(data).digest())
                counts[comp] = counts.get(comp, 0) + 1
    return {c: (h.hexdigest(), counts[c]) for c, h in hashes.items()}


def component_versions(root):
    v = json.load(open(os.path.join(root, "tools/plugin-api/versions.json")))
    comps = {"host": v["hostVersion"]}
    for pid, info in v.get("plugins", {}).items():
        comps[pid] = next(iter(info["versions"].values()))
    for pid, info in v.get("extensions", {}).items():
        comps[pid] = next(iter(info["versions"].values()))
    return v, comps


def load_baseline(root):
    path = os.path.join(root, BASELINE)
    if not os.path.isfile(path):
        return None
    return json.load(open(path))


def check_version_bump(root, comps, hashes, baseline):
    if baseline is None:
        report("version-bump", "FAIL",
               f"基线 {BASELINE} 不存在, 门禁查不了改代码没升版; 先跑 --update-baseline")
        return
    fails = warns = 0
    for comp, version in sorted(comps.items()):
        base = baseline.get("components", {}).get(comp)
        if base is None:
            continue  # runtime 插件等无源码 scope 的组件不在此门禁
        cur_hash, n = hashes.get(comp, ("", 0))
        if ver_tuple(version) < ver_tuple(base["version"]):
            report("version-bump", "FAIL",
                   f"{comp} 版本降级 {base['version']} -> {version}")
            fails += 1
        elif cur_hash != base["scopeHash"] and version == base["version"]:
            report("version-bump", "FAIL",
                   f"{comp} scope 代码变了 (基线 {base['files']} 文件 -> 现 {n} 文件) "
                   f"但版本仍 {version} 没升版")
            fails += 1
        elif cur_hash != base["scopeHash"]:
            report("version-bump", "PASS",
                   f"{comp} scope 变了且版本 {base['version']} -> {version} "
                   f"(发布后须 --update-baseline 推进基线)")
        elif version != base["version"]:
            report("version-bump", "WARN",
                   f"{comp} scope 没变但版本 {base['version']} -> {version} "
                   f"(退回升版形态, 确认是故意的)")
            warns += 1
    if not fails:
        report("version-bump", "PASS",
               f"全部组件改代码必升版 (warn {warns})")


def check_cache_version(root, versions):
    ext_root = os.path.join(root, MOBILE, "ext")
    fails = 0
    checked = []
    if os.path.isdir(ext_root):
        for pid in sorted(os.listdir(ext_root)):
            pdir = os.path.join(ext_root, pid)
            if not os.path.isdir(pdir):
                continue
            files = [f for f in os.listdir(pdir) if f.endswith(".kt")]
            has_assets = any(f.endswith("Assets.kt") for f in files)
            if not has_assets:
                continue
            text = ""
            for f in files:
                text += open(os.path.join(pdir, f), encoding="utf-8",
                             errors="replace").read()
            want = None
            info = versions.get("extensions", {}).get(pid)
            if info:
                want = next(iter(info["versions"].values()))
            m = re.search(r'PLUGIN_CACHE_VERSION\s*=\s*"([^"]+)"', text)
            if m and want and m.group(1) == want:
                checked.append(f"{pid}={m.group(1)}")
            elif "LOAD_NO_CACHE" in text:
                checked.append(f"{pid}=LOAD_NO_CACHE")
            else:
                report("cache-version", "FAIL",
                       f"{pid} 有 HTML 资产但缓存版本号 "
                       f"{m.group(1) if m else '缺失'} != 插件版本 {want}")
                fails += 1
    if not fails:
        report("cache-version", "PASS", " ".join(checked) or "无 HTML 扩展")


def check_versions_consistency(root, versions, baseline):
    known = set((baseline or {}).get("knownViolations", []))
    problems = []
    for section in ("plugins", "extensions"):
        for pid, info in versions.get(section, {}).items():
            vs = set(info["versions"].values())
            if len(vs) > 1:
                problems.append(f"abi-version-mismatch:{pid}:{sorted(vs)}")
    ext_root = os.path.join(root, MOBILE, "ext")
    ext_dirs = set(os.listdir(ext_root)) if os.path.isdir(ext_root) else set()
    for pid in sorted(ext_dirs - set(versions.get("extensions", {}))):
        problems.append(f"ext-not-in-versions:{pid}")
    for pid in sorted(set(versions.get("extensions", {})) - ext_dirs):
        problems.append(f"versions-ext-no-dir:{pid}")
    new = [p for p in problems if p not in known]
    old = [p for p in problems if p in known]
    for p in old:
        report("versions-consistency", "WARN", f"存量违规 (基线内, 只减不增): {p}")
    for p in new:
        report("versions-consistency", "FAIL", f"新违规: {p}")
    if not new:
        report("versions-consistency", "PASS",
               f"双 ABI 一致, ext 目录与 versions 对齐 (存量 {len(old)})")


def check_catalog_nocache(root):
    path = os.path.join(root, MOBILE, "plugins/market/MarketRepository.kt")
    if not os.path.isfile(path):
        report("catalog-nocache", "FAIL", "MarketRepository.kt 不存在, 查不了防缓存")
        return
    text = open(path, encoding="utf-8", errors="replace").read()
    has_bust = "_t=" in text and "currentTimeMillis" in text
    has_header = '"Cache-Control", "no-cache"' in text
    if has_bust and has_header:
        report("catalog-nocache", "PASS", "catalog 拉取带 _t 时间戳 + Cache-Control: no-cache")
    else:
        report("catalog-nocache", "FAIL",
               f"catalog 防缓存缺失: 时间戳={has_bust} no-cache 头={has_header}")


def check_minhost_workflow(root):
    wf = os.path.join(root, ".github/workflows/build-gdriplay-release.yml")
    if not os.path.isfile(wf):
        report("minhost", "FAIL", "release workflow 不存在")
        return
    text = open(wf, encoding="utf-8", errors="replace").read()
    m = re.search(r"if pid in \(([^)]*)\)", text)
    bound = set(re.findall(r"'([a-z]+)'", m.group(1))) if m else set()
    need = {"ui"} | set(GD_EXTS)
    missing = need - bound
    if missing:
        report("minhost", "FAIL", f"工作流 minHost 绑定名单缺: {sorted(missing)}")
    else:
        report("minhost", "PASS", f"ui+GD 扩展 minHost 绑定名单齐 ({sorted(bound)})")


def check_catalog(root, catalog, dist, baseline, comps, hashes, host_version):
    entries = catalog.get("entries", [])
    if not entries:
        report("catalog", "FAIL", "catalog entries 为空, 门禁查了个寂寞")
        return
    fails = 0
    total = 0
    base_cat = (baseline or {}).get("catalog", {})
    for e in entries:
        for v in e.get("versions", []):
            total += 1
            name = v["url"].rsplit("/", 1)[-1]
            if v["sha256"][:12] not in name:
                report("catalog", "FAIL",
                       f"{e['id']} {v['version']} 文件名 {name} 不带内容哈希, "
                       f"同 URL 字节可被静默替换")
                fails += 1
            if dist:
                p = os.path.join(dist, name)
                if not os.path.isfile(p):
                    report("catalog", "FAIL", f"{e['id']} {v['version']} 文件缺失 {name}")
                    fails += 1
                else:
                    data = open(p, "rb").read()
                    if len(data) != v["size"] or \
                            hashlib.sha256(data).hexdigest() != v["sha256"]:
                        report("catalog", "FAIL",
                               f"{e['id']} {v['version']} size/sha256 与文件不符 {name}")
                        fails += 1
            # minHost: ui/GD 扩展必须绑当前本体
            if e["id"] == "ui" or e["id"] in GD_EXTS:
                if v.get("minHostVersion") != host_version:
                    report("minhost", "FAIL",
                           f"{e['id']} {v['version']} minHostVersion="
                           f"{v.get('minHostVersion')} != 当前本体 {host_version}")
                    fails += 1
            # 同版不同字节
            key = f"{e['id']}/{v.get('abi', '')}"
            base = base_cat.get(key)
            if base and base["version"] == v["version"] and \
                    base["sha256"] != v["sha256"]:
                comp_base = (baseline or {}).get("components", {}).get(e["id"])
                cur_hash = hashes.get(e["id"], ("", 0))[0]
                if comp_base and cur_hash != comp_base["scopeHash"]:
                    report("same-version-bytes", "FAIL",
                           f"{e['id']} {v['version']} scope 代码变了却同版重发"
                           f"不同字节, 手机看不到更新")
                    fails += 1
                else:
                    report("same-version-bytes", "WARN",
                           f"{e['id']} {v['version']} 纯重构建字节变 "
                           f"(scope 没变, 不可变哈希名保护)")
    if not fails:
        report("catalog", "PASS",
               f"{len(entries)} 条/{total} 文件 哈希名+minHost 全对"
               + ("+本地 size/sha256 全对" if dist else " (未给 --dist, 未验本地文件)"))


def check_contract(root, args, host_version):
    if not (args.apk and args.plugins_dir):
        report("contract", "SKIP",
               "无构建产物参数 (--apk/--plugins-dir), 本地源码门禁不查契约; "
               "CI 构建后必跑 check-plugin-contracts.py")
        return
    cmd = [sys.executable, os.path.join(root, "tools/ci/check-plugin-contracts.py"),
           args.apk, args.plugins_dir,
           "--host-version", host_version,
           "--source-dir", os.path.join(root, "app-mobile/src/main/java")]
    if args.previous_host:
        cmd += ["--previous-host", args.previous_host]
    if args.previous_host_version:
        cmd += ["--previous-host-version", args.previous_host_version]
    print("+", " ".join(cmd))
    rc = subprocess.run(cmd).returncode
    report("contract", "PASS" if rc == 0 else "FAIL",
           f"check-plugin-contracts.py 退出码 {rc}")


def build_baseline(root, comps, hashes, catalog, known):
    components = {}
    for comp, version in sorted(comps.items()):
        if comp in hashes:
            components[comp] = {"version": version,
                                "scopeHash": hashes[comp][0],
                                "files": hashes[comp][1]}
    cat = {}
    if catalog:
        for e in catalog.get("entries", []):
            for v in e.get("versions", []):
                cat[f"{e['id']}/{v.get('abi', '')}"] = {
                    "version": v["version"], "sha256": v["sha256"],
                    "size": v["size"]}
    return {"note": "上次发布状态基线; 发布成功后 CI 自动推进, 勿手改掩盖违规",
            "components": components, "catalog": cat,
            "knownViolations": sorted(known)}


def fetch_online_catalog():
    url = ("https://raw.githubusercontent.com/fiihxrt/Koreplay/main/"
           "plugins-dist/catalog.json")
    req = urllib.request.Request(url, headers={"Cache-Control": "no-cache"})
    return json.load(urllib.request.urlopen(req, timeout=60))


def check_landscape(root):
    """推荐页三块横屏适配: 三个 Section 都必须读 landscape 并有横屏分支."""
    rel = f"{MOBILE}/ext/zhuiju/recommend/ui/RecommendExtras.kt"
    path = os.path.join(root, rel)
    if not os.path.isfile(path):
        screen = os.path.join(root, f"{MOBILE}/ext/zhuiju/recommend/ui/RecommendScreen.kt")
        if os.path.isfile(screen):
            report("landscape", "FAIL", "RecommendExtras.kt 缺失, 推荐页三块不在")
        else:
            report("landscape", "SKIP", "无推荐页源码 (测试夹具树)")
        return
    text = open(path, encoding="utf-8").read()
    problems = []
    for section in ("BlindBoxSection", "MoodSection", "NewDramaSection"):
        m = re.search(rf"fun {section}\b(.*?)(?=\n@Composable|\nprivate fun|\ninternal fun|\Z)",
                      text, re.S)
        body = m.group(1) if m else ""
        if "landscape" not in body:
            problems.append(f"{section} 无横屏分支")
    # WebView 高度防抖 (2026-12-30 真机横屏抖动): 必须量元素实高回报,
    # 禁 body.scrollHeight (随视口高变, 回报改高再触发回报=循环);
    # 横竖切换必须 setLand 切 class 重算一次, 不能只在 factory 烘一次.
    for fname, label in (("RecommendBlindWeb.kt", "盲盒"),):
        fp = os.path.join(root, f"{MOBILE}/ext/zhuiju/recommend/ui/{fname}")
        if not os.path.isfile(fp):
            problems.append(f"{label} WebView 文件缺失")
            continue
        ft = open(fp, encoding="utf-8").read()
        if "document.body.scrollHeight" in ft:
            problems.append(f"{label} 高度用 body.scrollHeight 会循环抖动")
        if "offsetHeight" not in ft or "setLand" not in ft:
            problems.append(f"{label} 缺元素实高回报/setLand 横竖重算")
    blind_fp = os.path.join(root, f"{MOBILE}/ext/zhuiju/recommend/ui/RecommendBlindWeb.kt")
    if os.path.isfile(blind_fp):
        bt = open(blind_fp, encoding="utf-8").read()
        if "padding:30px 18px 16px" not in bt:
            problems.append("盲盒卡顶部留白缺失, 扇形海报会裁顶")
        # 豆瓣海报防盗链 (2026-12-31 真机紫块裂图): 必须拦截带 Referer, 禁 no-referrer
        if "shouldInterceptRequest" not in bt or "movie.douban.com" not in bt:
            problems.append("盲盒豆瓣海报缺 Referer 拦截, 会裂图紫块")
        if 'content="no-referrer"' in bt:
            problems.append("盲盒带 no-referrer, 豆瓣海报 418 裂图")
    vm_fp = os.path.join(root, f"{MOBILE}/ext/zhuiju/recommend/ui/RecommendViewModel.kt")
    if os.path.isfile(vm_fp) and "(it.tmdbId ?: 0) > 0" not in open(vm_fp, encoding="utf-8").read():
        problems.append("盲盒池未过滤 TMDB 条目, 就看它合成详情白屏")
    if problems:
        report("landscape", "FAIL", "; ".join(problems))
    else:
        report("landscape", "PASS", "三块横屏分支齐; WebView 元素实高回报+setLand 重算不抖; 盲盒顶部留白")


def check_mood_marquee(root):
    """心情原生: 标签固定宽不收缩/75-85秒慢滚/触摸暂停/Coil海报Referer 数值必须在."""
    rel = f"{MOBILE}/ext/zhuiju/recommend/ui/RecommendExtras.kt"
    path = os.path.join(root, rel)
    if not os.path.isfile(path):
        screen = os.path.join(root, f"{MOBILE}/ext/zhuiju/recommend/ui/RecommendScreen.kt")
        if os.path.isfile(screen):
            report("mood-marquee", "FAIL", "RecommendExtras.kt 缺失, 心情原生块不在")
        else:
            report("mood-marquee", "SKIP", "无推荐页源码 (测试夹具树)")
        return
    text = open(path, encoding="utf-8").read()
    need = ["75000L", "85000L", "wrapContentWidth(unbounded = true)",
            "height(42.dp)", "RoundedCornerShape(13.dp)", "resumeAt",
            "rememberPicModelFade"]
    problems = [f"缺原生心情数值 {n}" for n in need if n not in text]
    if "MoodWeb(" in text:
        problems.append("心情仍走 WebView (豆瓣海报无 Referer 会裂图)")
    if problems:
        report("mood-marquee", "FAIL", "; ".join(problems))
    else:
        report("mood-marquee", "PASS", "心情原生标签固定宽/75-85秒慢滚/触摸暂停/Coil海报Referer齐")


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--root", default=".")
    ap.add_argument("--catalog")
    ap.add_argument("--dist")
    ap.add_argument("--online-catalog", action="store_true",
                    help="真下载线上 catalog 逐文件验 size/sha256")
    ap.add_argument("--apk")
    ap.add_argument("--plugins-dir")
    ap.add_argument("--previous-host")
    ap.add_argument("--previous-host-version")
    ap.add_argument("--source-only", action="store_true",
                    help="只跑源码门禁, 不自动加载仓库里旧 catalog (构建前用; "
                         "旧 catalog minHost 对新本体必误报, catalog 门禁在生成后跑)")
    ap.add_argument("--update-baseline", action="store_true",
                    help="把基线推进到当前树+catalog (发布成功后跑)")
    args = ap.parse_args()
    root = os.path.abspath(args.root)

    versions, comps = component_versions(root)
    hashes = scope_hashes(root)
    baseline = load_baseline(root)
    host_version = versions["hostVersion"]

    catalog = None
    dist = args.dist
    if args.catalog:
        catalog = json.load(open(args.catalog))
    elif not args.source_only and os.path.isfile(os.path.join(root, "plugins-dist/catalog.json")):
        catalog = json.load(open(os.path.join(root, "plugins-dist/catalog.json")))
        dist = dist or os.path.join(root, "plugins-dist")

    if args.update_baseline:
        known = set((baseline or {}).get("knownViolations", []))
        # 存量违规以当前实测为准重算, 只保留仍存在的 (只减不增靠 review)
        new_base = build_baseline(root, comps, hashes, catalog, known)
        os.makedirs(os.path.dirname(os.path.join(root, BASELINE)), exist_ok=True)
        with open(os.path.join(root, BASELINE), "w") as f:
            json.dump(new_base, f, ensure_ascii=False, indent=2)
            f.write("\n")
        print(f"基线已推进: {len(new_base['components'])} 组件, "
              f"catalog {len(new_base['catalog'])} 条, 存量违规 {sorted(known)}")
        return 0

    check_version_bump(root, comps, hashes, baseline)
    check_cache_version(root, versions)
    check_versions_consistency(root, versions, baseline)
    check_catalog_nocache(root)
    check_minhost_workflow(root)
    check_landscape(root)
    check_mood_marquee(root)
    if catalog is not None:
        check_catalog(root, catalog, dist, baseline, comps, hashes, host_version)
    else:
        report("catalog", "SKIP",
               "本地无 plugins-dist/catalog.json 且未给 --catalog; "
               "CI 生成 catalog 后必跑, 或加 --online-catalog 真下载验")
    if args.online_catalog:
        online = fetch_online_catalog()
        tmp = "/tmp/gate-online-dist"
        os.makedirs(tmp, exist_ok=True)
        ok = total = 0
        for e in online["entries"]:
            for v in e["versions"]:
                total += 1
                with urllib.request.urlopen(v["url"], timeout=300) as r:
                    data = r.read()
                good = len(data) == v["size"] and \
                    hashlib.sha256(data).hexdigest() == v["sha256"]
                ok += good
                if not good:
                    report("catalog-online", "FAIL",
                           f"{e['id']} {v['version']} 线上真下载 size/sha 不符")
        report("catalog-online", "PASS" if ok == total else "FAIL",
               f"线上 catalog 真下载 {ok}/{total}")
    check_contract(root, args, host_version)

    fails = [r for r in results if r[1] == "FAIL"]
    print(f"\n门禁汇总: PASS {sum(1 for r in results if r[1]=='PASS')} / "
          f"WARN {sum(1 for r in results if r[1]=='WARN')} / "
          f"SKIP {sum(1 for r in results if r[1]=='SKIP')} / FAIL {len(fails)}")
    return 1 if fails else 0


if __name__ == "__main__":
    sys.exit(main())
