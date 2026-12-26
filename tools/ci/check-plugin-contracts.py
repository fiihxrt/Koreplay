#!/usr/bin/env python3
"""Pre-publish contract self-test (Kimura rule).

Every plugin in this build must install against the host APK in the same
build: plugin imports.host must be a subset of host exports, host
imports.<plugin> a subset of plugin exports, plugin resources a subset of
host resources, and every plugin-to-plugin import a subset of the
provider's exports. Mirrors PluginCompatibility.check on device, including
its canonicalSymbol rule. A ui-only publish against an older host fails
here when new ui code references host members the old host's R8 stripped.

Same-build checking alone is not enough (2026-12-26 ui 1.0.34 incident):
the build always rebuilds the host from the same tree, so a new ui
reference (Icons.Rounded.MenuBook) is present in the freshly built host
exports and passes, while devices still run the previously published
host under the SAME hostVersion and reject the plugin with
"插件需要的本体接口不可用". When --previous-host is given (the host APK
the previous catalog published) and the host version did not increase,
every plugin must therefore ALSO pass against that previous host.
Shipping a plugin that needs new host symbols requires bumping
hostVersion (and binding minHostVersion to it) in the same batch.

The plugin glob must be recursive and an empty result must fail
(2026-12-26 ui 1.0.36 incident): plugin packages land nested under
mobile-plugins/<variant>/<id>/<abi>/, so a flat "*.koreplugin" glob
matched 0 files, ran 0 subset checks and passed, shipping a ui that
imported SequencesKt.count(Sequence) which the published host 1.0.35
build had stripped. A gate that checks nothing is a failed gate.

Asset references must resolve in the package that actually serves them
(2026-12-26 ui 1.0.37 incident): assets/resources/index.html shipped
inside the ui plugin and plugin asset packs are mounted only into the
Application AssetManager (CapabilityBootstrap.mountAssets), while a
WebView created with the Activity context resolves
file:///android_asset/... against the host APK alone, so the resource
page died with net::ERR_FILE_NOT_FOUND on device even though the file
existed in the ui package and every contract check passed. Therefore:
a loadUrl("file:///android_asset/<path>") literal must name a file in
the host APK assets, and every other android_asset / assets.open /
createFromAsset literal must exist in the host or some plugin package.
Plugin HTML must be read through applicationContext.assets and fed to
loadDataWithBaseURL (the GD漫画/GD刷刷 pattern), never loadUrl'd.
"""
import base64
import glob
import gzip
import json
import os
import re
import sys
import zipfile


def symbols(encoded):
    if not encoded:
        return set()
    text = gzip.decompress(base64.b64decode(encoded)).decode("utf-8")
    return {canonical(line) for line in text.splitlines() if line}


def canonical(symbol):
    if not symbol.startswith("M|"):
        return symbol
    sep = symbol.rfind("|")
    if sep <= 1:
        return symbol
    try:
        flags = int(symbol[sep + 1:])
    except ValueError:
        return symbol
    if (flags & 0x08) == 0 or (flags & 0x10) == 0:
        return symbol
    return symbol[:sep + 1] + str(flags & ~0x10)


def host_system(apk):
    with zipfile.ZipFile(apk) as z:
        protection = json.loads(z.read("assets/koreplay/protection.json"))
    system = protection["pluginSystem"]
    return (
        symbols(system["exports"]),
        symbols(system.get("resources")),
        {k: symbols(v) for k, v in system.get("imports", {}).items()},
    )


def asset_failures(apk, plugins, source_dir):
    """Check android_asset literals against the packages that serve them.

    Returns (failures, reference_count). loadUrl android_asset literals
    resolve through the WebView's Activity context, i.e. the host APK
    only; all other asset literals may live in the host or any plugin.
    """
    with zipfile.ZipFile(apk) as z:
        host_assets = {
            name for name in z.namelist()
            if name.startswith("assets/") and not name.endswith("/")
        }
    plugin_assets = set()
    for variants in plugins.values():
        for _, manifest in variants:
            for entry in manifest.get("files", []):
                plugin_assets.add(entry["path"])
    if not source_dir or not os.path.isdir(source_dir):
        return [f"source dir not found: {source_dir!r}; asset gate would check nothing"], 0

    def exists(path, pool):
        if path.endswith("/"):
            return any(name.startswith(path) for name in pool)
        return path in pool

    failures = []
    refs = 0
    for root, _, names in os.walk(source_dir):
        for name in sorted(names):
            if not name.endswith((".kt", ".java")):
                continue
            path = os.path.join(root, name)
            with open(path, encoding="utf-8", errors="replace") as fh:
                text = fh.read()
            for match in re.finditer(r'loadUrl\(\s*"file:///android_asset/([^"$]+)"', text):
                refs += 1
                asset = "assets/" + match.group(1)
                if not exists(asset, host_assets):
                    where = "ui/plugin package" if exists(asset, plugin_assets) else "no package"
                    failures.append(
                        f"{path}: loadUrl android_asset {match.group(1)} is in {where}, "
                        "not the host APK; a WebView on the Activity context cannot "
                        "resolve plugin assets (mounted only into the Application "
                        "AssetManager) and dies with ERR_FILE_NOT_FOUND. Read it via "
                        "applicationContext.assets and loadDataWithBaseURL instead."
                    )
            for match in re.finditer(r'"file:///android_asset/([^"$]+)"', text):
                refs += 1
                asset = "assets/" + match.group(1)
                if not exists(asset, host_assets | plugin_assets):
                    failures.append(
                        f"{path}: android_asset {match.group(1)} exists in neither "
                        "the host APK nor any plugin package"
                    )
            for pattern in (r'assets\.open\(\s*"([^"$]+)"',
                            r'createFromAsset\([^,]+,\s*"([^"$]+)"'):
                for match in re.finditer(pattern, text):
                    refs += 1
                    asset = "assets/" + match.group(1)
                    if not exists(asset, host_assets | plugin_assets):
                        failures.append(
                            f"{path}: asset {match.group(1)} exists in neither "
                            "the host APK nor any plugin package"
                        )
    return failures, refs


def version_tuple(version):
    try:
        return tuple(int(part) for part in str(version).split("."))
    except ValueError:
        return ()


def main():
    apk = sys.argv[1]
    plugin_dir = sys.argv[2]
    opts = {}
    args = sys.argv[3:]
    while args:
        key = args.pop(0)
        if key.startswith("--") and args:
            opts[key[2:]] = args.pop(0)
    host_exports, host_resources, host_imports = host_system(apk)

    # Previous published host: devices keep running it until hostVersion
    # increases, so an unbumped host means plugins must fit it too.
    prev = None
    host_version = opts.get("host-version", "")
    prev_version = opts.get("previous-host-version", "")
    if opts.get("previous-host") and os.path.isfile(opts["previous-host"]):
        if version_tuple(host_version) > version_tuple(prev_version):
            print(
                f"host version bumped {prev_version} -> {host_version}: "
                "plugins checked against the new host; minHostVersion must "
                "bind the new host so devices update it first"
            )
        else:
            prev = host_system(opts["previous-host"])
            print(
                f"host version not bumped ({prev_version} -> {host_version}): "
                "plugins must also install against the previously "
                "published host devices still run"
            )
            if prev[0] != host_exports:
                print(
                    "WARN host exports changed under the same hostVersion "
                    f"(+{len(host_exports - prev[0])} "
                    f"-{len(prev[0] - host_exports)} symbols); devices "
                    "will not receive this host build"
                )
    elif "previous-host" in opts:
        # The workflow always passes --previous-host; an empty/missing
        # value means the previous catalog host could not be located and
        # the previous-host check would silently not run. Fail instead.
        print(
            "FAIL --previous-host given but not a file: "
            f"{opts.get('previous-host')!r}; cannot verify plugins "
            "against the host devices still run"
        )
        sys.exit(1)

    plugins = {}
    for path in sorted(
        glob.glob(os.path.join(plugin_dir, "**", "*.koreplugin"), recursive=True)
    ):
        with zipfile.ZipFile(path) as z:
            manifest = json.loads(z.read("plugin.json"))
        plugins.setdefault(manifest["pluginId"], []).append((path, manifest))

    asset_bad, asset_refs = asset_failures(
        apk, plugins, opts.get("source-dir", "app-mobile/src/main/java"))
    if asset_bad:
        for failure in asset_bad:
            print("FAIL asset " + failure)
        sys.exit(1)

    failures = []
    checked = 0
    for pid, variants in sorted(plugins.items()):
        for path, manifest in variants:
            compat = manifest["compatibility"]
            exports = symbols(compat["exports"])
            imports = {k: symbols(v) for k, v in compat.get("imports", {}).items()}
            checks = [
                ("imports.host", imports.get("host", set()), host_exports),
                ("resources", symbols(compat.get("resources")), host_resources),
                ("host imports." + pid, host_imports.get(pid, set()), exports),
            ]
            if prev is not None:
                checks += [
                    ("imports.host vs previous host " + prev_version,
                     imports.get("host", set()), prev[0]),
                    ("resources vs previous host " + prev_version,
                     symbols(compat.get("resources")), prev[1]),
                    ("previous host imports." + pid,
                     prev[2].get(pid, set()), exports),
                ]
            for provider, required in imports.items():
                if provider == "host":
                    continue
                for _, provider_manifest in plugins.get(provider, []):
                    checks.append((
                        "imports." + provider, required,
                        symbols(provider_manifest["compatibility"]["exports"])))
            for label, required, provided in checks:
                checked += 1
                missing = required - provided
                if missing:
                    failures.append((pid, os.path.basename(path), label, sorted(missing)))
    if failures:
        for pid, name, label, missing in failures:
            print(f"FAIL {pid} {name} {label}: {len(missing)} missing symbols")
            for symbol in missing[:20]:
                print("  " + symbol)
        print(
            "fix: bump hostVersion + product versionName/versionCode and "
            "the plugin version in the same batch (minHostVersion binds "
            "the new host), or drop the new host reference from the plugin"
        )
        sys.exit(1)
    total = sum(len(v) for v in plugins.values())
    if total == 0 or checked == 0:
        print(
            f"FAIL plugin contract self-test checked nothing: {total} "
            f"plugin files under {plugin_dir}, {checked} subset checks; "
            "refusing to pass an empty gate"
        )
        sys.exit(1)
    print(f"plugin contract self-test ok: {total} plugin files, {checked} subset checks, "
          f"{asset_refs} android_asset refs, missing 0")


if __name__ == "__main__":
    main()
