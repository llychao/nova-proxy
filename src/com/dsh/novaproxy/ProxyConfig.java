package com.dsh.novaproxy;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Parses share links and turns one node into an Xray JSON config with a tun inbound. */
public final class ProxyConfig {
    public static final int LOCAL_HTTP_PORT = 18089;

    public static final class Node {
        public String raw = "";
        public String name = "";
        public String protocol = "";
        public String host = "";
        public String address = "";
        public int port;
        public String id = "";
        public String password = "";
        public String method = "";
        public int alterId = 0;
        public String vmessSecurity = "auto";
        public String encryption = "none";
        public String flow = "";
        public String net = "tcp";
        public String security = "none";
        public String sni = "";
        public String hostHeader = "";
        public String path = "";
        public String serviceName = "";
        public String mode = "";
        public String fingerprint = "";
        public String publicKey = "";
        public String shortId = "";
        public String spiderX = "/";
        public String alpn = "";
        public String headerType = "";
        public String seed = "";
        public boolean supported = true;
        public int latencyMs = -1;
        public boolean latencyTested = false;
        private String labelCache;
        private String metaCache;
        private String protoUpperCache;

        public String label() {
            if (labelCache == null) {
                labelCache = name.isEmpty() ? (protocol + " " + host + ":" + port) : name;
            }
            return labelCache;
        }

        public String meta() {
            if (metaCache == null) {
                String netName = net == null || net.isEmpty() ? "tcp" : net;
                String secName = security == null || security.isEmpty() ? "none" : security;
                metaCache = host + ":" + port + "   ·   " + netName + "/" + secName;
                if (latencyTested) {
                    metaCache += latencyMs >= 0 ? "   ·   " + latencyMs + " ms" : "   ·   不可达";
                }
            }
            return metaCache;
        }

        public void setLatency(int ms) {
            latencyMs = ms;
            latencyTested = true;
            metaCache = null;
        }

        public String protoUpper() {
            if (protoUpperCache == null) {
                protoUpperCache = protocol == null ? "" : protocol.toUpperCase(Locale.ROOT);
            }
            return protoUpperCache;
        }
    }

    private ProxyConfig() {}

    public static List<Node> parseSubscription(String text) {
        List<Node> out = new ArrayList<>();
        if (text == null) return out;
        text = text.replace("\r", "");
        for (String line : text.split("\n")) {
            String s = line.trim();
            if (s.isEmpty()) continue;
            Node n = parseNode(s);
            if (n != null) out.add(n);
        }
        return out;
    }

    public static Node parseNode(String raw) {
        if (raw == null) return null;
        String original = raw.trim();
        raw = original;
        String fragName = "";
        int hash = raw.indexOf('#');
        if (hash >= 0) {
            String frag = raw.substring(hash + 1);
            if (!raw.startsWith("vmess://")) fragName = urlDecode(frag);
            raw = raw.substring(0, hash);
        }
        String p = raw.startsWith("vless://") ? "vless"
                : raw.startsWith("vmess://") ? "vmess"
                : raw.startsWith("trojan://") ? "trojan"
                : raw.startsWith("ss://") ? "ss" : "";
        if (p.isEmpty()) return null;
        Node n = new Node();
        n.raw = raw;
        n.protocol = p;
        n.name = fragName;
        try {
            Node parsed;
            if (p.equals("vmess")) parsed = parseVmess(raw, n);
            else if (p.equals("ss")) parsed = parseSs(raw, n);
            else { parseUserUri(raw, p, n); parsed = n; }
            if ("vless".equals(p) && "none".equals(parsed.security)
                    && (parsed.encryption == null || parsed.encryption.isEmpty() || "none".equals(parsed.encryption))) {
                parsed.supported = false;
                if (parsed.name.isEmpty()) parsed.name = "不支持的明文 VLESS";
            }
            parsed.raw = original;
            return parsed;
        } catch (Exception e) {
            n.supported = false;
            n.name = "解析失败: " + e.getMessage();
            n.raw = original;
            return n;
        }
    }

    private static Node parseVmess(String raw, Node n) {
        String body = raw.substring("vmess://".length());
        int q = body.indexOf('?');
        if (q >= 0) body = body.substring(0, q);
        String json = new String(decodeBase64(body), StandardCharsets.UTF_8).trim();
        n.raw = raw;
        n.name = jget(json, "ps", "");
        n.host = jget(json, "add", "");
        n.port = parseInt(jgetAny(json, "port"));
        n.id = jget(json, "id", "");
        n.alterId = parseInt(jgetAny(json, "aid"));
        n.vmessSecurity = jget(json, "scy", jget(json, "security", "auto"));
        n.net = jget(json, "net", "tcp");
        n.headerType = jget(json, "type", "");
        n.hostHeader = jget(json, "host", "");
        n.path = jget(json, "path", "");
        String tls = jget(json, "tls", "");
        n.security = "tls".equalsIgnoreCase(tls) || "reality".equalsIgnoreCase(tls) ? tls.toLowerCase(Locale.ROOT) : "none";
        n.sni = jget(json, "sni", "");
        n.alpn = jget(json, "alpn", "");
        n.fingerprint = jget(json, "fp", "");
        if (n.name.isEmpty()) n.name = "vmess " + n.host + ":" + n.port;
        return n;
    }

    private static Node parseSs(String raw, Node n) {
        String body = raw.substring("ss://".length());
        int q = body.indexOf('?');
        String authority = q >= 0 ? body.substring(0, q) : body;
        int at = authority.lastIndexOf('@');
        String user;
        String hostPort;
        if (at >= 0) {
            user = authority.substring(0, at);
            hostPort = authority.substring(at + 1);
            user = urlDecode(user);
            if (!user.contains(":")) {
                user = new String(decodeBase64(user), StandardCharsets.UTF_8);
            }
        } else {
            String decoded = new String(decodeBase64(urlDecode(authority)), StandardCharsets.UTF_8);
            int a = decoded.lastIndexOf('@');
            if (a < 0) throw new IllegalArgumentException("bad ss link");
            user = decoded.substring(0, a);
            hostPort = decoded.substring(a + 1);
        }
        int colon = user.indexOf(':');
        if (colon < 0) throw new IllegalArgumentException("bad ss userinfo");
        n.method = user.substring(0, colon);
        n.password = user.substring(colon + 1);
        parseHostPort(hostPort, n);
        if (n.name.isEmpty()) n.name = "ss " + n.host + ":" + n.port;
        return n;
    }

    private static void parseUserUri(String raw, String proto, Node n) {
        String scheme = proto + "://";
        String rest = raw.substring(scheme.length());
        int q = rest.indexOf('?');
        String authority = q >= 0 ? rest.substring(0, q) : rest;
        Map<String, String> query = new LinkedHashMap<>();
        if (q >= 0) {
            String qs = rest.substring(q + 1);
            for (String part : qs.split("&")) {
                if (part.isEmpty()) continue;
                int eq = part.indexOf('=');
                String k = urlDecode(eq >= 0 ? part.substring(0, eq) : part);
                String v = urlDecode(eq >= 0 ? part.substring(eq + 1) : "");
                query.put(k, v);
            }
        }
        int at = authority.lastIndexOf('@');
        if (at < 0) throw new IllegalArgumentException("missing @");
        String user = urlDecode(authority.substring(0, at));
        parseHostPort(authority.substring(at + 1), n);
        n.id = user;
        if (proto.equals("trojan")) {
            n.id = "";
            n.password = user;
            n.security = "tls";
        }
        n.flow = queryVal(query, "flow", "");
        n.encryption = queryVal(query, "encryption", "none");
        n.net = queryVal(query, "type", "tcp");
        if (n.net.isEmpty()) n.net = "tcp";
        String sec = queryVal(query, "security", "");
        if (!sec.isEmpty()) n.security = sec;
        n.sni = queryVal(query, "sni", queryVal(query, "serverName", ""));
        n.hostHeader = queryVal(query, "host", "");
        n.path = queryVal(query, "path", "");
        n.serviceName = queryVal(query, "serviceName", "");
        n.mode = queryVal(query, "mode", "");
        n.fingerprint = queryVal(query, "fp", "");
        n.publicKey = queryVal(query, "pbk", "");
        n.shortId = queryVal(query, "sid", "");
        n.spiderX = queryVal(query, "spx", "/");
        n.alpn = queryVal(query, "alpn", "");
        n.headerType = queryVal(query, "headerType", "");
        n.seed = queryVal(query, "seed", "");
        if (!n.publicKey.isEmpty()) n.security = "reality";
        if (proto.equals("trojan") && (n.security.isEmpty() || "none".equals(n.security))) n.security = "tls";
        if (n.name.isEmpty()) n.name = proto + " " + n.host + ":" + n.port;
    }

    private static String queryVal(Map<String, String> q, String key, String def) {
        String v = q.get(key);
        return v == null ? def : v;
    }

    public static String toXrayConfig(String raw) {
        Node n = parseNode(raw);
        return toXrayConfig(n);
    }

    public static String toXrayConfig(Node n) {
        return toXrayConfig(n, null);
    }

    public static String toXrayConfig(Node n, Map<String, List<String>> githubHosts) {
        if (n == null || !n.supported) throw new IllegalArgumentException("不支持的节点");
        if (n.host.isEmpty() || n.port <= 0) throw new IllegalArgumentException("节点地址无效");
        final boolean gh = githubHosts != null && !githubHosts.isEmpty();
        StringBuilder sb = new StringBuilder();
        sb.append("{\"log\":{\"loglevel\":\"warning\"},");
        sb.append("\"inbounds\":[{\"tag\":\"tun\",\"protocol\":\"tun\",\"settings\":{\"name\":\"xray0\",\"MTU\":1500,\"userLevel\":8},\"sniffing\":{\"enabled\":true,\"destOverride\":[\"http\",\"tls\",\"quic\"],\"routeOnly\":true}},");
        sb.append("{\"tag\":\"local-http\",\"listen\":\"127.0.0.1\",\"port\":").append(LOCAL_HTTP_PORT).append(",\"protocol\":\"http\",\"settings\":{\"allowTransparent\":false}}],");
        sb.append("\"outbounds\":[");
        sb.append(outbound(n));
        sb.append(",{\"tag\":\"direct\",\"protocol\":\"freedom\"},{\"tag\":\"block\",\"protocol\":\"blackhole\"}");
        if (gh) sb.append(",{\"tag\":\"dns-out\",\"protocol\":\"dns\"}");
        sb.append("],");
        sb.append("\"routing\":{\"domainStrategy\":\"AsIs\",\"rules\":[");
        if (gh) {
            sb.append("{\"type\":\"field\",\"port\":\"53\",\"outboundTag\":\"dns-out\"},");
            sb.append("{\"type\":\"field\",\"domain\":[");
            boolean first = true;
            for (String suffix : new String[]{"github.com", "githubusercontent.com", "githubassets.com", "github.io", "github.dev", "ghcr.io", "github.blog", "githubcopilot.com"}) {
                for (String d : new String[]{"full:" + suffix, "domain:" + suffix}) {
                    if (!first) sb.append(',');
                    sb.append(q(d));
                    first = false;
                }
            }
            sb.append("],\"outboundTag\":\"direct\"},");
            Set<String> ghIps = new LinkedHashSet<>();
            for (List<String> ips : githubHosts.values()) {
                if (ips == null) continue;
                for (String ip : ips) {
                    if (ip != null && ip.matches("\\d{1,3}(\\.\\d{1,3}){3}")) ghIps.add(ip);
                }
            }
            if (!ghIps.isEmpty()) {
                sb.append("{\"type\":\"field\",\"ip\":[");
                boolean ipFirst = true;
                for (String ip : ghIps) {
                    if (!ipFirst) sb.append(',');
                    sb.append(q(ip));
                    ipFirst = false;
                }
                sb.append("],\"outboundTag\":\"direct\"},");
            }
        }
        sb.append("{\"type\":\"field\",\"ip\":[\"10.0.0.0/8\",\"172.16.0.0/12\",\"192.168.0.0/16\",\"127.0.0.0/8\",\"169.254.0.0/16\"],\"outboundTag\":\"direct\"}]},");
        sb.append("\"dns\":{\"hosts\":{");
        if (gh) {
            boolean first = true;
            for (Map.Entry<String, List<String>> e : githubHosts.entrySet()) {
                String host = e.getKey();
                if (host == null || host.isEmpty() || e.getValue() == null) continue;
                List<String> ips = new ArrayList<>();
                for (String ip : e.getValue()) {
                    if (ip != null && ip.matches("\\d{1,3}(\\.\\d{1,3}){3}")) ips.add(ip);
                    if (ips.size() >= 4) break;
                }
                if (ips.isEmpty()) continue;
                if (!first) sb.append(',');
                sb.append(q(host.toLowerCase(Locale.ROOT))).append(':');
                sb.append(jsonArray(String.join(",", ips)));
                first = false;
            }
        }
        sb.append("},\"servers\":[");
        if (gh) {
            sb.append("\"https://dns.alidns.com/dns-query\",\"https://doh.pub/dns-query\"");
        }
        sb.append("],\"queryStrategy\":\"UseIPv4\"}}");
        return sb.toString();
    }

    /** Xray core URL test config: no inbound/TUN, only the proxy outbound and direct/block fallbacks. */
    public static String toSpeedTestConfig(Node n) {
        if (n == null || !n.supported) throw new IllegalArgumentException("不支持的节点");
        if (n.host.isEmpty() || n.port <= 0) throw new IllegalArgumentException("节点地址无效");
        return "{\"log\":{\"loglevel\":\"warning\"},\"inbounds\":[],\"outbounds\":["
                + outbound(n) + ",{\"tag\":\"direct\",\"protocol\":\"freedom\"},{\"tag\":\"block\",\"protocol\":\"blackhole\"}]}";
    }

    private static String outbound(Node n) {
        StringBuilder sb = new StringBuilder();
        String outboundProtocol = "ss".equals(n.protocol) ? "shadowsocks" : n.protocol;
        sb.append("{\"tag\":\"proxy\",\"protocol\":").append(q(outboundProtocol)).append(",\"settings\":{");
        sb.append("\"address\":").append(q(n.address.isEmpty() ? n.host : n.address)).append(",\"port\":").append(n.port);
        if (n.protocol.equals("vless")) {
            sb.append(",\"id\":").append(q(n.id))
              .append(",\"encryption\":").append(q(n.encryption == null || n.encryption.isEmpty() ? "none" : n.encryption));
            if (!n.flow.isEmpty()) sb.append(",\"flow\":").append(q(n.flow));
        } else if (n.protocol.equals("vmess")) {
            sb.append(",\"id\":").append(q(n.id))
              .append(",\"alterId\":").append(n.alterId)
              .append(",\"security\":").append(q(n.vmessSecurity));
        } else if (n.protocol.equals("trojan")) {
            sb.append(",\"password\":").append(q(n.password));
        } else if (n.protocol.equals("ss")) {
            sb.append(",\"method\":").append(q(n.method))
              .append(",\"password\":").append(q(n.password));
        }
        sb.append("}");
        if (!n.protocol.equals("ss")) {
            sb.append(",\"streamSettings\":{");
            sb.append("\"network\":").append(q(n.net));
            sb.append(",\"security\":").append(q(n.security));
            if ("tls".equals(n.security)) {
                sb.append(",\"tlsSettings\":{");
                String sni = n.sni.isEmpty() ? (n.hostHeader.isEmpty() ? n.host : n.hostHeader) : n.sni;
                sb.append("\"serverName\":").append(q(sni)).append(",\"allowInsecure\":false");
                if (!n.fingerprint.isEmpty()) sb.append(",\"fingerprint\":").append(q(n.fingerprint));
                if (!n.alpn.isEmpty()) sb.append(",\"alpn\":").append(jsonArray(n.alpn));
                sb.append("}");
            } else if ("reality".equals(n.security)) {
                String sni = n.sni.isEmpty() ? (n.hostHeader.isEmpty() ? n.host : n.hostHeader) : n.sni;
                sb.append(",\"realitySettings\":{");
                sb.append("\"show\":false,\"serverName\":").append(q(sni));
                sb.append(",\"fingerprint\":").append(q(n.fingerprint.isEmpty() ? "chrome" : n.fingerprint));
                sb.append(",\"publicKey\":").append(q(n.publicKey));
                sb.append(",\"shortId\":").append(q(n.shortId));
                sb.append(",\"spiderX\":").append(q(n.spiderX.isEmpty() ? "/" : n.spiderX));
                sb.append("}");
            }
            String net = n.net;
            String path = n.path.isEmpty() ? "/" : n.path;
            if ("ws".equals(net) || "websocket".equals(net)) {
                sb.append(",\"wsSettings\":{\"path\":").append(q(path));
                if (!n.hostHeader.isEmpty()) sb.append(",\"host\":").append(q(n.hostHeader));
                sb.append("}");
            } else if ("grpc".equals(net) || "gun".equals(net)) {
                String svc = n.serviceName.isEmpty() ? (n.path.isEmpty() ? "" : n.path.replaceFirst("^/", "")) : n.serviceName;
                sb.append(",\"grpcSettings\":{\"serviceName\":").append(q(svc));
                if (!n.hostHeader.isEmpty()) sb.append(",\"authority\":").append(q(n.hostHeader));
                sb.append("}");
            } else if ("httpupgrade".equals(net)) {
                sb.append(",\"httpupgradeSettings\":{\"path\":").append(q(path));
                if (!n.hostHeader.isEmpty()) sb.append(",\"host\":").append(q(n.hostHeader));
                sb.append("}");
            } else if ("xhttp".equals(net) || "splithttp".equals(net)) {
                sb.append(",\"xhttpSettings\":{\"path\":").append(q(path));
                if (!n.hostHeader.isEmpty()) sb.append(",\"host\":").append(q(n.hostHeader));
                sb.append(",\"mode\":").append(q(n.mode.isEmpty() ? "auto" : n.mode));
                sb.append("}");
            } else if ("h2".equals(net)) {
                sb.append(",\"httpSettings\":{\"path\":").append(q(path));
                if (!n.hostHeader.isEmpty()) sb.append(",\"host\":").append(jsonArray(n.hostHeader));
                sb.append("}");
            } else if ("kcp".equals(net) || "mkcp".equals(net)) {
                sb.append(",\"kcpSettings\":{\"header\":{\"type\":").append(q(n.headerType.isEmpty() ? "none" : n.headerType)).append("}");
                if (!n.seed.isEmpty()) sb.append(",\"seed\":").append(q(n.seed));
                sb.append("}");
            } else if ("tcp".equals(net) && "http".equalsIgnoreCase(n.headerType)) {
                sb.append(",\"tcpSettings\":{\"header\":{\"type\":\"http\",\"request\":{\"path\":").append(q(path));
                if (!n.hostHeader.isEmpty()) sb.append(",\"headers\":{\"Host\":").append(jsonArray(n.hostHeader));
                sb.append("}}}}");
            }
            sb.append("}");
        }
        sb.append("}");
        return sb.toString();
    }

    private static String jsonArray(String csv) {
        StringBuilder sb = new StringBuilder("[");
        boolean first = true;
        for (String s : csv.split(",")) {
            s = s.trim();
            if (s.isEmpty()) continue;
            if (!first) sb.append(',');
            sb.append(q(s));
            first = false;
        }
        return sb.append(']').toString();
    }

    private static void parseHostPort(String hp, Node n) {
        hp = hp.trim();
        if (hp.startsWith("[")) {
            int end = hp.indexOf(']');
            if (end < 0) throw new IllegalArgumentException("bad ipv6");
            n.host = hp.substring(1, end);
            int colon = hp.indexOf(':', end);
            n.port = parseInt(colon >= 0 ? hp.substring(colon + 1) : "");
        } else {
            int colon = hp.lastIndexOf(':');
            if (colon < 0) throw new IllegalArgumentException("missing port");
            n.host = hp.substring(0, colon);
            n.port = parseInt(hp.substring(colon + 1));
        }
        if (n.host.isEmpty() || n.port <= 0 || n.port > 65535) throw new IllegalArgumentException("bad host/port");
    }

    private static String urlDecode(String s) {
        try { return URLDecoder.decode(s, "UTF-8"); }
        catch (Exception e) { return s; }
    }

    private static String jget(String json, String key, String def) {
        String v = jgetAny(json, key);
        return v == null ? def : v;
    }

    private static String jgetAny(String json, String key) {
        try {
            Pattern ps = Pattern.compile("\"" + Pattern.quote(key) + "\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"");
            Matcher m = ps.matcher(json);
            if (m.find()) return unescapeJson(m.group(1));
            Pattern pn = Pattern.compile("\"" + Pattern.quote(key) + "\"\\s*:\\s*(-?\\d+)");
            m = pn.matcher(json);
            if (m.find()) return m.group(1);
        } catch (Exception ignored) {}
        return null;
    }

    private static String unescapeJson(String s) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < s.length()) {
                char d = s.charAt(++i);
                if (d == 'n') sb.append('\n');
                else if (d == 'r') sb.append('\r');
                else if (d == 't') sb.append('\t');
                else if (d == 'u' && i + 4 < s.length()) {
                    sb.append((char) Integer.parseInt(s.substring(i + 1, i + 5), 16));
                    i += 4;
                } else sb.append(d);
            } else sb.append(c);
        }
        return sb.toString();
    }

    private static int parseInt(String s) {
        try { return Integer.parseInt(s.trim()); } catch (Exception e) { return 0; }
    }

    public static byte[] decodeBase64(String s) {
        s = s.trim().replaceAll("\\s", "");
        while (s.length() % 4 != 0) s += "=";
        try {
            return Base64.getDecoder().decode(s);
        } catch (Exception e) {
            try {
                s = s.replace('-', '+').replace('_', '/');
                while (s.length() % 4 != 0) s += "=";
                return Base64.getDecoder().decode(s);
            } catch (Exception e2) {
                return new byte[0];
            }
        }
    }

    private static String q(String s) {
        if (s == null) return "\"\"";
        StringBuilder sb = new StringBuilder("\"");
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"' || c == '\\') sb.append('\\').append(c);
            else if (c == '\n') sb.append("\\n");
            else if (c == '\r') sb.append("\\r");
            else if (c == '\t') sb.append("\\t");
            else if (c < 32) sb.append(String.format("\\u%04x", (int) c));
            else sb.append(c);
        }
        return sb.append('"').toString();
    }

    public static void main(String[] args) {
        if (args.length == 0) {
            System.err.println("usage: ProxyConfig <share-link>");
            return;
        }
        if ("--batch-speed".equals(args[0])) {
            try (java.io.BufferedReader br = new java.io.BufferedReader(
                    new java.io.InputStreamReader(System.in, StandardCharsets.UTF_8))) {
                String line;
                int idx = 0;
                while ((line = br.readLine()) != null) {
                    line = line.trim();
                    if (line.isEmpty()) continue;
                    Node n = parseNode(line);
                    if (n == null || !n.supported || n.host.isEmpty() || n.port <= 0) continue;
                    try {
                        String cfg = toSpeedTestConfig(n);
                        System.out.println("{\"idx\":" + idx + ",\"raw\":" + q(line)
                                + ",\"name\":" + q(n.name) + ",\"host\":" + q(n.host)
                                + ",\"port\":" + n.port + ",\"cfg\":" + cfg + "}");
                        idx++;
                    } catch (Exception ignored) {
                    }
                }
            } catch (Exception e) {
                System.err.println("batch failed: " + e);
            }
            return;
        }
        Node n = parseNode(args[0]);
        if (n != null) {
            System.err.println(n.protocol + " " + n.host + ":" + n.port + " " + n.name + " net=" + n.net + " sec=" + n.security);
        }
        System.out.println(toXrayConfig(args[0]));
    }
}
