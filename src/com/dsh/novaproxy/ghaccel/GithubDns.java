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
    private final Lookup lookup;
    private final ThreadPoolExecutor workers = new ThreadPoolExecutor(4, 4, 0,
            TimeUnit.SECONDS, new ArrayBlockingQueue<>(32), new ThreadPoolExecutor.DiscardPolicy());

    public static GithubDns start(Context context) throws IOException {
        IpPool.INSTANCE.bootstrapAsync(context);
        return new GithubDns(host -> IpPool.INSTANCE.getIps(host, true));
    }

    GithubDns(Lookup lookup) throws IOException {
        this.lookup = lookup;
        socket = new DatagramSocket(0, InetAddress.getByName("127.0.0.1"));
        new Thread(this::receive, "nova-github-dns").start();
    }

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
                workers.execute(() -> answer(query, packet));
            } catch (IOException e) {
                close();
            }
        }
    }

    private void answer(byte[] query, DatagramPacket packet) {
        if (query.length < 17 || (query[2] & 0xf8) != 0 || DohClient.u16(query, 4) != 1) return;
        int end = DohClient.skipName(query, 12) + 4;
        if (end > query.length || DohClient.u16(query, end - 2) != 1) return;
        String host = DohClient.readName(query, 12);
        if (!IpPool.INSTANCE.isTarget(host)) return;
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
    }
}
