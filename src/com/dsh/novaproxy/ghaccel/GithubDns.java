package com.dsh.novaproxy.ghaccel;

import android.content.Context;
import java.util.List;
import java.util.Map;

/** Public bridge from Nova proxy to the ported gh-accel DNS pool. */
public final class GithubDns {
    private static final String[] CORE_HOSTS = {"github.com", "api.github.com", "raw.githubusercontent.com", "gist.github.com"};

    private GithubDns() {}

    public static void warmup(Context c) {
        IpPool.INSTANCE.bootstrapAsync(c);
    }

    public static Map<String, List<String>> snapshot(long waitMs) {
        long deadline = System.currentTimeMillis() + Math.max(0, waitMs);
        while (System.currentTimeMillis() < deadline) {
            if (IpPool.INSTANCE.allReady(CORE_HOSTS)) break;
            try { Thread.sleep(60); } catch (InterruptedException e) { Thread.currentThread().interrupt(); break; }
        }
        return IpPool.INSTANCE.exportHosts();
    }
}
