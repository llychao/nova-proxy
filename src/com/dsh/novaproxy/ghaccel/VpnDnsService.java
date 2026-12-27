package com.dsh.novaproxy.ghaccel;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.net.VpnService;
import android.os.Build;
import android.os.ParcelFileDescriptor;
import android.system.Os;
import android.system.OsConstants;
import android.system.StructPollfd;

import java.io.ByteArrayOutputStream;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.Socket;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 仅接管 DNS 的 VpnService：
 * - 只添加 10.111.0.2/32 路由，其他 IP 流量不经过 VPN；
 * - 对 GitHub 域名返回优选 IP，其他域名转发给上游 DNS。
 */
public class VpnDnsService extends VpnService {
    static final String VPN_ADDR = "10.111.0.1";
    static final String DNS_ADDR = "10.111.0.2";
    private static final String CHANNEL_ID = "ghaccel";
    private static final String[] UPSTREAMS = {"223.5.5.5", "119.29.29.29"};

    public static final String ACTION_STATE = "com.dsh.novaproxy.ghaccel.STATE";
    public static final String ACTION_STOP = "com.dsh.novaproxy.ghaccel.STOP";
    public static final String EXTRA_RUNNING = "running";
    public static final String EXTRA_MESSAGE = "message";
    private static volatile VpnDnsService sInstance;
    private volatile boolean established;
    private final IpPool pool = new IpPool();
    static final AtomicLong dnsTotal = new AtomicLong();
    static final AtomicLong dnsAccel = new AtomicLong();
    static final AtomicLong dnsForward = new AtomicLong();
    static final AtomicLong dnsFail = new AtomicLong();

    private volatile FileOutputStream tunOut;
    private volatile boolean running;
    private volatile Thread tunnelThread;
    private ExecutorService dnsPool;


    private static final ThreadFactory DAEMON = new ThreadFactory() {
        private final AtomicInteger n = new AtomicInteger(1);
        public Thread newThread(Runnable r) {
            Thread t = new Thread(r, "ghaccel-dns-" + n.getAndIncrement());
            t.setDaemon(true);
            return t;
        }
    };

    public static String fetchGithubText(String url) {
        VpnDnsService service = sInstance;
        if (service == null || !service.running || !service.established
                || !url.startsWith("https://raw.githubusercontent.com/")) return null;
        return new NetUtils(service.pool).fetchText(service, url, 6000);
    }

    public static boolean isRunning() {
        VpnDnsService service = sInstance;
        return service != null && service.established;
    }

    public static boolean isBusy() {
        VpnDnsService service = sInstance;
        return service != null && service.tunnelThread != null
                && (!service.running || !service.established);
    }

    static void protectSocket(Socket s) {
        VpnDnsService inst = sInstance;
        if (inst != null) {
            try { inst.protect(s); } catch (Exception ignored) {}
        }
    }

    public static void stop() {
        VpnDnsService service = sInstance;
        if (service != null) service.shutdown();
    }

    static void protectSocket(DatagramSocket s) {
        VpnDnsService inst = sInstance;
        if (inst != null) {
            try { inst.protect(s); } catch (Exception ignored) {}
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        sInstance = this;
        createChannel();
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm != null) {
                NotificationChannel ch = new NotificationChannel(CHANNEL_ID, "GitHub 加速", NotificationManager.IMPORTANCE_LOW);
                ch.setDescription("GitHub DNS 加速服务运行状态");
                nm.createNotificationChannel(ch);
            }
        }
    }

    private void broadcastState(boolean on, String msg) {
        Intent i = new Intent(ACTION_STATE).setPackage(getPackageName());
        i.putExtra(EXTRA_RUNNING, on);
        i.putExtra(EXTRA_MESSAGE, msg == null ? "" : msg);
        sendBroadcast(i);
    }

    private Notification buildNotification() {
        Intent intent = new Intent(this, com.dsh.novaproxy.MainActivity.class);
        int flag = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flag |= PendingIntent.FLAG_IMMUTABLE;
        PendingIntent pi = PendingIntent.getActivity(this, 0, intent, flag);
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) {
            b = new Notification.Builder(this, CHANNEL_ID);
        } else {
            b = new Notification.Builder(this);
        }
        b.setSmallIcon(android.R.drawable.stat_sys_download)
                .setContentTitle("GitHub 加速运行中")
                .setContentText("仅接管 GitHub 域名的 DNS 解析")
                .setContentIntent(pi)
                .setOngoing(true)
                .setCategory(Notification.CATEGORY_SERVICE);
        return b.build();
    }

    @Override
    public synchronized int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            shutdown();
            return START_NOT_STICKY;
        }
        if (tunnelThread != null || sInstance != this) return START_NOT_STICKY;
        running = true;
        dnsTotal.set(0);
        dnsAccel.set(0);
        dnsForward.set(0);
        dnsFail.set(0);
        startForeground(1, buildNotification());
        dnsPool = Executors.newFixedThreadPool(8, DAEMON);
        tunnelThread = new Thread(this::runTunnel, "ghaccel-tun");
        tunnelThread.start();
        return START_NOT_STICKY;
    }

    private void runTunnel() {
        ParcelFileDescriptor vpnFd = null;
        String failure = null;
        try {
            if (!running) return;
            Builder b = new Builder();
            b.setSession("GitHub DNS 加速");
            b.addAddress(VPN_ADDR, 30);
            b.addDnsServer(DNS_ADDR);
            b.addRoute(DNS_ADDR, 32);
            b.setMtu(1500);
            b.setBlocking(false);
            if (Build.VERSION.SDK_INT >= 29) b.setMetered(false);
            try {
                b.addDisallowedApplication(getPackageName());
            } catch (Exception ignored) {}
            Intent cfg = new Intent(this, com.dsh.novaproxy.MainActivity.class);
            int flag = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= 23) flag |= PendingIntent.FLAG_IMMUTABLE;
            b.setConfigureIntent(PendingIntent.getActivity(this, 0, cfg, flag));
            if (!running) return;
            vpnFd = b.establish();
            if (vpnFd == null) throw new IOException("VPN 未授权");
            FileInputStream tunIn = new FileInputStream(vpnFd.getFileDescriptor());
            synchronized (this) {
                if (!running || sInstance != this) return;
                tunOut = new FileOutputStream(vpnFd.getFileDescriptor());
                pool.bootstrapAsync(this);
                established = true;
                broadcastState(true, "GitHub 加速已开启（仅 DNS）");
            }
            LogBus.log("VPN 已启动：仅接管 DNS，其他网站直连不受影响");
            byte[] buf = new byte[32767];
            StructPollfd pfd = new StructPollfd();
            pfd.fd = vpnFd.getFileDescriptor();
            pfd.events = (short) OsConstants.POLLIN;
            StructPollfd[] pfds = new StructPollfd[]{pfd};
            while (running && sInstance == this) {
                int ready;
                try {
                    ready = Os.poll(pfds, 250);
                } catch (Exception e) {
                    if (running) LogBus.log("隧道轮询异常: " + e.getMessage());
                    break;
                }
                if (ready <= 0) continue;
                if ((pfd.revents & (OsConstants.POLLERR | OsConstants.POLLHUP | OsConstants.POLLNVAL)) != 0) break;
                int len;
                try {
                    len = tunIn.read(buf);
                } catch (IOException e) {
                    if (running) LogBus.log("隧道读取结束: " + e.getMessage());
                    break;
                }
                if (len <= 0) break;
                handlePacket(buf, len);
            }
        } catch (Exception e) {
            if (running) failure = "GitHub 加速异常：" + e.getMessage();
        } finally {
            if (running && failure == null) failure = "GitHub 加速隧道中断";
            shutdown();
            pool.close();
            // Only the tunnel owner releases the descriptor, even if stop raced establish().
            if (vpnFd != null) {
                try {
                    java.io.FileDescriptor descriptor = vpnFd.getFileDescriptor();
                    vpnFd.close();
                    if (descriptor.valid()) failure = "VPN 接口仍有效，请检查系统 VPN 状态";
                } catch (IOException e) {
                    failure = "VPN 接口关闭异常，请检查系统 VPN 状态";
                }
            }
            synchronized (this) {
                established = false;
                if (sInstance == this) {
                    stopForeground(true);
                    sInstance = null;
                    stopSelf();
                    broadcastState(false, failure == null ? "GitHub 加速已停止" : failure);
                }
            }
        }
    }

    private void handlePacket(byte[] buf, int len) {
        if (len < 28) return;
        if ((buf[0] & 0xf0) != 0x40) return; // 只处理 IPv4
        int ihl = (buf[0] & 0x0f) * 4;
        if (ihl < 20 || len < ihl + 8) return;
        if ((buf[9] & 0xff) != 17) return; // UDP
        int srcIp = ipToInt(buf, 12);
        int dstIp = ipToInt(buf, 16);
        int srcPort = u16(buf, ihl);
        int dstPort = u16(buf, ihl + 2);
        if (dstPort != 53) return;
        int udpLen = u16(buf, ihl + 4);
        int off = ihl + 8;
        int dlen = udpLen - 8;
        if (dlen <= 0 || off + dlen > len) return;
        final byte[] dns = Arrays.copyOfRange(buf, off, off + dlen);
        final int cIp = srcIp;
        final int cPort = srcPort;
        final int sIp = dstIp;
        final int sPort = dstPort;
        try {
            dnsPool.execute(() -> processDns(dns, cIp, cPort, sIp, sPort));
        } catch (Exception ignored) {}
    }

    private void processDns(byte[] query, int clientIp, int clientPort, int serverIp, int serverPort) {
        try {
            byte[] resp = resolveDns(query);
            if (resp == null) return;
            byte[] pkt = buildUdpPacket(serverIp, serverPort, clientIp, clientPort, resp);
            FileOutputStream out = tunOut;
            if (!running || out == null) return;
            synchronized (out) {
                out.write(pkt);
            }
        } catch (Exception e) {
            dnsFail.incrementAndGet();
            LogBus.log("DNS 处理失败: " + e.getMessage());
        }
    }

    private byte[] resolveDns(byte[] q) {
        if (q.length < 12) return null;
        int qd = DohClient.u16(q, 4);
        if (qd < 1) return null;
        String name = DohClient.readName(q, 12);
        int qEnd = DohClient.skipName(q, 12) + 4;
        if (qEnd > q.length) return null;
        int qtype = DohClient.u16(q, qEnd - 4);
        dnsTotal.incrementAndGet();
        boolean target = pool.isTarget(name);
        if (target && qtype == 1) {
            List<String> ips = pool.getIps(name, true);
            if (ips == null || ips.isEmpty()) {
                dnsFail.incrementAndGet();
                LogBus.log("加速失败：" + name + " 暂无可用 IP");
                return buildErrorResponse(q, qEnd, 2);
            }
            dnsAccel.incrementAndGet();
            return buildAddressResponse(q, qEnd, ips);
        }
        if (target && (qtype == 28 || qtype == 64 || qtype == 65)) {
            // AAAA/HTTPS/SVCB：返回空答案，避免走 IPv6 或 ECH 引起超时
            dnsAccel.incrementAndGet();
            return buildEmptyResponse(q, qEnd);
        }
        byte[] resp = forwardUpstream(q);
        if (resp == null) {
            dnsFail.incrementAndGet();
            return buildErrorResponse(q, qEnd, 2);
        }
        dnsForward.incrementAndGet();
        return resp;
    }

    private byte[] forwardUpstream(byte[] q) {
        for (String server : UPSTREAMS) {
            DatagramSocket ds = null;
            try {
                ds = pool.sockets.track(new DatagramSocket());
                protectSocket(ds);
                ds.setSoTimeout(2000);
                InetAddress addr = InetAddress.getByName(server);
                ds.send(new DatagramPacket(q, q.length, addr, 53));
                byte[] buf = new byte[4096];
                DatagramPacket p = new DatagramPacket(buf, buf.length);
                ds.receive(p);
                return Arrays.copyOf(p.getData(), p.getLength());
            } catch (Exception ignored) {
            } finally {
                if (ds != null) {
                    ds.close();
                    pool.sockets.forget(ds);
                }
            }
        }
        return null;
    }

    private static int respFlags(byte[] q) {
        return (DohClient.u16(q, 2) & 0x0100) | 0x8080;
    }

    private static byte[] buildHeader(byte[] q, int qEnd, int flags, int ancount) {
        byte[] out = new byte[12 + (qEnd - 12)];
        System.arraycopy(q, 0, out, 0, 12);
        put16(out, 2, flags);
        put16(out, 4, 1);
        put16(out, 6, ancount);
        put16(out, 8, 0);
        put16(out, 10, 0);
        System.arraycopy(q, 12, out, 12, qEnd - 12);
        return out;
    }

    static byte[] buildEmptyResponse(byte[] q, int qEnd) {
        return buildHeader(q, qEnd, respFlags(q), 0);
    }

    static byte[] buildErrorResponse(byte[] q, int qEnd, int rcode) {
        return buildHeader(q, qEnd, respFlags(q) | (rcode & 0x0f), 0);
    }

    static byte[] buildAddressResponse(byte[] q, int qEnd, List<String> ips) {
        java.util.ArrayList<byte[]> addrs = new java.util.ArrayList<>();
        for (String s : ips) {
            if (addrs.size() >= 4) break;
            byte[] ip = ipBytes(s);
            if (ip != null) addrs.add(ip);
        }
        int an = addrs.size();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] hdr = new byte[12];
        System.arraycopy(q, 0, hdr, 0, 12);
        put16(hdr, 2, respFlags(q));
        put16(hdr, 4, 1);
        put16(hdr, 6, an);
        put16(hdr, 8, 0);
        put16(hdr, 10, 0);
        try { out.write(hdr); } catch (IOException ignored) {}
        out.write(q, 12, qEnd - 12);
        for (byte[] ip : addrs) {
            out.write(0xc0); out.write(0x0c); // 指向问题区名字
            out.write(0x00); out.write(0x01); // A
            out.write(0x00); out.write(0x01); // IN
            out.write(0x00); out.write(0x00); out.write(0x00); out.write(30); // TTL 30
            out.write(0x00); out.write(0x04);
            out.write(ip, 0, 4);
        }
        return out.toByteArray();
    }

    private static byte[] buildUdpPacket(int srcIp, int srcPort, int dstIp, int dstPort, byte[] payload) {
        int udpLen = 8 + payload.length;
        int total = 20 + udpLen;
        byte[] p = new byte[total];
        p[0] = 0x45;
        p[1] = 0;
        put16(p, 2, total);
        put16(p, 4, 0);
        put16(p, 6, 0x4000); // DF
        p[8] = 64;
        p[9] = 17;
        put32(p, 12, srcIp);
        put32(p, 16, dstIp);
        int sum = 0;
        for (int i = 0; i < 20; i += 2) sum += u16(p, i);
        while ((sum >> 16) != 0) sum = (sum & 0xffff) + (sum >> 16);
        put16(p, 10, (~sum) & 0xffff);
        // UDP
        int u = 20;
        put16(p, u, srcPort);
        put16(p, u + 2, dstPort);
        put16(p, u + 4, udpLen);
        put16(p, u + 6, 0);
        System.arraycopy(payload, 0, p, u + 8, payload.length);
        // UDP 校验和（伪首部）
        int us = 0;
        us += (srcIp >> 16) & 0xffff;
        us += srcIp & 0xffff;
        us += (dstIp >> 16) & 0xffff;
        us += dstIp & 0xffff;
        us += 17;
        us += udpLen;
        int udpEnd = u + udpLen;
        for (int i = u; i < udpEnd; i += 2) {
            int hi = p[i] & 0xff;
            int lo = (i + 1 < udpEnd) ? (p[i + 1] & 0xff) : 0;
            us += (hi << 8) | lo;
        }
        while ((us >> 16) != 0) us = (us & 0xffff) + (us >> 16);
        int csum = (~us) & 0xffff;
        if (csum == 0) csum = 0xffff;
        put16(p, u + 6, csum);
        return p;
    }

    private static byte[] ipBytes(String ip) {
        if (ip == null) return null;
        String[] s = ip.split("\\.");
        if (s.length != 4) return null;
        try {
            byte[] b = new byte[4];
            for (int i = 0; i < 4; i++) {
                int v = Integer.parseInt(s[i]);
                if (v < 0 || v > 255) return null;
                b[i] = (byte) v;
            }
            return b;
        } catch (Exception e) {
            return null;
        }
    }

    private static int ipToInt(byte[] b, int off) {
        return ((b[off] & 0xff) << 24) | ((b[off + 1] & 0xff) << 16)
                | ((b[off + 2] & 0xff) << 8) | (b[off + 3] & 0xff);
    }

    private static int u16(byte[] b, int off) {
        return ((b[off] & 0xff) << 8) | (b[off + 1] & 0xff);
    }

    private static void put16(byte[] b, int off, int v) {
        b[off] = (byte) ((v >> 8) & 0xff);
        b[off + 1] = (byte) (v & 0xff);
    }

    private static void put32(byte[] b, int off, int v) {
        b[off] = (byte) ((v >> 24) & 0xff);
        b[off + 1] = (byte) ((v >> 16) & 0xff);
        b[off + 2] = (byte) ((v >> 8) & 0xff);
        b[off + 3] = (byte) (v & 0xff);
    }

    private synchronized void shutdown() {
        if (tunnelThread == null) {
            if (sInstance == this) sInstance = null;
            stopSelf();
            return;
        }
        if (!running) return;
        running = false;
        tunOut = null;
        dnsPool.shutdownNow();
        if (Thread.currentThread() != tunnelThread) tunnelThread.interrupt();
    }

    @Override
    public void onRevoke() {
        LogBus.log("VPN 被系统或其它应用撤销");
        shutdown();
        super.onRevoke();
    }

    @Override
    public void onDestroy() {
        shutdown();
        super.onDestroy();
    }
}
