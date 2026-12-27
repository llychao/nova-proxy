package com.dsh.novaproxy;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.Proxy;
import java.net.InetSocketAddress;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.List;
import javax.net.ssl.SSLException;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class SubFetcher {
    private SubFetcher() {}

    static String decodeSubscription(String body) {
        if (body == null) return "";
        body = body.trim();
        if (body.isEmpty()) return "";
        if (body.startsWith("{")) {
            Matcher m = Pattern.compile("\"content\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"").matcher(body);
            if (m.find()) {
                String b64 = m.group(1).replace("\\n", "").replace("\\r", "").replace("\\/", "/");
                return new String(ProxyConfig.decodeBase64(b64), StandardCharsets.UTF_8);
            }
        }
        if (body.contains("://")) return body;
        try {
            String decoded = new String(ProxyConfig.decodeBase64(body), StandardCharsets.UTF_8);
            if (decoded.contains("://")) return decoded;
        } catch (Exception ignored) {}
        return body;
    }

    static final String BACKUP_NODES_RAW =
            "https://raw.githubusercontent.com/llychao/nova-proxy/main/assets/nodes.txt";
    static final String BACKUP_CANDIDATES_RAW =
            "https://raw.githubusercontent.com/llychao/nova-proxy/main/assets/candidates.txt";
    static final String[][] PRESET_SUBS = {
            {"Nova 每日 Top9 · 推荐", BACKUP_NODES_RAW},
            {"Nova 候选池 · 适合本地测速", BACKUP_CANDIDATES_RAW},
            {"OpenProxyList · 多协议", "https://raw.githubusercontent.com/roosterkid/openproxylist/main/V2RAY_BASE64.txt"},
            {"V2RayAggregator · 大型合集", "https://raw.githubusercontent.com/mahdibland/V2RayAggregator/master/sub/sub_merge.txt"}
    };

    enum Route { PROXY, ACCELERATED, DIRECT, MIRROR }

    interface Reader {
        String read(String url, Route route) throws Exception;
    }

    static final class Failure extends Exception {
        Failure(String message) { super(message); }
    }

    // Match the full URL. Never append a user-supplied link or token to a mirror URL.
    private static boolean isPreset(String url) {
        for (String[] preset : PRESET_SUBS) if (preset[1].equals(url)) return true;
        return false;
    }

    static String fetch(String url, boolean proxy, boolean accelerated, Reader reader) throws Failure {
        boolean preset = isPreset(url);
        List<String> failures = new ArrayList<>();
        if (preset && (proxy || accelerated)) {
            String body = attempt(url, proxy ? Route.PROXY : Route.ACCELERATED, reader, failures);
            if (body != null) return body;
        }
        String direct = attempt(url, Route.DIRECT, reader, failures);
        if (direct != null) return direct;
        if (preset) {
            for (String prefix : new String[]{"https://ghproxy.net/", "https://gh-proxy.com/"}) {
                String body = attempt(prefix + url, Route.MIRROR, reader, failures);
                if (body != null) return body;
            }
        }
        StringBuilder message = new StringBuilder();
        for (String reason : failures) {
            if (message.length() > 0) message.append("、");
            message.append(reason);
        }
        throw new Failure(message.toString());
    }

    private static String attempt(String url, Route route, Reader reader, List<String> failures) {
        String reason;
        try {
            String body = decodeSubscription(reader.read(url, route));
            for (String line : body.split("\n")) {
                if (!line.contains("://")) continue;
                ProxyConfig.Node node = ProxyConfig.parseNode(line.trim());
                if (node != null && node.supported && !node.host.isEmpty() && node.port > 0) return body;
            }
            reason = "没有可用节点";
        } catch (UnknownHostException e) {
            reason = "域名解析失败";
        } catch (SocketTimeoutException e) {
            reason = "连接超时";
        } catch (SSLException e) {
            reason = "TLS 连接失败";
        } catch (Failure e) {
            reason = e.getMessage();
        } catch (Exception e) {
            reason = "连接或解析失败";
        }
        if (!failures.contains(reason)) failures.add(reason);
        return null;
    }

    static String download(String url, Route route) throws Exception {
        HttpURLConnection c = null;
        try {
            URL source = new URL(url);
            c = (HttpURLConnection) (route == Route.PROXY
                    ? source.openConnection(new Proxy(Proxy.Type.HTTP,
                            new InetSocketAddress("127.0.0.1", ProxyConfig.LOCAL_HTTP_PORT)))
                    : source.openConnection());
            c.setConnectTimeout(isPreset(url) || route == Route.MIRROR ? 4500 : 8000);
            c.setReadTimeout(15000);
            c.setInstanceFollowRedirects(true);
            c.setRequestProperty("User-Agent", "v2rayNG/1.9 NovaProxy/1.0");
            c.setRequestProperty("Accept", "*/*");
            int code = c.getResponseCode();
            if (code < 200 || code >= 300) throw new Failure("HTTP " + code);
            InputStream in = c.getInputStream();
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n, total = 0;
            while ((n = in.read(buf)) > 0) {
                total += n;
                if (total > 4 * 1024 * 1024) throw new Failure("订阅过大");
                bos.write(buf, 0, n);
            }
            in.close();
            return new String(bos.toByteArray(), StandardCharsets.UTF_8);
        } finally {
            if (c != null) c.disconnect();
        }
    }
}
