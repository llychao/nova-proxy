package com.dsh.novaproxy;

public class ConnectionCardTest {
    public static void main(String[] args) {
        String link = "trojan://test@192.0.2.1:443#Current";
        ConnectionCard idle = new ConnectionCard(false, false, false, link);
        if (!idle.title.equals("未连接") || idle.node != null) throw new AssertionError();
        ConnectionCard dns = new ConnectionCard(false, true, true, link);
        if (!dns.badge.equals("仅 DNS") || dns.node != null || !dns.title.contains("GitHub"))
            throw new AssertionError();
        for (boolean github : new boolean[]{false, true}) {
            ConnectionCard proxy = new ConnectionCard(true, false, github, link);
            if (!proxy.node.raw.equals(link) || !proxy.node.label().equals("Current")
                    || proxy.badge.contains("GitHub") != github) throw new AssertionError();
        }
        if (new ConnectionCard(true, false, true, null).node != null) throw new AssertionError();
    }
}
