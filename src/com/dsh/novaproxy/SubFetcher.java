package com.dsh.novaproxy;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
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

    static String fetch(String url) throws Exception {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(8000);
            c.setReadTimeout(15000);
            c.setInstanceFollowRedirects(true);
            c.setRequestProperty("User-Agent", "v2rayNG/1.9 NovaProxy/1.0");
            c.setRequestProperty("Accept", "*/*");
            int code = c.getResponseCode();
            if (code < 200 || code >= 300) throw new Exception("HTTP " + code);
            InputStream in = c.getInputStream();
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n, total = 0;
            while ((n = in.read(buf)) > 0) {
                total += n;
                if (total > 4 * 1024 * 1024) throw new Exception("订阅过大");
                bos.write(buf, 0, n);
            }
            in.close();
            String raw = new String(bos.toByteArray(), StandardCharsets.UTF_8);
            return decodeSubscription(raw);
        } finally {
            if (c != null) c.disconnect();
        }
    }
}
