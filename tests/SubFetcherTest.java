package com.dsh.novaproxy;

import java.net.SocketTimeoutException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public final class SubFetcherTest {
    private static final String NODE = "trojan://demo@192.0.2.1:443";

    public static void main(String[] args) throws Exception {
        for (String[] preset : SubFetcher.PRESET_SUBS) {
            String url = preset[1];
            List<String> calls = new ArrayList<>();
            String data = SubFetcher.fetch(url, true, true, (source, route) -> {
                calls.add(route + " " + source);
                if (route == SubFetcher.Route.PROXY) throw new SocketTimeoutException();
                if (route == SubFetcher.Route.DIRECT) return "<html>https://example.org</html>";
                if (source.startsWith("https://ghproxy.net/")) throw new SubFetcher.Failure("HTTP 503");
                return NODE;
            });
            if (!data.equals(NODE) || !calls.equals(Arrays.asList("PROXY " + url, "DIRECT " + url,
                    "MIRROR https://ghproxy.net/" + url, "MIRROR https://gh-proxy.com/" + url)))
                throw new AssertionError(calls);
            SubFetcher.fetch(url, false, true, (source, route) -> {
                if (route != SubFetcher.Route.ACCELERATED) throw new AssertionError(route);
                return NODE;
            });
            SubFetcher.fetch(url, false, false, (source, route) -> {
                if (route != SubFetcher.Route.DIRECT) throw new AssertionError(route);
                return NODE;
            });
            String custom = url + "?token=private";
            try {
                SubFetcher.fetch(custom, true, true, (source, route) -> {
                    if (!custom.equals(source) || route != SubFetcher.Route.DIRECT)
                        throw new AssertionError("Private URL forwarded");
                    throw new java.net.UnknownHostException(custom);
                });
                throw new AssertionError("Expected failure");
            } catch (SubFetcher.Failure expected) {
                if (!expected.getMessage().equals("域名解析失败")) throw new AssertionError();
            }
        }
    }
}
