package com.dsh.novaproxy.ghaccel;

import com.dsh.novaproxy.ProxyConfig;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.SocketTimeoutException;
import java.util.Collections;
import java.util.concurrent.atomic.AtomicInteger;

public class GithubDnsTest {
    static byte[] query(int port, String host, int type) throws Exception {
        try (DatagramSocket client = new DatagramSocket()) {
            client.setSoTimeout(1000);
            byte[] bytes = DohClient.buildQuery(host, type);
            client.send(new DatagramPacket(bytes, bytes.length, InetAddress.getByName("127.0.0.1"), port));
            DatagramPacket reply = new DatagramPacket(new byte[512], 512);
            client.receive(reply);
            return java.util.Arrays.copyOf(reply.getData(), reply.getLength());
        }
    }

    public static void main(String[] args) throws Exception {
        AtomicInteger last = new AtomicInteger();
        try (GithubDns dns = new GithubDns(host ->
                Collections.singletonList("192.0.2." + last.incrementAndGet()))) {
            ProxyConfig.Node n = ProxyConfig.parseNode("trojan://test@192.0.2.10:443");
            String config = ProxyConfig.toXrayConfig(n, dns.port());
            if (ProxyConfig.toXrayConfig(n).contains("dns-out")) throw new AssertionError();
            for (String suffix : IpPool.DEFAULT_SUFFIXES) {
                if (!config.contains("\"domain:" + suffix + "\"")) throw new AssertionError(suffix);
            }
            if (args.length > 0) {
                System.out.println(config);
                System.in.read();
                return;
            }
            for (int i = 1; i <= 2; i++) {
                byte[] r = query(dns.port(), "raw.githubusercontent.com", 1);
                if (r[r.length - 1] != i || DohClient.u16(r, 6) != 1) throw new AssertionError();
            }
            if (DohClient.u16(query(dns.port(), "github.com", 28), 6) != 0) throw new AssertionError();
            try {
                query(dns.port(), "notgithub.com", 1);
                throw new AssertionError("Unexpected DNS response");
            } catch (SocketTimeoutException expected) {}
        }
    }
}
