package com.github.tvbox.osc.mobile.vpm;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * 影视＋ .vpm 包校验与解包（协议见开发包 references/protocol.md）。
 * 纯 JVM 实现，不依赖 Android，便于离线台架用真实包逐项验证：
 * RSA 签名覆盖完整清单、清单 files 逐文件 SHA-256、拒绝路径越界/
 * 重复条目/未签名文件/超限包、sdk 3–12、minSdk、ABI。
 */
public final class VpmPackage {

    public static final long MAX_ARCHIVE_BYTES = 512L * 1024 * 1024;
    public static final long MAX_UNPACKED_BYTES = 1024L * 1024 * 1024;
    public static final int MIN_SDK = 3;
    public static final int MAX_SDK = 12;

    public static final class Manifest {
        public String id = "";
        public String name = "";
        public String description = "";
        public String developer = "";
        public String website = "";
        public String version = "";
        public int versionCode;
        public int sdk;
        public int minSdk;
        public String abi = "any";
        public String kind = "";
        public String entry = "";
        public String icon = "";
        public String desktopRoute = "";
        public boolean lifecycle;
        public List<String> compactSheets = new ArrayList<>();
        public Map<String, List<String>> nativeDependencies = new LinkedHashMap<>();
        public JsonObject raw;
        public String fingerprint = "";
        public byte[] publicKey;

        public boolean hasKind(String value) {
            for (String part : kind.split(",")) if (part.trim().equals(value)) return true;
            return false;
        }
    }

    public static final class Verified {
        public final Manifest manifest;
        public final Map<String, byte[]> entries;

        Verified(Manifest manifest, Map<String, byte[]> entries) {
            this.manifest = manifest;
            this.entries = entries;
        }
    }

    private VpmPackage() {
    }

    /**
     * 校验一个 .vpm 文件。deviceSdk 为设备 API 级别，deviceAbi 为进程 ABI
     * （arm64-v8a / armeabi-v7a / x86_64 / x86）。任一项不过抛 IOException，
     * 消息可直接展示给用户。
     */
    public static Verified verify(File archive, int deviceSdk, String deviceAbi) throws Exception {
        if (archive.length() > MAX_ARCHIVE_BYTES) throw new IOException("模块包超过 512MiB 上限");
        Map<String, byte[]> entries = new LinkedHashMap<>();
        long unpacked = 0;
        try (ZipFile zip = new ZipFile(archive)) {
            java.util.Enumeration<? extends ZipEntry> enumeration = zip.entries();
            while (enumeration.hasMoreElements()) {
                ZipEntry entry = enumeration.nextElement();
                String name = entry.getName();
                if (entry.isDirectory()) continue;
                checkPath(name);
                if (entries.containsKey(name)) throw new IOException("包内有重复条目：" + name);
                byte[] data;
                try (InputStream input = zip.getInputStream(entry)) {
                    data = readAll(input, MAX_UNPACKED_BYTES - unpacked);
                }
                unpacked += data.length;
                if (unpacked > MAX_UNPACKED_BYTES) throw new IOException("模块解包后超过 1GiB 上限");
                entries.put(name, data);
            }
        }
        byte[] manifestBytes = entries.get("manifest.json");
        byte[] signerBytes = entries.get("signer.pub");
        byte[] signatureBytes = entries.get("signature.sig");
        if (manifestBytes == null || signerBytes == null || signatureBytes == null) {
            throw new IOException("模块包不完整：缺 manifest.json / signer.pub / signature.sig");
        }
        Manifest manifest = parseManifest(manifestBytes);
        byte[] publicKey = decodeBase64(signerBytes, "signer.pub");
        byte[] signature = decodeBase64(signatureBytes, "signature.sig");
        manifest.publicKey = publicKey;
        manifest.fingerprint = sha256Hex(publicKey);
        verifySignature(publicKey, signature, manifestBytes);

        JsonObject files = manifest.raw.has("files") && manifest.raw.get("files").isJsonObject()
                ? manifest.raw.getAsJsonObject("files") : null;
        if (files == null || files.size() == 0) throw new IOException("清单没有 files 文件清单");
        Set<String> signed = new HashSet<>();
        for (Map.Entry<String, JsonElement> item : files.entrySet()) {
            String name = item.getKey();
            checkPath(name);
            byte[] data = entries.get(name);
            if (data == null) throw new IOException("清单声明的文件缺失：" + name);
            String expected = item.getValue().getAsString().toLowerCase();
            if (!sha256Hex(data).equals(expected)) throw new IOException("文件哈希不符（包可能被篡改）：" + name);
            signed.add(name);
        }
        for (String name : entries.keySet()) {
            if (name.equals("manifest.json") || name.equals("signer.pub") || name.equals("signature.sig")) continue;
            if (!signed.contains(name)) throw new IOException("包内有未签名文件：" + name);
        }
        checkManifest(manifest, deviceSdk, deviceAbi, signed);
        return new Verified(manifest, entries);
    }

    private static void checkManifest(Manifest manifest, int deviceSdk, String deviceAbi,
                                      Set<String> signed) throws IOException {
        if (manifest.id.isEmpty() || !manifest.id.matches("[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+")) {
            throw new IOException("清单 id 不合法：" + manifest.id);
        }
        if (manifest.name.isEmpty()) throw new IOException("清单缺模块名");
        if (manifest.versionCode <= 0) throw new IOException("清单 versionCode 必须为正整数");
        if (manifest.sdk < MIN_SDK || manifest.sdk > MAX_SDK) {
            throw new IOException("模块需要 SDK " + manifest.sdk + "，本机支持 " + MIN_SDK + "–" + MAX_SDK);
        }
        if (manifest.minSdk > deviceSdk) {
            throw new IOException("模块需要 Android API " + manifest.minSdk + "，本机为 " + deviceSdk);
        }
        if (!manifest.abi.equals("any") && !manifest.abi.equals(deviceAbi)) {
            throw new IOException("模块架构 " + manifest.abi + " 与本机 " + deviceAbi + " 不符");
        }
        boolean hasDex = signed.contains("classes.dex");
        boolean fontOnly = manifest.kind.equals("font");
        boolean nativeOnly = manifest.kind.equals("native");
        if (!fontOnly && !nativeOnly) {
            if (manifest.entry.isEmpty()) throw new IOException("代码模块清单缺 entry 入口类");
            if (!hasDex) throw new IOException("代码模块缺 classes.dex");
        }
        if (manifest.hasKind("native")) {
            boolean hasLib = false;
            for (String name : signed) if (name.startsWith("lib/")) hasLib = true;
            if (!hasLib) throw new IOException("native 模块没有原生库");
        }
        for (String name : signed) {
            if (name.startsWith("lib/")) {
                String[] parts = name.split("/");
                if (parts.length != 3 || !parts[2].endsWith(".so")) {
                    throw new IOException("原生库路径不合法：" + name);
                }
                if (!manifest.abi.equals("any") && !parts[1].equals(manifest.abi)) {
                    throw new IOException("原生库架构与清单不符：" + name);
                }
                if (!parts[1].equals(deviceAbi)) {
                    throw new IOException("原生库架构 " + parts[1] + " 与本机 " + deviceAbi + " 不符");
                }
            }
        }
    }

    /**
     * 同 ID 更新校验：沿用发布者密钥、版本不倒退。
     * publisherTransition 凭证按协议验证后允许换发布者。
     */
    public static void checkUpdate(Manifest incoming, String installedFingerprint,
                                   int installedVersionCode) throws Exception {
        if (installedFingerprint == null || installedFingerprint.isEmpty()) return;
        if (incoming.versionCode < installedVersionCode) {
            throw new IOException("版本倒退：已装 versionCode " + installedVersionCode
                    + "，新包 " + incoming.versionCode);
        }
        if (incoming.fingerprint.equals(installedFingerprint)) return;
        JsonObject transition = incoming.raw.has("publisherTransition")
                && incoming.raw.get("publisherTransition").isJsonObject()
                ? incoming.raw.getAsJsonObject("publisherTransition") : null;
        if (transition == null) {
            throw new IOException("同 ID 模块换了发布者密钥，拒绝安装（无 publisherTransition 迁移凭证）");
        }
        byte[] previous = Base64.getDecoder().decode(transition.get("publicKey").getAsString());
        if (!sha256Hex(previous).equals(installedFingerprint)) {
            throw new IOException("发布者迁移凭证与已安装发布者不符");
        }
        Signature verifier = Signature.getInstance("SHA256withRSA");
        verifier.initVerify(KeyFactory.getInstance("RSA")
                .generatePublic(new X509EncodedKeySpec(previous)));
        verifier.update(("VodPlus VPM publisher v1\n" + incoming.id + "\n" + incoming.fingerprint)
                .getBytes(StandardCharsets.UTF_8));
        if (!verifier.verify(Base64.getDecoder().decode(transition.get("signature").getAsString()))) {
            throw new IOException("发布者迁移凭证签名无效");
        }
    }

    /** 解包到目标目录（先写临时目录再由调用方切换）。返回写出的文件数。 */
    public static int unpack(Verified verified, File targetDir) throws IOException {
        int count = 0;
        for (Map.Entry<String, byte[]> item : verified.entries.entrySet()) {
            File out = new File(targetDir, item.getKey());
            String canonical = out.getCanonicalPath();
            if (!canonical.startsWith(targetDir.getCanonicalPath() + File.separator)) {
                throw new IOException("路径越界：" + item.getKey());
            }
            File parent = out.getParentFile();
            if (parent != null) parent.mkdirs();
            try (FileOutputStream stream = new FileOutputStream(out)) {
                stream.write(item.getValue());
            }
            // native 里可能是 PIE 可执行内核（如 Mihomo libmihomo.so），宿主解包即给执行位，
            // 不靠模块自己 setExecutable（真机内核启动失败排查项）。
            if (item.getKey().startsWith("lib/") && item.getKey().endsWith(".so")) {
                out.setExecutable(true, false);
                out.setReadable(true, false);
            }
            count++;
        }
        return count;
    }

    /** ELF 架构校验：返回 e_machine，64 位小端返回负数标记不匹配时由调用方判断。 */
    public static int elfMachine(byte[] data) {
        if (data.length < 20 || data[0] != 0x7f || data[1] != 'E' || data[2] != 'L' || data[3] != 'F') {
            return -1;
        }
        boolean littleEndian = data[5] == 1;
        if (littleEndian) return (data[18] & 0xff) | ((data[19] & 0xff) << 8);
        return ((data[18] & 0xff) << 8) | (data[19] & 0xff);
    }

    public static int expectedElfMachine(String abi) {
        switch (abi) {
            case "arm64-v8a": return 183;   // EM_AARCH64
            case "armeabi-v7a": return 40;  // EM_ARM
            case "x86_64": return 62;       // EM_X86_64
            case "x86": return 3;           // EM_386
            default: return -1;
        }
    }

    private static Manifest parseManifest(byte[] bytes) throws IOException {
        JsonObject json;
        try {
            json = JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (Exception error) {
            throw new IOException("manifest.json 不是合法 JSON");
        }
        Manifest manifest = new Manifest();
        manifest.raw = json;
        manifest.id = text(json, "id");
        manifest.name = text(json, "name");
        manifest.description = text(json, "description");
        manifest.developer = text(json, "developer");
        manifest.website = text(json, "website");
        manifest.version = text(json, "version");
        manifest.versionCode = json.has("versionCode") ? json.get("versionCode").getAsInt() : 0;
        manifest.sdk = json.has("sdk") ? json.get("sdk").getAsInt() : 0;
        manifest.minSdk = json.has("minSdk") ? json.get("minSdk").getAsInt() : 0;
        manifest.abi = text(json, "abi");
        if (manifest.abi.isEmpty()) manifest.abi = "any";
        manifest.kind = text(json, "kind");
        manifest.entry = text(json, "entry");
        manifest.icon = text(json, "icon");
        manifest.desktopRoute = text(json, "desktopRoute");
        manifest.lifecycle = json.has("lifecycle") && json.get("lifecycle").getAsBoolean();
        if (json.has("compactSheets") && json.get("compactSheets").isJsonArray()) {
            for (JsonElement item : json.getAsJsonArray("compactSheets")) {
                manifest.compactSheets.add(item.getAsString());
            }
        }
        if (json.has("nativeDependencies") && json.get("nativeDependencies").isJsonObject()) {
            for (Map.Entry<String, JsonElement> item
                    : json.getAsJsonObject("nativeDependencies").entrySet()) {
                List<String> deps = new ArrayList<>();
                if (item.getValue().isJsonArray()) {
                    for (JsonElement dep : item.getValue().getAsJsonArray()) deps.add(dep.getAsString());
                }
                manifest.nativeDependencies.put(item.getKey(), deps);
            }
        }
        return manifest;
    }

    private static String text(JsonObject json, String key) {
        return json.has(key) && json.get(key).isJsonPrimitive() ? json.get(key).getAsString().trim() : "";
    }

    private static void verifySignature(byte[] publicKey, byte[] signature, byte[] manifestBytes)
            throws Exception {
        PublicKey key = KeyFactory.getInstance("RSA")
                .generatePublic(new X509EncodedKeySpec(publicKey));
        Signature verifier = Signature.getInstance("SHA256withRSA");
        verifier.initVerify(key);
        verifier.update(manifestBytes);
        if (!verifier.verify(signature)) throw new IOException("清单签名校验失败，包可能被篡改");
    }

    private static byte[] decodeBase64(byte[] bytes, String name) throws IOException {
        try {
            return Base64.getDecoder().decode(new String(bytes, StandardCharsets.UTF_8).trim());
        } catch (IllegalArgumentException error) {
            throw new IOException(name + " 不是合法 Base64");
        }
    }

    private static void checkPath(String name) throws IOException {
        if (name.isEmpty() || name.startsWith("/") || name.contains("\\") || name.contains(":")) {
            throw new IOException("包内路径不合法：" + name);
        }
        for (String part : name.split("/", -1)) {
            if (part.isEmpty() || part.equals(".") || part.equals("..")) {
                throw new IOException("包内路径越界：" + name);
            }
        }
    }

    private static byte[] readAll(InputStream input, long limit) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[64 * 1024];
        int read;
        while ((read = input.read(buffer)) >= 0) {
            output.write(buffer, 0, read);
            if (output.size() > limit) throw new IOException("模块解包后超过 1GiB 上限");
        }
        return output.toByteArray();
    }

    public static String sha256Hex(byte[] data) throws Exception {
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(data);
        StringBuilder builder = new StringBuilder(digest.length * 2);
        for (byte value : digest) builder.append(String.format("%02x", value));
        return builder.toString();
    }

    /** 已安装模块的元数据（宿主侧持久化用，字段与清单对齐）。 */
    public static Map<String, Object> summary(Manifest manifest) {
        Map<String, Object> map = new HashMap<>();
        map.put("id", manifest.id);
        map.put("name", manifest.name);
        map.put("version", manifest.version);
        map.put("versionCode", manifest.versionCode);
        map.put("sdk", manifest.sdk);
        map.put("abi", manifest.abi);
        map.put("kind", manifest.kind);
        map.put("fingerprint", manifest.fingerprint);
        return map;
    }

    public static byte[] readFile(File file) throws IOException {
        return Files.readAllBytes(file.toPath());
    }
}
