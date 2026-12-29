package com.dsh.novaproxy;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.net.VpnService;
import android.os.Build;
import android.os.ParcelFileDescriptor;
import android.provider.Settings;
import android.util.Base64;
import android.util.Log;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import com.dsh.novaproxy.ghaccel.GithubDns;

import go.Seq;
import libv2ray.CoreCallbackHandler;
import libv2ray.CoreController;
import libv2ray.Libv2ray;

public class ProxyVpnService extends VpnService {
    private static final String TAG = "NovaProxy";
    private static final String CHANNEL = "nova_proxy";
    public static final String ACTION_START = "com.dsh.novaproxy.action.START";
    public static final String ACTION_STOP = "com.dsh.novaproxy.action.STOP";
    public static final String ACTION_STATE = "com.dsh.novaproxy.action.STATE";
    public static final String EXTRA_LINK = "link";
    public static final String EXTRA_RUNNING = "running";
    public static final String EXTRA_MESSAGE = "message";

    private static volatile boolean running;
    private static volatile String activeLink;
    private ParcelFileDescriptor tun;
    private CoreController controller;
    private Thread worker;
    private GithubDns githubDns;
    private static volatile GithubDns activeDns;
    private static volatile boolean starting;

    public static boolean isStarting() { return starting; }

    public static boolean isGithubActive() {
        GithubDns dns = activeDns;
        return running && dns != null && dns.isOpen();
    }

    public static boolean isRunning() {
        return running;
    }

    public static String getActiveLink() {
        return activeLink;
    }

    private final CoreCallbackHandler callback = new CoreCallbackHandler() {
        @Override public long onEmitStatus(long p0, String p1) {
            Log.i(TAG, "core: " + p1);
            return 0;
        }
        @Override public long shutdown() {
            Log.i(TAG, "core shutdown");
            return 0;
        }
        @Override public long startup() {
            Log.i(TAG, "core startup");
            return 0;
        }
    };

    @Override public void onCreate() {
        super.onCreate();
        createChannel();
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            NotificationChannel ch = new NotificationChannel(CHANNEL, "Nova 代理", NotificationManager.IMPORTANCE_LOW);
            ch.setDescription("代理运行状态");
            nm.createNotificationChannel(ch);
        }
    }

    @SuppressWarnings("deprecation")
    private void showNotification(String text) {
        Intent i = new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent pi = PendingIntent.getActivity(this, 0, i,
                Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE : PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL) : new Notification.Builder(this);
        b.setSmallIcon(android.R.drawable.stat_sys_download)
                .setContentTitle("Nova 代理")
                .setContentText(text)
                .setContentIntent(pi)
                .setOngoing(true);
        startForeground(1, b.build());
    }

    @Override public synchronized int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null || ACTION_STOP.equals(intent.getAction())) {
            stopCore();
            stopSelf();
            return START_NOT_STICKY;
        }
        final String link = intent.getStringExtra(EXTRA_LINK);
        if (link == null || link.isEmpty()) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (worker != null) stopCore(false);
        starting = true;
        activeLink = link;
        showNotification("正在启动…");
        worker = new Thread(() -> startCore(link), "nova-core-start");
        worker.start();
        return START_NOT_STICKY;
    }

    private void startCore(String link) {
        try {
            ProxyConfig.Node n = ProxyConfig.parseNode(link);
            if (n == null || !n.supported) throw new Exception("节点解析失败");
            if (!isIp(n.host)) {
                try {
                    InetAddress[] addrs = InetAddress.getAllByName(n.host);
                    for (InetAddress a : addrs) {
                        if (a instanceof Inet4Address) { n.address = a.getHostAddress(); break; }
                    }
                } catch (Exception e) {
                    Log.w(TAG, "resolve failed: " + n.host);
                }
            }
            boolean githubAccel = getSharedPreferences("nova", MODE_PRIVATE).getBoolean("github_accel", false);
            int dnsPort;
            synchronized (this) {
                if (Thread.currentThread() != worker) return;
                if (githubAccel) githubDns = GithubDns.start(this);
                dnsPort = githubAccel ? githubDns.port() : 0;
            }
            String config = ProxyConfig.toXrayConfig(n, dnsPort);

            Builder b = new Builder();
            b.setSession("Nova 代理");
            b.setMtu(1500);
            b.addAddress("10.10.14.1", 30);
            b.addRoute("0.0.0.0", 0);
            b.addDnsServer("1.1.1.1");
            b.addDnsServer("8.8.8.8");
            try { b.addDisallowedApplication(getPackageName()); } catch (Exception ignored) {}
            java.util.Set<String> directApps = AppRouting.direct(
                    getSharedPreferences("nova", MODE_PRIVATE), AppRouting.installed(this));
            for (String pkg : directApps) {
                try {
                    b.addDisallowedApplication(pkg);
                } catch (android.content.pm.PackageManager.NameNotFoundException ignored) {
                    // Keep saved choices for temporarily uninstalled applications.
                }
            }
            synchronized (this) {
                if (Thread.currentThread() != worker) return;
                ParcelFileDescriptor pfd = b.establish();
                if (pfd == null) throw new Exception("VPN 建立失败（未授权或系统拒绝）");
                tun = pfd;

                initCoreEnvironment(this);
                controller = Libv2ray.newCoreController(callback);
                controller.startLoop(config, pfd.getFd());
                activeDns = githubDns;
                running = true;
                starting = false;
                showNotification("已连接 · " + n.label());
                broadcast(true, "已连接：" + n.label());
                Log.i(TAG, "started: " + n.label());
            }
        } catch (Throwable t) {
            synchronized (this) {
                if (Thread.currentThread() != worker) return;
                Log.e(TAG, "start failed", t);
                stopCore(false);
                broadcast(false, "启动失败：" + t.getMessage());
                stopSelf();
            }
        }
    }

    private static boolean isIp(String h) {
        return h != null && (h.contains(":") || h.matches("\\d{1,3}(\\.\\d{1,3}){3}"));
    }

    private void stopCore() { stopCore(true); }

    private synchronized void stopCore(boolean notify) {
        starting = false;
        activeDns = null;
        worker = null;
        if (githubDns != null) {
            githubDns.close();
            githubDns = null;
        }
        running = false;
        activeLink = null;
        if (controller != null) {
            try { controller.stopLoop(); } catch (Throwable t) { Log.w(TAG, "stopLoop", t); }
            controller = null;
        }
        if (tun != null) {
            try { tun.close(); } catch (Exception ignored) {}
            tun = null;
        }
        if (notify) broadcast(false, "已断开");
    }

    private void broadcast(boolean on, String msg) {
        Intent i = new Intent(ACTION_STATE).setPackage(getPackageName());
        i.putExtra(EXTRA_RUNNING, on);
        i.putExtra(EXTRA_MESSAGE, msg == null ? "" : msg);
        sendBroadcast(i);
    }

    @Override public void onRevoke() {
        stopCore();
        stopSelf();
        super.onRevoke();
    }

    @Override public void onDestroy() {
        stopCore(worker != null);
        stopForeground(true);
        super.onDestroy();
    }

    public static void initCoreEnvironment(Context context) {
        Seq.setContext(context.getApplicationContext());
        Libv2ray.initCoreEnv(context.getDir("assets", Context.MODE_PRIVATE).getAbsolutePath(), xudpKey(context));
    }

    private static String xudpKey(Context context) {
        try {
            byte[] id = Settings.Secure.getString(context.getContentResolver(), Settings.Secure.ANDROID_ID)
                    .getBytes(StandardCharsets.UTF_8);
            byte[] key = new byte[32];
            System.arraycopy(id, 0, key, 0, Math.min(id.length, 32));
            return Base64.encodeToString(key, Base64.NO_PADDING | Base64.URL_SAFE);
        } catch (Exception e) {
            return "";
        }
    }
}
