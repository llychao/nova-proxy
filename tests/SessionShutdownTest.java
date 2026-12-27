package com.dsh.novaproxy.ghaccel;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.Socket;
import java.util.Collections;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

public class SessionShutdownTest {
    public static void main(String[] args) throws Exception {
        IpPool pool = new IpPool();
        Socket tcp = pool.sockets.connectSocket();
        DatagramSocket udp = pool.sockets.track(new DatagramSocket());
        pool.close();
        pool.close();
        if (!tcp.isClosed() || !udp.isClosed()) throw new AssertionError("Socket leak");
        try {
            pool.sockets.connectSocket();
            throw new AssertionError("Accepted late probe");
        } catch (IOException expected) {}

        for (int i = 0; i < 20; i++) {
            CountDownLatch entered = new CountDownLatch(1);
            CountDownLatch cancelled = new CountDownLatch(1);
            GithubDns dns = new GithubDns(host -> {
                entered.countDown();
                try {
                    Thread.sleep(5000);
                } catch (InterruptedException expected) {
                    cancelled.countDown();
                }
                return Collections.emptyList();
            });
            int port = dns.port();
            InetAddress loopback = InetAddress.getByName("127.0.0.1");
            try (DatagramSocket client = new DatagramSocket()) {
                byte[] q = DohClient.buildQuery("github.com", 1);
                client.send(new DatagramPacket(q, q.length, loopback, port));
                if (!entered.await(2, TimeUnit.SECONDS)) throw new AssertionError("Request missing");
            } finally {
                dns.close();
                dns.close();
            }
            if (dns.isOpen() || !cancelled.await(2, TimeUnit.SECONDS))
                throw new AssertionError("DNS worker survived shutdown");
            try (DatagramSocket rebound = new DatagramSocket(port, loopback)) {
                if (!rebound.isBound()) throw new AssertionError("DNS port still occupied");
            }
        }
    }
}
