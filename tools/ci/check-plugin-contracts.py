#!/usr/bin/env python3
"""Pre-publish contract self-test (Kimura rule).

Every plugin in this build must install against the host APK in the same
build: plugin imports.host must be a subset of host exports, host
imports.<plugin> a subset of plugin exports, plugin resources a subset of
host resources, and every plugin-to-plugin import a subset of the
provider's exports. Mirrors PluginCompatibility.check on device, including
its canonicalSymbol rule. A ui-only publish against an older host fails
here when new ui code references host members the old host's R8 stripped.
"""
import base64
import glob
import gzip
import json
import os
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


def main():
    apk = sys.argv[1]
    plugin_dir = sys.argv[2]
    with zipfile.ZipFile(apk) as z:
        protection = json.loads(z.read("assets/koreplay/protection.json"))
    system = protection["pluginSystem"]
    host_exports = symbols(system["exports"])
    host_resources = symbols(system.get("resources"))
    host_imports = {k: symbols(v) for k, v in system.get("imports", {}).items()}

    plugins = {}
    for path in sorted(glob.glob(os.path.join(plugin_dir, "*.koreplugin"))):
        with zipfile.ZipFile(path) as z:
            manifest = json.loads(z.read("plugin.json"))
        plugins.setdefault(manifest["pluginId"], []).append((path, manifest))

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
        sys.exit(1)
    total = sum(len(v) for v in plugins.values())
    print(f"plugin contract self-test ok: {total} plugin files, {checked} subset checks, missing 0")


if __name__ == "__main__":
    main()
