package com.github.tvbox.osc.util.net;

import com.github.tvbox.osc.bean.ProxyRule;

import java.io.IOException;
import java.net.ProxySelector;
import java.net.SocketAddress;
import java.net.URI;
import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

public class OkProxySelector extends ProxySelector {

    private final List<ProxyRule> proxy;
    private final ProxySelector system;
    // VPM 内部模式模块代理（PR#23 移植①）：配置规则优先，未命中走模块回环代理。
    private volatile int moduleProxyPort = 0;
    private volatile Set<String> moduleBypass = Collections.emptySet();

    public OkProxySelector() {
        proxy = new CopyOnWriteArrayList<>();
        system = ProxySelector.getDefault();
    }

    public synchronized void addAll(List<ProxyRule> items) {
        if (items == null || items.isEmpty()) return;
        for (ProxyRule item : items) {
            if (item != null) item.init();
        }
        proxy.addAll(items);
        Collections.sort(proxy);
    }

    public synchronized void clear() {
        proxy.clear();
    }

    public List<ProxyRule> getProxy() {
        return proxy;
    }

    /** VPM 模块内核探活通过后接管：spider 与 player 共用本选择器，一并生效。 */
    public synchronized void setModuleProxy(int port, Set<String> bypass) {
        moduleProxyPort = port;
        Set<String> normalized = new HashSet<>();
        if (bypass != null) {
            for (String item : bypass) {
                if (item == null) continue;
                String value = item.trim().toLowerCase(Locale.ROOT);
                if (value.startsWith("*.")) value = value.substring(2);
                if (!value.isEmpty()) normalized.add(value);
            }
        }
        moduleBypass = normalized;
    }

    public synchronized void clearModuleProxy() {
        moduleProxyPort = 0;
        moduleBypass = Collections.emptySet();
    }

    public int moduleProxyPort() {
        return moduleProxyPort;
    }

    private boolean isModuleBypassed(String host) {
        String lower = host.toLowerCase(Locale.ROOT);
        for (String suffix : moduleBypass) {
            if (lower.equals(suffix) || lower.endsWith("." + suffix)) return true;
        }
        return false;
    }

    private static boolean isLoopbackOrLan(String host) {
        String lower = host.toLowerCase(Locale.ROOT);
        if (lower.equals("localhost") || lower.endsWith(".local")) return true;
        if (lower.startsWith("127.") || lower.startsWith("10.") || lower.startsWith("192.168.")) return true;
        if (lower.startsWith("172.")) {
            String[] parts = lower.split("\\.");
            if (parts.length == 4) {
                try {
                    int second = Integer.parseInt(parts[1]);
                    return second >= 16 && second <= 31;
                } catch (NumberFormatException ignored) {
                    return false;
                }
            }
        }
        return false;
    }

    private List<java.net.Proxy> fallback(URI uri) {
        if (system != null && uri != null) return system.select(uri);
        List<java.net.Proxy> result = new ArrayList<>();
        result.add(java.net.Proxy.NO_PROXY);
        return result;
    }

    @Override
    public List<java.net.Proxy> select(URI uri) {
        if (uri == null || uri.getHost() == null) return fallback(uri);
        String host = uri.getHost();
        if (isLoopbackOrLan(host)) return fallback(uri);
        for (ProxyRule item : proxy) {
            for (String rule : item.getHosts()) {
                if (rule == null) continue;
                if (containOrMatch(host, rule)) {
                    List<java.net.Proxy> proxies = item.getProxies();
                    return proxies.isEmpty() ? fallback(uri) : proxies;
                }
            }
        }
        int port = moduleProxyPort;
        if (port > 0 && !isModuleBypassed(host)) {
            return Collections.singletonList(new java.net.Proxy(
                    java.net.Proxy.Type.HTTP, new InetSocketAddress("127.0.0.1", port)));
        }
        return fallback(uri);
    }

    @Override
    public void connectFailed(URI uri, SocketAddress socketAddress, IOException e) {
        if (system != null) system.connectFailed(uri, socketAddress, e);
    }

    private boolean containOrMatch(String text, String rule) {
        try {
            return text.contains(rule) || text.matches(rule);
        } catch (Throwable th) {
            return false;
        }
    }
}
