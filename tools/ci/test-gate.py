#!/usr/bin/env python3
"""gate.py 自测: 合成小树逐项造违规证明能拦, 恢复证明能过."""
import base64
import gzip
import hashlib
import json
import zipfile
import os
import shutil
import subprocess
import sys
import tempfile

GATE = os.path.join(os.path.dirname(os.path.abspath(__file__)), "gate.py")
MOBILE = "app-mobile/src/main/java/com/github/tvbox/osc/mobile"


def write(root, rel, text):
    p = os.path.join(root, rel)
    os.makedirs(os.path.dirname(p), exist_ok=True)
    with open(p, "w") as f:
        f.write(text)


def run(root, *extra):
    r = subprocess.run([sys.executable, GATE, "--root", root, *extra],
                       capture_output=True, text=True)
    return r.returncode, r.stdout + r.stderr


def make_tree(root):
    versions = {"hostVersion": "1.0.68",
                "plugins": {"ui": {"versions": {"arm64-v8a": "1.0.75",
                                                "armeabi-v7a": "1.0.75"}}},
                "extensions": {"gdmusic": {"versions": {"arm64-v8a": "1.0.33",
                                                        "armeabi-v7a": "1.0.33"}}}}
    write(root, "tools/plugin-api/versions.json", json.dumps(versions))
    write(root, f"{MOBILE}/ui/Home.kt", "ui v1\n")
    write(root, f"{MOBILE}/extension/Bridge.kt", "host v1\n")
    write(root, f"{MOBILE}/ext/gdmusic/MusicScreen.kt",
          'private const val PLUGIN_CACHE_VERSION = "1.0.33"\n')
    write(root, f"{MOBILE}/ext/gdmusic/AmWebAssets.kt", "assets\n")
    write(root, f"{MOBILE}/plugins/market/MarketRepository.kt",
          'val bust = address + "?_t=" + System.currentTimeMillis()\n'
          '.header("Cache-Control", "no-cache")\n')
    write(root, ".github/workflows/build-gdriplay-release.yml",
          "if pid in ('ui', 'gdmusic', 'gdcomic', 'gdnovel', 'gdting', "
          "'gdshua', 'gdvpn'):\n")
    write(root, "app-mobile/build.gradle", "gradle\n")
    write(root, "tools/mobile-protection.gradle", "protection\n")
    # catalog + dist: 一个 ui 文件, 哈希名
    data = b"ui-plugin-bytes"
    sha = hashlib.sha256(data).hexdigest()
    name = f"ui-arm64-v8a-1.0.75-{sha[:12]}.koreplugin"
    os.makedirs(os.path.join(root, "plugins-dist"), exist_ok=True)
    open(os.path.join(root, "plugins-dist", name), "wb").write(data)
    catalog = {"entries": [{"id": "ui", "versions": [
        {"version": "1.0.75", "abi": "arm64-v8a",
         "url": "https://x/plugins-dist/" + name,
         "size": len(data), "sha256": sha, "minHostVersion": "1.0.68"}]}]}
    write(root, "plugins-dist/catalog.json", json.dumps(catalog))
    return catalog


def main():
    root = tempfile.mkdtemp(prefix="gate-test-")
    passed = failed = 0

    def check(label, cond, out=""):
        nonlocal passed, failed
        print(("PASS " if cond else "FAIL ") + label)
        if not cond:
            failed += 1
            print(out[-2000:])
        else:
            passed += 1

    try:
        catalog = make_tree(root)
        rc, out = run(root, "--update-baseline")
        check("生成基线", rc == 0, out)
        rc, out = run(root)
        check("干净树全过", rc == 0, out)

        # 1 改 ui 代码没升 ui 版
        write(root, f"{MOBILE}/ui/Home.kt", "ui v2 改了归类页签\n")
        rc, out = run(root)
        check("拦: 改 ui 没升版", rc != 0 and "ui scope" in out, out)
        # 升版后过
        v = json.load(open(os.path.join(root, "tools/plugin-api/versions.json")))
        v["plugins"]["ui"]["versions"] = {"arm64-v8a": "1.0.76",
                                          "armeabi-v7a": "1.0.76"}
        write(root, "tools/plugin-api/versions.json", json.dumps(v))
        rc, out = run(root)
        check("升 ui 版后过 (catalog 仍旧版 ui 不影响源码门禁)", rc == 0, out)
        # 恢复
        write(root, f"{MOBILE}/ui/Home.kt", "ui v1\n")
        v["plugins"]["ui"]["versions"] = {"arm64-v8a": "1.0.75",
                                          "armeabi-v7a": "1.0.75"}
        write(root, "tools/plugin-api/versions.json", json.dumps(v))

        # 2 改 host 代码没升 host 版
        write(root, f"{MOBILE}/extension/Bridge.kt", "host v2 新符号\n")
        rc, out = run(root)
        check("拦: 改 host 没升版", rc != 0 and "host scope" in out, out)
        write(root, f"{MOBILE}/extension/Bridge.kt", "host v1\n")

        # 3 缓存版本号没跟插件版
        write(root, f"{MOBILE}/ext/gdmusic/MusicScreen.kt",
              'private const val PLUGIN_CACHE_VERSION = "1.0.32"\n')
        rc, out = run(root)
        check("拦: 缓存版本号停旧版", rc != 0 and "cache-version" in out, out)
        write(root, f"{MOBILE}/ext/gdmusic/MusicScreen.kt",
              'private const val PLUGIN_CACHE_VERSION = "1.0.33"\n')

        # 4 catalog 文件字节被换 (size/sha 不符)
        name = os.listdir(os.path.join(root, "plugins-dist"))
        plugin = [n for n in name if n.endswith(".koreplugin")][0]
        open(os.path.join(root, "plugins-dist", plugin), "wb").write(b"tampered!")
        rc, out = run(root)
        check("拦: catalog 与文件 size/sha 不符", rc != 0 and "不符" in out, out)
        open(os.path.join(root, "plugins-dist", plugin), "wb").write(b"ui-plugin-bytes")

        # 5 同版不同字节 + scope 变了
        write(root, f"{MOBILE}/ui/Home.kt", "ui v2\n")
        data2 = b"ui-plugin-bytes-v2"
        sha2 = hashlib.sha256(data2).hexdigest()
        name2 = f"ui-arm64-v8a-1.0.75-{sha2[:12]}.koreplugin"
        open(os.path.join(root, "plugins-dist", name2), "wb").write(data2)
        cat2 = json.loads(json.dumps(catalog))
        cat2["entries"][0]["versions"][0].update(
            url="https://x/plugins-dist/" + name2, size=len(data2), sha256=sha2)
        write(root, "plugins-dist/catalog.json", json.dumps(cat2))
        rc, out = run(root)
        check("拦: 同版不同字节重发", rc != 0 and "同版重发" in out, out)
        write(root, f"{MOBILE}/ui/Home.kt", "ui v1\n")
        write(root, "plugins-dist/catalog.json", json.dumps(catalog))
        os.remove(os.path.join(root, "plugins-dist", name2))

        # 6 minHost 没绑
        cat3 = json.loads(json.dumps(catalog))
        del cat3["entries"][0]["versions"][0]["minHostVersion"]
        write(root, "plugins-dist/catalog.json", json.dumps(cat3))
        rc, out = run(root)
        check("拦: minHostVersion 缺失", rc != 0 and "minHostVersion" in out, out)
        write(root, "plugins-dist/catalog.json", json.dumps(catalog))

        # 7 catalog 防缓存被删
        write(root, f"{MOBILE}/plugins/market/MarketRepository.kt", "plain fetch\n")
        rc, out = run(root)
        check("拦: catalog 防缓存缺失", rc != 0 and "防缓存缺失" in out, out)
        write(root, f"{MOBILE}/plugins/market/MarketRepository.kt",
              'val bust = address + "?_t=" + System.currentTimeMillis()\n'
              '.header("Cache-Control", "no-cache")\n')

        # 8 双 ABI 版本不一致 (新违规不在基线)
        v = json.load(open(os.path.join(root, "tools/plugin-api/versions.json")))
        v["plugins"]["ui"]["versions"]["armeabi-v7a"] = "1.0.74"
        write(root, "tools/plugin-api/versions.json", json.dumps(v))
        rc, out = run(root)
        check("拦: 双 ABI 版本不一致", rc != 0 and "abi-version-mismatch" in out, out)
        v["plugins"]["ui"]["versions"]["armeabi-v7a"] = "1.0.75"
        write(root, "tools/plugin-api/versions.json", json.dumps(v))

        # 9 契约: 插件引用本体缺失符号 + 0 插件空门禁
        shutil.copy(os.path.join(os.path.dirname(GATE),
                                 "check-plugin-contracts.py"),
                    os.path.join(root, "tools/ci/check-plugin-contracts.py"))

        def enc(symbols):
            return base64.b64encode(
                gzip.compress("\n".join(symbols).encode())).decode()

        apk = os.path.join(root, "host.apk")
        with zipfile.ZipFile(apk, "w") as z:
            z.writestr("assets/koreplay/protection.json", json.dumps(
                {"pluginSystem": {"exports": enc(["host.SymA"]),
                                  "resources": enc([]), "imports": {}}}))
        pdir = os.path.join(root, "built-plugins")
        os.makedirs(pdir)
        rc, out = run(root, "--apk", apk, "--plugins-dir", pdir)
        check("拦: 契约 0 插件空门禁", rc != 0 and "checked nothing" in out, out)
        with zipfile.ZipFile(os.path.join(pdir, "ui.koreplugin"), "w") as z:
            z.writestr("plugin.json", json.dumps(
                {"pluginId": "ui", "compatibility": {
                    "exports": enc([]), "resources": enc([]),
                    "imports": {"host": enc(["host.SymA", "host.Missing"])}}}))
        rc, out = run(root, "--apk", apk, "--plugins-dir", pdir)
        check("拦: 插件引用本体缺失符号",
              rc != 0 and "host.Missing" in out, out)
        with zipfile.ZipFile(os.path.join(pdir, "ui.koreplugin"), "w") as z:
            z.writestr("plugin.json", json.dumps(
                {"pluginId": "ui", "compatibility": {
                    "exports": enc([]), "resources": enc([]),
                    "imports": {"host": enc(["host.SymA"])}}}))
        rc, out = run(root, "--apk", apk, "--plugins-dir", pdir)
        check("契约符号齐后过", rc == 0, out)

        rc, out = run(root)
        check("全部恢复后全过", rc == 0, out)
    finally:
        shutil.rmtree(root, ignore_errors=True)
    print(f"\n自测 {passed} 过 / {failed} 败")
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
