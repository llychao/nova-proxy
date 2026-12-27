package com.dsh.novaproxy.ghaccel;

import android.content.Context;
import java.io.Closeable;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Loopback DNS upstream used only by Xray's GitHub domain rules. */
public final class GithubDns implements Closeable {
    interface Lookup {
        List<String> addresses(String host);
    }

    private final DatagramSocket socket;
    private final Thread receiver;
    private final Lookup lookup;
    private final IpPool pool = new IpPool();
    private final ThreadPoolExecutor workers = new ThreadPoolExecutor(4, 4, 0,
            TimeUnit.SECONDS, new ArrayBlockingQueue<>(32), new ThreadPoolExecutor.DiscardPolicy());

    public static GithubDns start(Context context) throws IOException {
        GithubDns dns = new GithubDns(null);
        try {
            dns.pool.bootstrapAsync(context);
            return dns;
        } catch (RuntimeException e) {
            dns.close();
            throw e;
        }
    }

    GithubDns(Lookup lookup) throws IOException {
        this.lookup = lookup != null ? lookup : host -> pool.getIps(host, true);
        socket = new DatagramSocket(0, InetAddress.getByName("127.0.0.1"));
        receiver = new Thread(this::receive, "nova-github-dns");
        receiver.start();
    }

    public boolean isOpen() { return !socket.isClosed(); }

    public int port() {
        return socket.getLocalPort();
    }

    private void receive() {
        byte[] buffer = new byte[4096];
        while (!socket.isClosed()) {
            DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
            try {
                socket.receive(packet);
                byte[] query = Arrays.copyOf(buffer, packet.getLength());
                workers.submit(() -> answer(query, packet));
            } catch (IOException e) {
                if (!socket.isClosed()) close();
                return;
            }
        }
    }

    private void answer(byte[] query, DatagramPacket packet) {
        if (query.length < 17 || (query[2] & 0xf8) != 0 || DohClient.u16(query, 4) != 1) return;
        int end = DohClient.skipName(query, 12) + 4;
        if (end > query.length || DohClient.u16(query, end - 2) != 1) return;
        String host = DohClient.readName(query, 12);
        if (!pool.isTarget(host)) return;
        byte[] response;
        if (DohClient.u16(query, end - 4) == 1) {
            List<String> ips = lookup.addresses(host);
            response = ips.isEmpty() ? VpnDnsService.buildErrorResponse(query, end, 2)
                    : VpnDnsService.buildAddressResponse(query, end, ips);
        } else {
            response = VpnDnsService.buildEmptyResponse(query, end);
        }
        try {
            socket.send(new DatagramPacket(response, response.length, packet.getSocketAddress()));
        } catch (IOException ignored) {
            // The VPN may have stopped while the pool was probing.
        }
    }

    @Override public void close() {
        socket.close();
        workers.shutdownNow();
        pool.close();
        // A blocked receive can retain the OS port until the reader exits.
        if (Thread.currentThread() != receiver) {
            try {
                receiver.join(500);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }
}
