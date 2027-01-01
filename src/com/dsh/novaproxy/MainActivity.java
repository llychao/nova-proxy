package com.dsh.novaproxy;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.app.Dialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.TextUtils;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.net.VpnService;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.Editable;
import android.text.TextWatcher;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.BaseAdapter;
import android.widget.AbsListView;
import android.widget.AdapterView;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;
import com.dsh.novaproxy.ghaccel.VpnDnsService;

import java.io.ByteArrayOutputStream;
import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.Socket;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import libv2ray.Libv2ray;
import org.json.JSONObject;

public class MainActivity extends Activity {
    private AppUpdates appUpdates;
    private final View.OnClickListener checkUpdates = new View.OnClickListener() {
        @Override public void onClick(View view) { appUpdates.check(true); }
    };

    private static final int REQ_VPN = 1001;
    private static final int REQ_GH_VPN = 1002;
    private static final String PREF_CUSTOM_SUBS = "custom_subs";
    private static final String SPEED_TEST_URL = "https://www.gstatic.com/generate_204";
    private static final int SPEED_TEST_THREADS = 16;
    private static final int SPEED_TCP_TIMEOUT_MS = 900;
    private static final int SPEED_TOTAL_TIMEOUT_SEC = 18;
    private static final int COMPACT_ROW_DP = 52;
    private static final int C_BG = 0xFF070D15;
    private static final int C_SURFACE = 0xFF101A27;
    private static final int C_SURFACE_HI = 0xFF162434;
    private static final int C_BORDER = 0xFF23364D;
    private static final int C_TEXT = 0xFFF1F6FD;
    private static final int C_MUTED = 0xFF8093AA;
    private static final int C_ACCENT = 0xFF5AA7FF;
    private static final int C_CYAN = 0xFF63E0FA;
    private static final int C_GREEN = 0xFF45D6A0;
    private static final int C_ROSE = 0xFFFF8092;
    private SharedPreferences prefs;
    private final List<SubOption> subOptions = new ArrayList<>();
    private TextView statusView, infoView, heroState, heroChip, nodeHeaderView, nodeCountView, clearBtn;
    private View heroDot;
    private TextView updateBtn, connectBtn, testBtn, backupBtn, manualBtn, speedBtn;
    private TextView githubAccelBtn;
    private LinearLayout githubSwitchCard;
    private Switch githubSwitch;
    private boolean githubSwitchSyncing;
    private boolean vpnPending;
    private ListView listView;
    private NodeAdapter adapter;
    private final List<ProxyConfig.Node> nodes = new ArrayList<>();
    private String selectedRaw = "";
    private boolean receiverRegistered;
    private int nodeGeneration;
    private boolean runningUiInitialized;
    private boolean runningUi;
    private boolean speedTesting;

    private final BroadcastReceiver stateReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            String action = intent == null ? null : intent.getAction();
            if (ProxyVpnService.ACTION_STATE.equals(action)) {
                boolean on = intent.getBooleanExtra(ProxyVpnService.EXTRA_RUNNING, false);
                String msg = intent.getStringExtra(ProxyVpnService.EXTRA_MESSAGE);
                if (on != ProxyVpnService.isRunning()) return;
                vpnPending = false;
                updateGithubUi();
                if (!on && msg != null && !msg.isEmpty()) statusView.setText(msg);
            } else if (VpnDnsService.ACTION_STATE.equals(action)) {
                if (intent.getBooleanExtra(VpnDnsService.EXTRA_RUNNING, false) != VpnDnsService.isRunning()) return;
                vpnPending = false;
                String msg = intent.getStringExtra(VpnDnsService.EXTRA_MESSAGE);
                updateGithubUi();
                if (msg != null && !msg.isEmpty()) statusView.setText(msg);
            }
        }
    };

    private int dp(int v) {
        return (int) (getResources().getDisplayMetrics().density * v + 0.5f);
    }

    private GradientDrawable rounded(int fill, int stroke, int radiusPx) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(radiusPx);
        if (stroke != 0) g.setStroke(dp(1), stroke);
        return g;
    }

    private GradientDrawable gradientBg(int[] colors, int stroke, int radiusPx) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR, colors);
        g.setCornerRadius(radiusPx);
        if (stroke != 0) g.setStroke(dp(1), stroke);
        return g;
    }

    private GradientDrawable circle(int fill) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(fill);
        return g;
    }

    private GradientDrawable primaryTileBg() {
        return gradientBg(new int[]{0xFF2E7CF6, 0xFF46C4FF}, 0x5549F0FF, dp(16));
    }

    private void applyTile(TextView b, Drawable bg, int textColor, int iconColor) {
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x5563E0FA), bg, null));
        b.setTextColor(textColor);
        Drawable[] ds = b.getCompoundDrawables();
        if (ds[1] != null) {
            Drawable top = ds[1].mutate();
            top.setTintList(ColorStateList.valueOf(iconColor));
            b.setCompoundDrawables(null, top, null, null);
        }
    }

    private void tileStyle(TextView b, int fill, int stroke, int textColor, int iconColor) {
        applyTile(b, rounded(fill, stroke, dp(16)), textColor, iconColor);
    }

    private TextView actionTile(String iconName, String label, int fill, int stroke,
                                int textColor, int iconColor) {
        TextView b = new TextView(this);
        b.setText(label);
        b.setTextSize(10f);
        if (Build.VERSION.SDK_INT >= 26) {
            b.setAutoSizeTextTypeUniformWithConfiguration(8, 11, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
        }
        b.setGravity(Gravity.CENTER);
        b.setMaxLines(1);
        b.setEllipsize(TextUtils.TruncateAt.END);
        b.setIncludeFontPadding(false);
        b.setLetterSpacing(0.01f);
        int rid = getResources().getIdentifier(iconName, "drawable", getPackageName());
        if (rid != 0) {
            b.setCompoundDrawablesWithIntrinsicBounds(0, rid, 0, 0);
        }
        b.setCompoundDrawablePadding(dp(7));
        b.setPadding(dp(2), dp(10), dp(2), dp(9));
        b.setMinHeight(dp(68));
        b.setClickable(true);
        b.setFocusable(true);
        tileStyle(b, fill, stroke, textColor, iconColor);
        return b;
    }

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        appUpdates = new AppUpdates(this);
        Window window = getWindow();
        window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
        int pageBg = C_BG;
        window.setStatusBarColor(pageBg);
        window.setNavigationBarColor(pageBg);
        window.getDecorView().setSystemUiVisibility(0);
        prefs = getSharedPreferences("nova", MODE_PRIVATE);
        buildUi();
        statusView.setText(ProxyVpnService.isRunning() ? "已连接" : "正在加载节点…");
        // 首帧先让界面亮起，节点加载与解析放到首帧之后并在后台线程完成，缩短冷启动等待。
        getWindow().getDecorView().post(() -> {
            if (!isFinishing()) loadInitialNodes();
        });
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(8), dp(16), dp(8));
        root.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xFF070D15, 0xFF0A1421}));

        // —— Hero 卡片：品牌、版本、连接状态、当前节点 ——
        FrameLayout hero = new FrameLayout(this);
        GradientDrawable heroBg = gradientBg(new int[]{0xFF101C2E, 0xFF0A1220}, 0xFF22374F, dp(24));
        hero.setBackground(heroBg);
        hero.setClipToOutline(true);
        ImageView heroImage = new ImageView(this);
        int heroBgId = getResources().getIdentifier("bg_hero", "drawable", getPackageName());
        if (heroBgId != 0) heroImage.setImageResource(heroBgId);
        heroImage.setScaleType(ImageView.ScaleType.CENTER_CROP);
        hero.addView(heroImage, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout heroContent = new LinearLayout(this);
        heroContent.setOrientation(LinearLayout.VERTICAL);
        heroContent.setPadding(dp(18), dp(15), dp(18), dp(15));

        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView title = new TextView(this);
        title.setText("NOVA");
        title.setTextSize(25);
        title.setTextColor(C_TEXT);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setLetterSpacing(0.16f);
        title.setIncludeFontPadding(false);
        titleRow.addView(title, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView titleCn = new TextView(this);
        titleCn.setText("代理");
        titleCn.setTextSize(13);
        titleCn.setTextColor(C_CYAN);
        titleCn.setLetterSpacing(0.04f);
        LinearLayout.LayoutParams cnLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cnLp.setMargins(dp(7), dp(4), 0, 0);
        titleRow.addView(titleCn, cnLp);

        titleRow.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));

        TextView checkApp = new TextView(this);
        checkApp.setText("检查更新");
        checkApp.setTextSize(10);
        checkApp.setTextColor(C_CYAN);
        checkApp.setGravity(Gravity.CENTER);
        checkApp.setSingleLine(true);
        checkApp.setPadding(dp(9), dp(4), dp(9), dp(4));
        checkApp.setBackground(new RippleDrawable(ColorStateList.valueOf(0x3363E0FA),
                rounded(0xFF112B42, 0xFF2B6287, dp(20)), null));
        checkApp.setOnClickListener(checkUpdates);
        checkApp.setFocusable(true);
        LinearLayout.LayoutParams checkLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        checkLp.rightMargin = dp(6);
        titleRow.addView(checkApp, checkLp);

        TextView versionView = new TextView(this);
        String versionName = "1.0.0";
        try {
            versionName = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (PackageManager.NameNotFoundException ignored) {
        }
        versionView.setText("v" + versionName);
        versionView.setTextSize(10);
        versionView.setTextColor(0xFFBBD9FF);
        versionView.setLetterSpacing(0.04f);
        versionView.setGravity(Gravity.CENTER);
        versionView.setBackground(rounded(0x1F8CC2FF, 0xFF33496B, dp(20)));
        versionView.setOnClickListener(checkUpdates);
        versionView.setContentDescription(versionView.getText() + "，检查更新");
        versionView.setPadding(dp(9), dp(4), dp(9), dp(4));
        titleRow.addView(versionView);
        heroContent.addView(titleRow);

        LinearLayout subtitleRow = new LinearLayout(this);
        subtitleRow.setOrientation(LinearLayout.HORIZONTAL);
        subtitleRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView tagline = new TextView(this);
        tagline.setText("XRAY CORE   ·   GLOBAL PROXY");
        tagline.setTextSize(8.5f);
        tagline.setTextColor(0xFF6F88A6);
        tagline.setLetterSpacing(0.14f);
        tagline.setSingleLine(true);
        tagline.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams tagLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tagLp.rightMargin = dp(6);
        subtitleRow.addView(tagline, tagLp);

        speedBtn = new TextView(this);
        speedBtn.setText("自动测速");
        speedBtn.setTextSize(10);
        speedBtn.setTextColor(C_CYAN);
        speedBtn.setLetterSpacing(0.04f);
        speedBtn.setGravity(Gravity.CENTER);
        speedBtn.setSingleLine(true);
        speedBtn.setPadding(dp(9), dp(4), dp(9), dp(4));
        speedBtn.setBackground(new RippleDrawable(ColorStateList.valueOf(0x3363E0FA),
                rounded(0xFF112B42, 0xFF2B6287, dp(20)), null));
        speedBtn.setClickable(true);
        speedBtn.setFocusable(true);
        LinearLayout.LayoutParams speedLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        subtitleRow.addView(speedBtn, speedLp);
        LinearLayout.LayoutParams subtitleLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        subtitleLp.topMargin = dp(4);
        heroContent.addView(subtitleRow, subtitleLp);

        LinearLayout stateRow = new LinearLayout(this);
        stateRow.setOrientation(LinearLayout.HORIZONTAL);
        stateRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams stateLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        stateLp.setMargins(0, dp(15), 0, 0);

        heroDot = new View(this);
        heroDot.setBackground(circle(0xFF586C84));
        LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(dp(9), dp(9));
        dotLp.setMargins(0, 0, dp(8), 0);
        stateRow.addView(heroDot, dotLp);

        heroState = new TextView(this);
        heroState.setText("未连接");
        heroState.setTextSize(16);
        heroState.setTextColor(C_TEXT);
        heroState.setTypeface(Typeface.DEFAULT_BOLD);
        heroState.setMaxLines(1);
        heroState.setEllipsize(TextUtils.TruncateAt.END);
        stateRow.addView(heroState, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        heroChip = new TextView(this);
        heroChip.setText("STANDBY");
        heroChip.setTextSize(10f);
        heroChip.setTextColor(0xFF839BB8);
        heroChip.setLetterSpacing(0.02f);
        heroChip.setPadding(dp(8), dp(3), dp(8), dp(3));
        heroChip.setBackground(rounded(0xFF162333, 0xFF29405C, dp(20)));
        stateRow.addView(heroChip);
        heroContent.addView(stateRow, stateLp);

        LinearLayout statusRow = new LinearLayout(this);
        statusRow.setOrientation(LinearLayout.HORIZONTAL);
        statusRow.setGravity(Gravity.CENTER_VERTICAL);
        statusView = new TextView(this);
        statusView.setText("未连接");
        statusView.setTextSize(11.5f);
        statusView.setTextColor(0xFFA9BCD2);
        statusView.setMaxLines(2);
        statusView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        statusRow.addView(statusView, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        testBtn = new TextView(this);
        testBtn.setText("测试连接");
        testBtn.setTextSize(9.5f);
        testBtn.setTextColor(0xFFAFC4DC);
        testBtn.setGravity(Gravity.CENTER);
        testBtn.setPadding(dp(8), dp(4), dp(8), dp(4));
        testBtn.setBackground(rounded(0xFF112B42, 0xFF2B6287, dp(14)));
        testBtn.setClickable(true);
        testBtn.setFocusable(true);
        testBtn.setEnabled(false);
        testBtn.setAlpha(0.45f);
        LinearLayout.LayoutParams statusTestLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        statusTestLp.setMargins(dp(8), 0, 0, 0);
        statusRow.addView(testBtn, statusTestLp);
        LinearLayout.LayoutParams statusLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        statusLp.setMargins(0, dp(5), 0, 0);
        heroContent.addView(statusRow, statusLp);

        infoView = new TextView(this);
        infoView.setTextSize(12f);
        infoView.setPadding(dp(12), dp(9), dp(12), dp(9));
        infoView.setBackground(rounded(0x77071220, 0x334D779E, dp(12)));
        infoView.setMaxLines(3);
        infoView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        infoView.setLineSpacing(0, 1.08f);
        LinearLayout.LayoutParams infoLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        infoLp.setMargins(0, dp(8), 0, 0);
        heroContent.addView(infoView, infoLp);

        hero.addView(heroContent);
        root.addView(hero, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // —— Nova 连接时的 GitHub 加速开关 ——
        githubSwitchCard = new LinearLayout(this);
        githubSwitchCard.setOrientation(LinearLayout.HORIZONTAL);
        githubSwitchCard.setGravity(Gravity.CENTER_VERTICAL);
        githubSwitchCard.setBackground(rounded(0xFF0E1926, 0xFF24384F, dp(16)));
        githubSwitchCard.setPadding(dp(14), dp(9), dp(10), dp(9));
        githubSwitchCard.setVisibility(View.GONE);
        LinearLayout ghTextCol = new LinearLayout(this);
        ghTextCol.setOrientation(LinearLayout.VERTICAL);
        TextView ghTitle = new TextView(this);
        ghTitle.setText("GitHub 加速");
        ghTitle.setTextSize(12.5f);
        ghTitle.setTextColor(C_TEXT);
        ghTitle.setTypeface(Typeface.DEFAULT_BOLD);
        ghTextCol.addView(ghTitle);
        TextView ghSub = new TextView(this);
        ghSub.setText("github.com · raw · api · 8 域名");
        ghSub.setTextSize(9.5f);
        ghSub.setTextColor(C_MUTED);
        TextUtils.TruncateAt ell = TextUtils.TruncateAt.END;
        ghSub.setEllipsize(ell);
        ghSub.setSingleLine(true);
        LinearLayout.LayoutParams ghSubLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ghSubLp.setMargins(0, dp(2), 0, 0);
        ghTextCol.addView(ghSub, ghSubLp);
        githubSwitchCard.addView(ghTextCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        githubSwitch = new Switch(this);
        githubSwitch.setShowText(false);
        githubSwitch.setChecked(ProxyVpnService.isGithubActive());
        int[][] swStates = new int[][]{{android.R.attr.state_checked}, {}};
        githubSwitch.setThumbTintList(new ColorStateList(swStates, new int[]{C_CYAN, 0xFF6B7D93}));
        githubSwitch.setTrackTintList(new ColorStateList(swStates, new int[]{0x8863E0FA, 0xFF23364D}));
        githubSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (githubSwitchSyncing) return;
            String link = ProxyVpnService.getActiveLink();
            ProxyConfig.Node active = link == null ? null : ProxyConfig.parseNode(link);
            if (active == null || !ProxyVpnService.isRunning() || vpnBusy()) {
                updateGithubUi();
                return;
            }
            prefs.edit().putBoolean("github_accel", isChecked).apply();
            startProxy(active);
            statusView.setText(isChecked ? "正在开启 GitHub 加速…" : "正在关闭 GitHub 加速…");
        });
        LinearLayout.LayoutParams swLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        swLp.setMargins(dp(8), 0, 0, 0);
        githubSwitchCard.addView(githubSwitch, swLp);
        LinearLayout.LayoutParams ghCardLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ghCardLp.setMargins(0, dp(8), 0, 0);
        root.addView(githubSwitchCard, ghCardLp);

        // —— 五个快捷操作 ——
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rowLp.setMargins(0, dp(11), 0, 0);

        updateBtn = actionTile("ic_refresh", "更新订阅", C_SURFACE_HI, C_BORDER, 0xFFB5C7DD, 0xFFAFC4DC);
        connectBtn = actionTile("ic_power", "连接", C_SURFACE_HI, C_BORDER, Color.WHITE, Color.WHITE);
        applyTile(connectBtn, primaryTileBg(), Color.WHITE, Color.WHITE);
        githubAccelBtn = actionTile("ic_github", "GitHub 加速", C_SURFACE_HI, C_BORDER, 0xFFB5C7DD, 0xFFAFC4DC);
        backupBtn = actionTile("ic_star", "更新备选", C_SURFACE_HI, C_BORDER, 0xFFB5C7DD, 0xFFAFC4DC);
        manualBtn = actionTile("ic_add", "手动添加", C_SURFACE_HI, C_BORDER, 0xFFB5C7DD, 0xFFAFC4DC);
        githubAccelBtn.setTypeface(Typeface.DEFAULT_BOLD);
        TextView[] tiles = {githubAccelBtn, connectBtn, backupBtn, updateBtn, manualBtn};
        for (TextView tile : tiles) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp.setMargins(dp(3), 0, dp(3), 0);
            row.addView(tile, lp);
        }
        root.addView(row, rowLp);

        TextView routing = new TextView(this);
        routing.setText("应用分流  ·  设置直连应用  ›");
        routing.setTextSize(12);
        routing.setTextColor(C_CYAN);
        routing.setPadding(dp(12), dp(10), dp(12), dp(10));
        routing.setMinHeight(dp(44));
        routing.setBackground(new RippleDrawable(ColorStateList.valueOf(0x2249F0FF),
                rounded(C_SURFACE_HI, C_BORDER, dp(12)), null));
        routing.setOnClickListener(v -> showAppRouting());
        LinearLayout.LayoutParams routingLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        routingLp.topMargin = dp(8);
        root.addView(routing, routingLp);

        // —— 节点列表 ——
        LinearLayout nodeHeaderRow = new LinearLayout(this);
        nodeHeaderRow.setOrientation(LinearLayout.HORIZONTAL);
        nodeHeaderRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams nodeRowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nodeRowLp.setMargins(0, dp(12), 0, 0);

        nodeHeaderView = new TextView(this);
        nodeHeaderView.setText("节点列表");
        nodeHeaderView.setTextSize(13.5f);
        nodeHeaderView.setTextColor(C_TEXT);
        nodeHeaderView.setTypeface(Typeface.DEFAULT_BOLD);
        nodeHeaderRow.addView(nodeHeaderView);

        nodeCountView = new TextView(this);
        nodeCountView.setTextSize(9.5f);
        nodeCountView.setTextColor(0xFF8FC4FF);
        nodeCountView.setPadding(dp(8), dp(3), dp(8), dp(3));
        nodeCountView.setBackground(rounded(0xFF14273F, 0xFF28486D, dp(20)));
        LinearLayout.LayoutParams countLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        countLp.leftMargin = dp(8);
        nodeHeaderRow.addView(nodeCountView, countLp);
        nodeHeaderRow.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));

        clearBtn = new TextView(this);
        clearBtn.setText("一键清空");
        clearBtn.setTextSize(11.5f);
        clearBtn.setTextColor(C_ROSE);
        clearBtn.setGravity(Gravity.CENTER);
        clearBtn.setMinHeight(dp(36));
        clearBtn.setPadding(dp(14), 0, dp(14), 0);
        clearBtn.setBackground(new RippleDrawable(ColorStateList.valueOf(0x44FF8092),
                rounded(0xFF291B27, 0xFF553042, dp(13)), null));
        clearBtn.setContentDescription("清空当前列表，保留手动保存的节点");
        clearBtn.setOnClickListener(v -> clearCurrentNodes());
        nodeHeaderRow.addView(clearBtn);
        updateNodeCount();
        root.addView(nodeHeaderRow, nodeRowLp);

        listView = new ListView(this);
        listView.setChoiceMode(ListView.CHOICE_MODE_NONE);
        listView.setBackground(rounded(C_SURFACE, C_BORDER, dp(16)));
        listView.setClipToOutline(true);
        listView.setDivider(new ColorDrawable(Color.TRANSPARENT));
        listView.setDividerHeight(0);
        listView.setSelector(new ColorDrawable(Color.TRANSPARENT));
        listView.setCacheColorHint(0);
        listView.setOverScrollMode(View.OVER_SCROLL_NEVER);
        adapter = new NodeAdapter();
        listView.setAdapter(adapter);
        LinearLayout.LayoutParams listLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        listLp.setMargins(0, dp(8), 0, 0);
        root.addView(listView, listLp);

        TextView foot = new TextView(this);
        foot.setText("XRAY 26.12.22   ·   ARM64   ·   公开订阅节点，请自行判断风险");
        foot.setTextSize(9);
        foot.setTextColor(0xFF4E6179);
        foot.setGravity(Gravity.CENTER);
        foot.setLetterSpacing(0.04f);
        foot.setPadding(0, dp(8), 0, dp(3));
        root.addView(foot);

        setContentView(root);

        updateBtn.setOnClickListener(v -> showSubscriptionDialog());
        connectBtn.setOnClickListener(v -> toggleProxy());
        testBtn.setOnClickListener(v -> testConnection());
        githubAccelBtn.setOnClickListener(v -> toggleGithubAccel());
        backupBtn.setOnClickListener(v -> showBackupOptionsDialog());
        manualBtn.setOnClickListener(v -> showAddNodeDialog());
        speedBtn.setOnClickListener(v -> startSpeedTest());
        listView.setOnItemClickListener((parent, view, position, id) -> {
            if (position >= 0 && position < nodes.size()) {
                selectedRaw = nodes.get(position).raw;
                prefs.edit().putString("selected", selectedRaw).apply();
                adapter.notifyDataSetChanged();
                if (ProxyVpnService.isRunning()) {
                    statusView.setText(selectedRaw.equals(ProxyVpnService.getActiveLink())
                            ? "已选中当前节点" : "已选择其他节点，重新连接后生效");
                }
            }
        });
    }

    private static final class ParsedNodes {
        final List<ProxyConfig.Node> usable = new ArrayList<>();
        int skipped;
    }

    private static final class SubOption {
        final String label;
        final String url;
        SubOption(String label, String url) {
            this.label = label;
            this.url = url;
        }
    }

    private void loadSubOptions() {
        subOptions.clear();
        for (String[] item : SubFetcher.PRESET_SUBS) {
            subOptions.add(new SubOption(item[0], item[1]));
        }
        String saved = prefs.getString(PREF_CUSTOM_SUBS, "");
        for (String line : saved.split("\n")) {
            String url = line.trim();
            if (url.isEmpty() || findSubOption(url) >= 0) continue;
            subOptions.add(new SubOption("自定义 · " + shortSubUrl(url), url));
        }
    }

    private int findSubOption(String url) {
        for (int i = 0; i < subOptions.size(); i++) {
            if (subOptions.get(i).url.equals(url)) return i;
        }
        return -1;
    }

    private void persistCustomSub(String url) {
        if (url.isEmpty() || findSubOption(url) >= 0) return;
        String saved = prefs.getString(PREF_CUSTOM_SUBS, "");
        String merged = saved.trim().isEmpty() ? url : saved + "\n" + url;
        prefs.edit().putString(PREF_CUSTOM_SUBS, merged).apply();
    }

    private void showSubscriptionDialog() {
        Dialog dialog = new Dialog(this);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        android.widget.ScrollView scroll = new android.widget.ScrollView(this);
        scroll.setBackground(gradientBg(new int[]{0xFF14263B, 0xFF0E1826}, 0xFF304861, dp(24)));
        scroll.setClipToOutline(true);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(20), dp(20), dp(18));
        scroll.addView(box);

        TextView title = new TextView(this);
        title.setText("更新订阅");
        title.setTextColor(C_TEXT);
        title.setTextSize(18);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        box.addView(title);

        TextView hint = new TextView(this);
        hint.setText("粘贴链接或选择订阅源，更新后将替换当前节点列表。");
        hint.setTextColor(0xFFA9BCD2);
        hint.setTextSize(12);
        hint.setPadding(0, dp(6), 0, dp(18));
        box.addView(hint);

        TextView label = new TextView(this);
        label.setText("订阅地址");
        label.setTextColor(C_CYAN);
        label.setTextSize(12);
        label.setTypeface(Typeface.DEFAULT_BOLD);
        label.setPadding(0, 0, 0, dp(7));
        box.addView(label);

        EditText input = new EditText(this);
        input.setId(View.generateViewId());
        label.setLabelFor(input.getId());
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        input.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
        input.setTextSize(13);
        input.setHint("https://…");
        loadSubOptions();
        String saved = prefs.getString("sub_url", SubFetcher.BACKUP_NODES_RAW);
        // Retired built-in presets are not part of the saved custom subscription list.
        int index = Math.max(0, findSubOption(saved));
        input.setText(subOptions.get(index).url);
        input.setTextColor(C_TEXT);
        input.setHintTextColor(C_MUTED);
        input.setMinHeight(dp(48));
        input.setPadding(dp(13), dp(10), dp(13), dp(10));
        input.setBackground(rounded(0xFF091421, 0xFF395978, dp(13)));
        input.setOnFocusChangeListener((v, focused) ->
                v.setBackground(rounded(0xFF091421, focused ? C_ACCENT : 0xFF395978, dp(13))));
        box.addView(input);

        Spinner spinner = new Spinner(this, Spinner.MODE_DROPDOWN);
        spinner.setPrompt("选择订阅源");
        spinner.setBackground(rounded(0xFF172A40, 0xFF304B68, dp(13)));
        spinner.setPadding(dp(10), 0, dp(10), 0);
        spinner.setPopupBackgroundDrawable(rounded(0xFF162434, 0xFF365370, dp(13)));
        spinner.setAdapter(new SubOptionAdapter());
        LinearLayout.LayoutParams options = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        options.topMargin = dp(10);
        box.addView(spinner, options);
        spinner.setSelection(index + 1);
        input.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable text) {
                int match = findSubOption(text.toString().trim()) + 1;
                if (match != spinner.getSelectedItemPosition()) spinner.setSelection(match);
            }
        });
        spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (position == 0 || position != parent.getSelectedItemPosition()) return;
                String url = subOptions.get(position - 1).url;
                if (url.equals(input.getText().toString().trim())) return;
                input.setError(null);
                input.setText(url);
                input.setSelection(0);
            }
            @Override public void onNothingSelected(AdapterView<?> parent) {}
        });

        LinearLayout actions = new LinearLayout(this);
        actions.setPadding(0, dp(20), 0, 0);
        box.addView(actions);
        TextView cancel = subscriptionButton("取消", rounded(C_SURFACE_HI, C_BORDER, dp(14)), 0xFFB5C7DD);
        cancel.setOnClickListener(v -> dialog.dismiss());
        actions.addView(cancel, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView confirm = subscriptionButton("确认更新", primaryTileBg(), Color.WHITE);
        LinearLayout.LayoutParams confirmLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.6f);
        confirmLp.leftMargin = dp(10);
        actions.addView(confirm, confirmLp);
        confirm.setOnClickListener(v -> {
            String url = input.getText().toString().trim();
            try {
                URL parsed = new URL(url);
                if (parsed.getHost().isEmpty() || !("https".equals(parsed.getProtocol())
                        || "http".equals(parsed.getProtocol()))) throw new java.net.MalformedURLException();
            } catch (java.net.MalformedURLException e) {
                input.setError("请输入完整的 HTTP 或 HTTPS 订阅地址");
                input.requestFocus();
                return;
            }
            dialog.dismiss();
            updateSubscription(url);
        });

        dialog.setContentView(scroll);
        Window window = dialog.getWindow();
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.setDimAmount(0.65f);
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        dialog.setCanceledOnTouchOutside(true);
        dialog.show();
        window.setLayout(Math.min(dp(440), getResources().getDisplayMetrics().widthPixels - dp(32)),
                ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private TextView subscriptionButton(String text, Drawable background, int color) {
        TextView button = new TextView(this);
        button.setText(text);
        button.setTextSize(14);
        button.setTextColor(color);
        button.setTypeface(Typeface.DEFAULT_BOLD);
        button.setGravity(Gravity.CENTER);
        button.setMinHeight(dp(48));
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), background, null));
        return button;
    }

    private String shortSubUrl(String url) {
        String s = url.replace("https://ghproxy.net/", "").replace("https://gh-proxy.com/", "");
        s = s.replace("https://raw.githubusercontent.com/", "gh:");
        if (s.length() > 44) s = s.substring(0, 41) + "…";
        return s;
    }

    private final class SubOptionAdapter extends BaseAdapter {
        @Override public int getCount() { return subOptions.size() + 1; }
        @Override public boolean areAllItemsEnabled() { return false; }
        @Override public boolean isEnabled(int position) { return position > 0; }
        @Override public Object getItem(int position) { return position == 0 ? null : subOptions.get(position - 1); }
        @Override public long getItemId(int position) { return position; }

        @Override public View getView(int position, View convertView, ViewGroup parent) {
            TextView tv;
            if (convertView instanceof TextView) {
                tv = (TextView) convertView;
            } else {
                tv = new TextView(MainActivity.this);
                tv.setSingleLine(true);
                tv.setEllipsize(android.text.TextUtils.TruncateAt.END);
                tv.setTextColor(C_TEXT);
                tv.setPadding(dp(4), dp(8), dp(4), dp(8));
            }
            tv.setMinHeight(dp(48));
            tv.setGravity(Gravity.CENTER_VERTICAL);
            tv.setTextSize(13);
            String label = position == 0 ? "选择预设或已保存的订阅" : subOptions.get(position - 1).label;
            tv.setText(label + "   ▾");
            return tv;
        }

        @Override public View getDropDownView(int position, View convertView, ViewGroup parent) {
            TextView tv;
            if (convertView instanceof TextView) {
                tv = (TextView) convertView;
            } else {
                tv = new TextView(MainActivity.this);
                tv.setTextColor(C_TEXT);
                tv.setPadding(dp(13), dp(10), dp(13), dp(10));
                tv.setLineSpacing(0, 1.1f);
            }
            tv.setMinHeight(dp(48));
            tv.setGravity(Gravity.CENTER_VERTICAL);
            tv.setTextSize(13);
            tv.setMaxLines(2);
            tv.setEllipsize(TextUtils.TruncateAt.END);
            tv.setText(position == 0 ? "选择订阅源" : subOptions.get(position - 1).label);
            tv.setTextColor(position == 0 ? C_MUTED : C_TEXT);
            return tv;
        }
    }

    private static ParsedNodes parseUsable(String text) {
        ParsedNodes out = new ParsedNodes();
        for (ProxyConfig.Node n : ProxyConfig.parseSubscription(text)) {
            if (!n.supported || n.host.isEmpty() || n.port <= 0) {
                out.skipped++;
                continue;
            }
            out.usable.add(n);
        }
        return out;
    }

    private void updateNodeCount() {
        nodeCountView.setText(nodes.size() + " 个");
        clearBtn.setEnabled(!nodes.isEmpty());
        clearBtn.setAlpha(nodes.isEmpty() ? 0.4f : 1f);
    }

    private void clearCurrentNodes() {
        if (nodes.isEmpty()) return;
        ++nodeGeneration;
        nodes.clear();
        selectedRaw = "";
        NodeListStorage.clearCurrent(prefs);
        adapter.notifyDataSetChanged();
        updateNodeCount();
        statusView.setText("列表已清空，可在「手动添加」中一键导入已保存节点");
    }

    private void loadInitialNodes() {
        final int gen = ++nodeGeneration;
        new Thread(() -> {
            String saved = NodeListStorage.loadCurrent(prefs);
            final boolean fresh = saved == null;
            if (fresh) {
                try {
                    InputStream is = getAssets().open("nodes.txt");
                    ByteArrayOutputStream bos = new ByteArrayOutputStream();
                    byte[] buf = new byte[4096];
                    int n;
                    while ((n = is.read(buf)) > 0) bos.write(buf, 0, n);
                    is.close();
                    saved = new String(bos.toByteArray(), "UTF-8");
                } catch (Exception e) {
                    saved = "";
                }
            }
            final String loaded = saved;
            final ParsedNodes parsed = parseUsable(loaded);
            final boolean backup = prefs.getBoolean("backup_mode", false);
            final String savedSelection = prefs.getString("selected", "");
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed() || gen != nodeGeneration) return;
                if (fresh && !loaded.isEmpty()) prefs.edit().putString("nodes", loaded).apply();
                selectedRaw = savedSelection;
                applyNodes(parsed, false, backup);
            });
        }, "nova-load").start();
    }

    private void setNodes(String text, boolean fromUpdate) {
        setNodes(text, fromUpdate, false);
    }

    private void loadBackupNodes() {
        if (speedTesting) {
            statusView.setText("正在测速中，请稍候");
            return;
        }
        backupBtn.setEnabled(false);
        backupBtn.setAlpha(0.5f);
        final int gen = nodeGeneration;
        statusView.setText("正在获取在线备选候选节点…");
        new Thread(() -> {
            String fetched = fetchOnlineBackup(SubFetcher.BACKUP_CANDIDATES_RAW);
            if (fetched == null) fetched = fetchOnlineBackup(SubFetcher.BACKUP_NODES_RAW);
            final String online = fetched;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (gen != nodeGeneration || speedTesting) {
                    backupBtn.setEnabled(true);
                    backupBtn.setAlpha(1f);
                    return;
                }
                if (online != null && !online.trim().isEmpty()) {
                    ParsedNodes parsed = parseUsable(online);
                    if (!parsed.usable.isEmpty()) {
                        statusView.setText("已获取 " + parsed.usable.size() + " 个候选节点，正在本地测速筛选…");
                        startBackupLocalTest(parsed.usable);
                        return;
                    }
                }
                backupBtn.setEnabled(true);
                backupBtn.setAlpha(1f);
                if (online != null && !online.trim().isEmpty()) {
                    loadBundledBackupNodes();
                    statusView.setText("在线节点格式无效，已载入内置备选节点");
                } else {
                    loadBundledBackupNodes();
                    statusView.setText("在线更新失败，已载入内置备选节点");
                }
            });
        }, "nova-backup-update").start();
    }

    private void showBackupOptionsDialog() {
        if (speedTesting) {
            statusView.setText("正在测速中，请稍候");
            return;
        }
        Modal modal = new Modal("更新备选", "选择节点来源，获取后替换当前备选列表", "ic_star");
        addBackupOption(modal.content, modal.dialog, "远程 Top9  ›",
                "载入每日精选的 9 个节点，快速更新", this::loadRemoteTopNodes);
        addBackupOption(modal.content, modal.dialog, "候选池本地测速  ›",
                "在手机当前网络实测，筛选最快 9 个节点，耗时较长", this::loadBackupNodes);
        addBackupOption(modal.content, modal.dialog, "内置备选节点  ›",
                "无需下载，使用安装包中的备用节点", this::loadBundledBackupNodes);
        modal.button("取消", false, false, () -> modal.dialog.dismiss());
        modal.show();
    }

    private void addBackupOption(LinearLayout box, Dialog dialog, String titleText,
                                 String descText, Runnable action) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(dp(14), dp(11), dp(14), dp(11));
        row.setBackground(new RippleDrawable(ColorStateList.valueOf(0x22000000),
                rounded(0xFF142334, 0xFF294767, dp(14)), null));
        row.setClickable(true);
        TextView title = new TextView(this);
        title.setText(titleText);
        title.setTextSize(14f);
        title.setTextColor(C_TEXT);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        row.addView(title);
        TextView desc = new TextView(this);
        desc.setText(descText);
        desc.setTextSize(12f);
        desc.setTextColor(C_MUTED);
        LinearLayout.LayoutParams descLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        descLp.setMargins(0, dp(3), 0, 0);
        row.addView(desc, descLp);
        row.setOnClickListener(v -> {
            dialog.dismiss();
            action.run();
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, 0, dp(8));
        box.addView(row, lp);
    }

    private void loadRemoteTopNodes() {
        backupBtn.setEnabled(false);
        backupBtn.setAlpha(0.5f);
        final int gen = nodeGeneration;
        statusView.setText("正在获取远程 Top9…");
        new Thread(() -> {
            String fetched = fetchOnlineBackup(SubFetcher.BACKUP_NODES_RAW);
            runOnUiThread(() -> {
                if (isFinishing()) return;
                backupBtn.setEnabled(true);
                backupBtn.setAlpha(1f);
                if (isDestroyed() || gen != nodeGeneration) return;
                if (fetched == null || fetched.trim().isEmpty()) {
                    loadBundledBackupNodes();
                    statusView.setText("远程 Top9 获取失败，已载入内置备选节点");
                    return;
                }
                ParsedNodes parsed = parseUsable(fetched);
                if (parsed.usable.isEmpty()) {
                    loadBundledBackupNodes();
                    statusView.setText("远程 Top9 格式无效，已载入内置备选节点");
                    return;
                }
                prefs.edit().putString("nodes", fetched).putBoolean("backup_mode", true).apply();
                setNodes(fetched, false, true);
                statusView.setText("已载入远程 Top9：可用 " + nodes.size() + " 个（GitHub 测速）");
            });
        }, "nova-remote-top9").start();
    }

    private static String fetchOnlineBackup(String url) {
        try {
            return fetchSubscription(url);
        } catch (SubFetcher.Failure ignored) {
            return null;
        }
    }

    private static String fetchSubscription(String url) throws SubFetcher.Failure {
        return SubFetcher.fetch(url, ProxyVpnService.isRunning(), VpnDnsService.isRunning(),
                (source, route) -> {
                    if (route == SubFetcher.Route.ACCELERATED) {
                        return VpnDnsService.fetchGithubText(source);
                    }
                    return SubFetcher.download(source, route);
                });
    }

    private void loadBundledBackupNodes() {
        try {
            InputStream is = getAssets().open("backup_nodes.txt");
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = is.read(buf)) > 0) bos.write(buf, 0, n);
            is.close();
            String text = new String(bos.toByteArray(), "UTF-8");
            prefs.edit().putString("nodes", text).putBoolean("backup_mode", true).apply();
            setNodes(text, false, true);
        } catch (Exception e) {
            statusView.setText("没有内置备选节点");
        }
    }

    private void startSpeedTest() {
        if (speedTesting) return;
        final List<ProxyConfig.Node> snapshot = new ArrayList<>(nodes);
        if (snapshot.isEmpty()) {
            statusView.setText("没有节点，请先更新订阅或加载备选节点");
            return;
        }
        runSpeedTest(snapshot, false);
    }

    private void startBackupLocalTest(List<ProxyConfig.Node> snapshot) {
        if (speedTesting || snapshot == null || snapshot.isEmpty()) return;
        runSpeedTest(new ArrayList<>(snapshot), true);
    }

    private void runSpeedTest(final List<ProxyConfig.Node> snapshot, final boolean forBackup) {
        final int gen = nodeGeneration;
        speedTesting = true;
        speedBtn.setEnabled(false);
        speedBtn.setAlpha(0.5f);
        speedBtn.setText("测速中…");
        if (forBackup) {
            backupBtn.setEnabled(false);
            backupBtn.setAlpha(0.5f);
        }
        statusView.setText(forBackup ? "正在本地测速筛选备选节点…" : "正在测试节点真实延迟…");
        final Map<String, Integer> results = Collections.synchronizedMap(new HashMap<String, Integer>());
        new Thread(() -> {
            try {
                ProxyVpnService.initCoreEnvironment(getApplicationContext());
            } catch (Throwable ignored) {
            }
            final int total = snapshot.size();
            final AtomicInteger done = new AtomicInteger();
            ExecutorService pool = Executors.newFixedThreadPool(Math.min(SPEED_TEST_THREADS, total), r -> {
                Thread t = new Thread(r, "nova-latency");
                t.setDaemon(true);
                return t;
            });
            for (final ProxyConfig.Node n : snapshot) {
                pool.execute(() -> {
                    int ms = tcpReachable(n.host, n.port) ? measureLatency(n) : -1;
                    results.put(n.raw, ms);
                    int d = done.incrementAndGet();
                    int step = Math.max(1, total / 8);
                    if (d == 1 || d == total || d % step == 0) {
                        runOnUiThread(() -> {
                            if (!isFinishing() && !isDestroyed() && gen == nodeGeneration && speedTesting) {
                                statusView.setText("正在测速（TCP 预检 + 真实延迟）… " + d + "/" + total);
                            }
                        });
                    }
                });
            }
            pool.shutdown();
            boolean finished = false;
            try {
                finished = pool.awaitTermination(SPEED_TOTAL_TIMEOUT_SEC, TimeUnit.SECONDS);
            } catch (InterruptedException ignored) {
            }
            pool.shutdownNow();
            final boolean timedOut = !finished;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                speedTesting = false;
                speedBtn.setEnabled(true);
                speedBtn.setAlpha(1f);
                speedBtn.setText("自动测速");
                if (forBackup) {
                    backupBtn.setEnabled(true);
                    backupBtn.setAlpha(1f);
                }
                if (gen != nodeGeneration) return;
                if (forBackup) finishBackupSpeedTest(results, timedOut, snapshot);
                else finishSpeedTest(results, timedOut);
            });
        }, "nova-speed").start();
    }

    private static boolean tcpReachable(String host, int port) {
        if (host == null || host.isEmpty() || port <= 0) return false;
        Socket socket = new Socket();
        try {
            socket.connect(new InetSocketAddress(host, port), SPEED_TCP_TIMEOUT_MS);
            return true;
        } catch (Throwable ignored) {
            return false;
        } finally {
            try {
                socket.close();
            } catch (Throwable ignored) {
            }
        }
    }

    private static int measureLatency(ProxyConfig.Node n) {
        try {
            String config = ProxyConfig.toSpeedTestConfig(n);
            long ms = Libv2ray.measureOutboundDelay(config, SPEED_TEST_URL);
            if (ms <= 0) return -1;
            return (int) Math.min(Integer.MAX_VALUE, Math.max(1L, ms));
        } catch (Throwable t) {
            return -1;
        }
    }

    private void finishSpeedTest(Map<String, Integer> results, boolean timedOut) {
        if (isFinishing()) return;
        int matched = 0;
        for (ProxyConfig.Node n : nodes) {
            Integer ms = results.get(n.raw);
            if (ms != null) {
                n.setLatency(ms);
                matched++;
            }
        }
        if (matched == 0) {
            statusView.setText("测速结果已过期，请重试");
            return;
        }
        Collections.sort(nodes, (a, b) -> {
            int ga = !a.latencyTested ? 1 : (a.latencyMs >= 0 ? 0 : 2);
            int gb = !b.latencyTested ? 1 : (b.latencyMs >= 0 ? 0 : 2);
            if (ga != gb) return ga - gb;
            if (ga == 0) return Integer.compare(a.latencyMs, b.latencyMs);
            return 0;
        });
        ProxyConfig.Node fastest = null;
        for (ProxyConfig.Node n : nodes) {
            if (n.latencyTested && n.latencyMs >= 0) {
                fastest = n;
                break;
            }
        }
        if (fastest != null) {
            selectedRaw = fastest.raw;
            prefs.edit().putString("selected", selectedRaw).apply();
            listView.setSelection(0);
        }
        adapter.notifyDataSetChanged();
        if (fastest == null) {
            statusView.setText("测速完成：暂无可连接的节点（真实测试 " + matched + " 个"
                    + (timedOut ? "，部分节点超时" : "") + "）");
        } else {
            statusView.setText("测速完成 · 真实延迟 " + fastest.latencyMs + " ms · " + fastest.label()
                    + (timedOut ? " · 部分节点超时" : "")
                    + (ProxyVpnService.isRunning() ? "（重连后生效）" : ""));
        }
    }

    private void finishBackupSpeedTest(Map<String, Integer> results, boolean timedOut,
                                       List<ProxyConfig.Node> snapshot) {
        if (isFinishing()) return;
        List<ProxyConfig.Node> working = new ArrayList<>();
        for (ProxyConfig.Node n : snapshot) {
            Integer ms = results.get(n.raw);
            if (ms != null && ms >= 0) {
                n.setLatency(ms);
                working.add(n);
            }
        }
        if (working.isEmpty()) {
            loadBundledBackupNodes();
            statusView.setText("在线候选节点在本地全部不可达，已回退内置备选节点"
                    + (timedOut ? "（部分测试超时）" : ""));
            return;
        }
        Collections.sort(working, (a, b) -> Integer.compare(a.latencyMs, b.latencyMs));
        if (working.size() > 9) working = new ArrayList<>(working.subList(0, 9));
        StringBuilder sb = new StringBuilder();
        for (ProxyConfig.Node n : working) sb.append(n.raw).append('\n');
        String text = sb.toString();
        selectedRaw = working.get(0).raw;
        prefs.edit().putString("nodes", text)
                .putBoolean("backup_mode", true)
                .putString("selected", selectedRaw).apply();
        setNodes(text, false, true);
        for (int i = 0; i < working.size() && i < nodes.size(); i++) {
            nodes.get(i).setLatency(working.get(i).latencyMs);
        }
        adapter.notifyDataSetChanged();
        statusView.setText("备选节点已更新：本地实测可用 " + working.size()
                + " 个，最快 " + working.get(0).latencyMs + " ms"
                + (timedOut ? "（部分候选超时）" : ""));
    }

    private List<String> getSavedManualNodes() {
        return ManualNodes.read(prefs.getString("manual_nodes", ""));
    }

    private void saveSavedManualNodes(List<String> list) {
        StringBuilder sb = new StringBuilder();
        for (String raw : list) {
            if (sb.length() > 0) sb.append('\n');
            sb.append(raw);
        }
        prefs.edit().putString("manual_nodes", sb.toString()).apply();
    }

    private final class Modal {
        final Dialog dialog = new Dialog(MainActivity.this);
        final LinearLayout box = new LinearLayout(MainActivity.this);
        final LinearLayout content = new LinearLayout(MainActivity.this);
        final LinearLayout actions = new LinearLayout(MainActivity.this);
        final TextView description;

        Modal(String title, String subtitle, String iconName) {
            dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
            box.setOrientation(LinearLayout.VERTICAL);
            box.setPadding(dp(20), dp(20), dp(20), dp(18));
            box.setBackground(rounded(C_SURFACE, C_BORDER, dp(24)));
            box.setClipToOutline(true);
            LinearLayout header = new LinearLayout(MainActivity.this);
            header.setGravity(Gravity.CENTER_VERTICAL);
            android.widget.ImageView icon = new android.widget.ImageView(MainActivity.this);
            int resource = getResources().getIdentifier(iconName, "drawable", getPackageName());
            if (resource != 0) icon.setImageResource(resource);
            icon.setColorFilter(C_CYAN);
            icon.setPadding(dp(10), dp(10), dp(10), dp(10));
            icon.setBackground(rounded(0xFF132A43, 0xFF275078, dp(12)));
            header.addView(icon, new LinearLayout.LayoutParams(dp(40), dp(40)));
            TextView heading = modalText(title, 18, C_TEXT);
            heading.setTypeface(Typeface.DEFAULT_BOLD);
            LinearLayout.LayoutParams headingLp = new LinearLayout.LayoutParams(0, -2, 1);
            headingLp.leftMargin = dp(12);
            header.addView(heading, headingLp);
            TextView close = modalText("×", 24, C_MUTED);
            close.setGravity(Gravity.CENTER);
            close.setContentDescription("关闭");
            close.setBackground(new RippleDrawable(ColorStateList.valueOf(0x22FFFFFF),
                    rounded(C_SURFACE_HI, 0, dp(12)), null));
            close.setOnClickListener(v -> dialog.dismiss());
            header.addView(close, new LinearLayout.LayoutParams(dp(40), dp(40)));
            box.addView(header);
            description = modalText(subtitle, 12, C_MUTED);
            description.setLineSpacing(dp(3), 1);
            LinearLayout.LayoutParams descLp = new LinearLayout.LayoutParams(-1, -2);
            descLp.setMargins(0, dp(12), 0, dp(16));
            box.addView(description, descLp);
            content.setOrientation(LinearLayout.VERTICAL);
            box.addView(content);
            LinearLayout.LayoutParams actionsLp = new LinearLayout.LayoutParams(-1, -2);
            actionsLp.topMargin = dp(14);
            box.addView(actions, actionsLp);
            dialog.setContentView(box);
        }

        void button(String label, boolean primary, boolean danger, Runnable action) {
            TextView button = subscriptionButton(label,
                    primary ? primaryTileBg() : rounded(
                            danger ? 0xFF291B27 : C_SURFACE_HI,
                            danger ? 0xFF553042 : C_BORDER, dp(14)),
                    danger ? C_ROSE : primary ? Color.WHITE : C_TEXT);
            button.setMinHeight(dp(48));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
            if (actions.getChildCount() > 0) lp.leftMargin = dp(10);
            actions.addView(button, lp);
            button.setOnClickListener(v -> action.run());
        }

        void list(ListView list, int rows) {
            list.setBackgroundColor(Color.TRANSPARENT);
            list.setDivider(new ColorDrawable(Color.TRANSPARENT));
            list.setDividerHeight(dp(4));
            list.setPadding(0, 0, 0, dp(2));
            int screenHeight = getResources().getDisplayMetrics().heightPixels;
            int max = Math.min((int) (screenHeight * 0.43f), Math.max(dp(64), screenHeight - dp(280)));
            content.addView(list, new LinearLayout.LayoutParams(-1, Math.min(dp((COMPACT_ROW_DP + 4) * Math.max(1, rows)), max)));
        }

        void show() {
            dialog.show();
            Window window = dialog.getWindow();
            if (window != null) {
                window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
                window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
                WindowManager.LayoutParams lp = window.getAttributes();
                lp.dimAmount = 0.72f;
                window.setAttributes(lp);
                window.setLayout(Math.min(dp(400), getResources().getDisplayMetrics().widthPixels - dp(30)), -2);
            }
        }
    }

    private TextView modalText(String text, float size, int color) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextSize(size);
        view.setTextColor(color);
        return view;
    }

    private LinearLayout modalRow() {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(10), dp(6), dp(8), dp(6));
        row.setLayoutParams(new AbsListView.LayoutParams(-1, dp(COMPACT_ROW_DP)));
        row.setBackground(new RippleDrawable(ColorStateList.valueOf(0x2249F0FF),
                rounded(C_SURFACE_HI, C_BORDER, dp(14)), null));
        return row;
    }

    private void modalRowLabel(LinearLayout row, String title, String detail) {
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        TextView name = modalText(title, 12.5f, C_TEXT);
        name.setTypeface(Typeface.DEFAULT_BOLD);
        name.setSingleLine(true);
        name.setIncludeFontPadding(false);
        name.setEllipsize(TextUtils.TruncateAt.END);
        column.addView(name);
        TextView meta = modalText(detail, 9.5f, C_MUTED);
        meta.setIncludeFontPadding(false);
        meta.setSingleLine(true);
        meta.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        LinearLayout.LayoutParams metaLp = new LinearLayout.LayoutParams(-1, -2);
        metaLp.topMargin = dp(3);
        column.addView(meta, metaLp);
        row.addView(column, new LinearLayout.LayoutParams(0, -2, 1));
    }

    private void showAppRouting() {
        Modal loading = new Modal("应用分流", "正在读取本机应用…", "ic_power");
        loading.button("取消", false, false, () -> loading.dialog.dismiss());
        loading.show();
        new Thread(() -> {
            try {
                List<AppRouting.App> apps = AppRouting.installed(this);
                java.util.Set<String> direct = AppRouting.direct(prefs, apps);
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed() || !loading.dialog.isShowing()) return;
                    loading.dialog.dismiss();
                    Modal modal = new Modal("应用分流", "勾选的应用直连，其余沿用代理路由。保存后重连代理生效。", "ic_power");
                    ListView list = new ListView(this);
                    list.setAdapter(new BaseAdapter() {
                        public int getCount() { return apps.size(); }
                        public Object getItem(int i) { return apps.get(i); }
                        public long getItemId(int i) { return i; }
                        public View getView(int i, View recycled, ViewGroup parent) {
                            AppRouting.App app = apps.get(i);
                            LinearLayout row = modalRow();
                            modalRowLabel(row, app.label, app.pkg);
                            android.widget.CheckBox check = new android.widget.CheckBox(MainActivity.this);
                            check.setButtonTintList(ColorStateList.valueOf(C_CYAN));
                            check.setChecked(direct.contains(app.pkg));
                            check.setContentDescription(app.label + "直连");
                            check.setFocusable(false);
                            check.setMinWidth(dp(36));
                            check.setMinHeight(dp(36));
                            check.setOnCheckedChangeListener((v, selected) -> {
                                if (selected) direct.add(app.pkg); else direct.remove(app.pkg);
                            });
                            row.addView(check, new LinearLayout.LayoutParams(dp(36), dp(36)));
                            row.setOnClickListener(v -> check.setChecked(!check.isChecked()));
                            return row;
                        }
                    });
                    modal.list(list, apps.size());
                    modal.button("取消", false, false, () -> modal.dialog.dismiss());
                    modal.button("保存设置", true, false, () -> {
                        prefs.edit().putStringSet(AppRouting.KEY, new java.util.HashSet<>(direct)).apply();
                        statusView.setText("应用分流已保存，请断开并重新连接代理后生效");
                        android.widget.Toast.makeText(this, "已保存，重新连接代理后生效",
                                android.widget.Toast.LENGTH_LONG).show();
                        modal.dialog.dismiss();
                    });
                    modal.show();
                });
            } catch (RuntimeException e) {
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed() || !loading.dialog.isShowing()) return;
                    loading.dialog.dismiss();
                    android.widget.Toast.makeText(this, "读取应用失败，请重试",
                            android.widget.Toast.LENGTH_SHORT).show();
                });
            }
        }, "nova-app-routing").start();
    }

    private void copyNode(String raw) {
        try {
            ClipData clip = ClipData.newPlainText("Nova 节点", raw);
            if (Build.VERSION.SDK_INT >= 24) {
                android.os.PersistableBundle extras = new android.os.PersistableBundle();
                extras.putBoolean("android.content.extra.IS_SENSITIVE", true);
                clip.getDescription().setExtras(extras);
            }
            getSystemService(ClipboardManager.class).setPrimaryClip(clip);
            if (Build.VERSION.SDK_INT < 33) {
                android.widget.Toast.makeText(this, "已复制节点链接", android.widget.Toast.LENGTH_SHORT).show();
            }
        } catch (RuntimeException e) {
            android.widget.Toast.makeText(this, "复制失败，请重试", android.widget.Toast.LENGTH_SHORT).show();
        }
    }

    private void showSavedNodes(TextView subtitle) {
        List<String> saved = getSavedManualNodes();
        if (saved.isEmpty()) {
            android.widget.Toast.makeText(this, "暂无手动保存的节点", android.widget.Toast.LENGTH_SHORT).show();
            return;
        }
        Modal manager = new Modal("管理已存", "共 " + saved.size() + " 个手动节点 · 删除记录不会影响备选列表和当前连接", "ic_add");
        class SavedAdapter extends BaseAdapter {
            public int getCount() { return saved.size(); }
            public String getItem(int i) { return saved.get(i); }
            public long getItemId(int i) { return i; }

            void confirm(String raw, String label) {
                boolean all = raw == null;
                Modal confirm = new Modal(all ? "清空手动记录" : "删除手动记录",
                        (all ? "将清空全部 " + saved.size() + " 个手动保存的节点。" : label + "\n")
                                + "仅移除保存记录，备选列表和当前连接保持不变。", "ic_add");
                confirm.button("取消", false, false, () -> confirm.dialog.dismiss());
                confirm.button(all ? "确认清空" : "确认删除", false, true, () -> {
                    if (all) saved.clear(); else saved.remove(raw);
                    saveSavedManualNodes(saved);
                    subtitle.setText("粘贴节点链接或 Base64 文本 · 已保存 " + saved.size() + " 个");
                    manager.description.setText("共 " + saved.size() + " 个手动节点 · 删除记录不会影响备选列表和当前连接");
                    notifyDataSetChanged();
                    confirm.dialog.dismiss();
                    if (saved.isEmpty()) manager.dialog.dismiss();
                });
                confirm.show();
            }

            public View getView(int i, View recycled, ViewGroup parent) {
                String raw = getItem(i);
                ProxyConfig.Node node = ProxyConfig.parseNode(raw);
                String label = node == null ? "无法解析的节点 " + (i + 1)
                        : node.label() + "\n" + node.host + ":" + node.port;
                LinearLayout row = modalRow();
                modalRowLabel(row, node == null ? label : node.label(),
                        node == null ? "无法解析的链接" : node.protoUpper() + " · " + node.host + ":" + node.port);
                TextView remove = new TextView(MainActivity.this);
                remove.setText("删除");
                remove.setTextSize(12);
                remove.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33FF8092),
                        rounded(0xFF291B27, 0xFF553042, dp(10)), null));
                remove.setContentDescription("删除 " + label);
                remove.setTextColor(C_ROSE);
                remove.setGravity(Gravity.CENTER);
                remove.setOnClickListener(v -> confirm(raw, label));
                row.addView(remove, new LinearLayout.LayoutParams(dp(44), dp(32)));
                return row;
            }
        }
        SavedAdapter adapter = new SavedAdapter();
        ListView list = new ListView(this);
        list.setAdapter(adapter);
        manager.list(list, saved.size());
        manager.button("一键清空", false, true, () -> adapter.confirm(null, null));
        manager.button("完成", true, false, () -> manager.dialog.dismiss());
        manager.show();
    }

    private void showAddNodeDialog() {
        final Dialog dialog = new Dialog(this);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(18), dp(20), dp(18));
        box.setBackground(rounded(0xFF101A27, 0xFF2B425E, dp(24)));
        box.setClipToOutline(true);

        // 标题行
        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView badge = new TextView(this);
        badge.setText("＋");
        badge.setTextSize(20);
        badge.setTextColor(C_CYAN);
        badge.setGravity(Gravity.CENTER);
        badge.setIncludeFontPadding(false);
        badge.setBackground(rounded(0xFF132A43, 0xFF275078, dp(12)));
        titleRow.addView(badge, new LinearLayout.LayoutParams(dp(40), dp(40)));

        LinearLayout titleCol = new LinearLayout(this);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams titleColLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        titleColLp.setMargins(dp(12), 0, 0, 0);

        TextView title = new TextView(this);
        title.setText("手动添加节点");
        title.setTextSize(17);
        title.setTextColor(C_TEXT);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setIncludeFontPadding(false);
        titleCol.addView(title);

        final List<String> savedManual = getSavedManualNodes();
        TextView subtitle = new TextView(this);
        subtitle.setText("粘贴节点链接或 Base64 文本 · 已保存 " + savedManual.size() + " 个");
        subtitle.setTextSize(10.5f);
        subtitle.setTextColor(C_MUTED);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        subLp.setMargins(0, dp(4), 0, 0);
        titleCol.addView(subtitle, subLp);
        titleRow.addView(titleCol, titleColLp);

        TextView close = new TextView(this);
        close.setText("×");
        close.setTextSize(22);
        close.setTextColor(0xFF7C90A8);
        close.setGravity(Gravity.CENTER);
        close.setIncludeFontPadding(false);
        close.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF),
                rounded(0x00000000, 0, dp(16)), null));
        close.setOnClickListener(v -> dialog.dismiss());
        titleRow.addView(close, new LinearLayout.LayoutParams(dp(34), dp(34)));
        box.addView(titleRow);

        // 支持协议标签
        LinearLayout chipsRow = new LinearLayout(this);
        chipsRow.setOrientation(LinearLayout.HORIZONTAL);
        chipsRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams chipsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        chipsLp.setMargins(0, dp(13), 0, 0);
        TextView supportLabel = new TextView(this);
        supportLabel.setText("支持");
        supportLabel.setTextSize(9.5f);
        supportLabel.setTextColor(0xFF5F7692);
        LinearLayout.LayoutParams supportLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        supportLp.setMargins(0, 0, dp(6), 0);
        chipsRow.addView(supportLabel, supportLp);
        String[] protos = {"VLESS", "VMESS", "TROJAN", "SS"};
        for (String proto : protos) {
            TextView chip = new TextView(this);
            chip.setText(proto);
            chip.setTextSize(8.5f);
            chip.setTextColor(0xFF8FC4FF);
            chip.setLetterSpacing(0.04f);
            chip.setPadding(dp(7), dp(3), dp(7), dp(3));
            chip.setBackground(rounded(0xFF182B42, 0xFF2A4566, dp(6)));
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            clp.setMargins(0, 0, dp(6), 0);
            chipsRow.addView(chip, clp);
        }
        box.addView(chipsRow, chipsLp);

        final EditText input = new EditText(this);
        input.setHint("vless://…\nvmess://…\ntrojan://…\nss://…");
        input.setHintTextColor(0xFF4F637D);
        input.setTextColor(C_TEXT);
        input.setTextSize(11f);
        input.setTypeface(Typeface.MONOSPACE);
        input.setLineSpacing(0, 1.15f);
        input.setGravity(Gravity.TOP | Gravity.START);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        input.setMinLines(6);
        input.setMaxLines(9);
        input.setBackground(rounded(0xFF0B141F, 0xFF243A54, dp(16)));
        input.setPadding(dp(14), dp(12), dp(14), dp(12));
        LinearLayout.LayoutParams inputLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        inputLp.setMargins(0, dp(10), 0, 0);
        box.addView(input, inputLp);

        final TextView error = new TextView(this);
        error.setTextSize(11);
        error.setTextColor(C_ROSE);
        error.setVisibility(View.GONE);
        LinearLayout.LayoutParams errorLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        errorLp.setMargins(0, dp(6), 0, 0);
        box.addView(error, errorLp);

        input.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                if (error.getVisibility() == View.VISIBLE) error.setVisibility(View.GONE);
            }
            @Override public void afterTextChanged(Editable s) {}
        });

        TextView localNote = new TextView(this);
        localNote.setText("节点仅保存在本机，不会上传");
        localNote.setTextSize(9.5f);
        localNote.setTextColor(0xFF566B85);
        LinearLayout.LayoutParams noteLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        noteLp.setMargins(0, dp(7), 0, 0);
        box.addView(localNote, noteLp);

        // 按钮行
        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams buttonsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        buttonsLp.setMargins(0, dp(15), 0, 0);

        TextView manage = new TextView(this);
        manage.setText("管理已存");
        manage.setTextSize(13);
        manage.setTextColor(0xFFB5C7DD);
        manage.setGravity(Gravity.CENTER);
        manage.setPadding(0, dp(11), 0, dp(11));
        manage.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF),
                rounded(C_SURFACE_HI, C_BORDER, dp(14)), null));
        manage.setOnClickListener(v -> showSavedNodes(subtitle));
        LinearLayout.LayoutParams manageLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        manageLp.setMargins(0, 0, dp(3), 0);
        buttons.addView(manage, manageLp);

        final TextView importSaved = new TextView(this);
        importSaved.setText("一键导入");
        importSaved.setTextSize(12);
        importSaved.setTextColor(0xFFB5C7DD);
        importSaved.setGravity(Gravity.CENTER);
        importSaved.setPadding(0, dp(11), 0, dp(11));
        importSaved.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF),
                rounded(C_SURFACE_HI, C_BORDER, dp(14)), null));
        LinearLayout.LayoutParams importLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        importLp.setMargins(dp(3), 0, dp(3), 0);
        buttons.addView(importSaved, importLp);
        importSaved.setOnClickListener(v -> {
            List<String> saved = getSavedManualNodes();
            if (saved.isEmpty()) {
                error.setText("还没有保存的手动节点，请先添加");
                error.setVisibility(View.VISIBLE);
                return;
            }
            List<String> merged = new ArrayList<>();
            for (ProxyConfig.Node cur : nodes) merged.add(cur.raw);
            int added = ManualNodes.appendNew(merged, saved);
            if (added == 0) {
                statusView.setText("已保存的手动节点都在当前列表中");
                dialog.dismiss();
                return;
            }
            StringBuilder sb = new StringBuilder();
            for (String raw : merged) sb.append(raw).append('\n');
            boolean backupMode = prefs.getBoolean("backup_mode", false);
            prefs.edit().putString("nodes", sb.toString()).apply();
            setNodes(sb.toString(), false, backupMode);
            statusView.setText("已一键导入 " + added + " 个手动节点");
            dialog.dismiss();
        });

        final TextView add = new TextView(this);
        add.setText("添加");
        add.setTextSize(13);
        add.setTextColor(Color.WHITE);
        add.setTypeface(Typeface.DEFAULT_BOLD);
        add.setGravity(Gravity.CENTER);
        add.setPadding(0, dp(11), 0, dp(11));
        add.setBackground(new RippleDrawable(ColorStateList.valueOf(0x55FFFFFF),
                gradientBg(new int[]{0xFF2E7CF6, 0xFF46C4FF}, 0x5549F0FF, dp(14)), null));
        LinearLayout.LayoutParams addLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        addLp.setMargins(dp(3), 0, 0, 0);
        buttons.addView(add, addLp);
        add.setOnClickListener(v -> {
            String text = input.getText().toString().trim();
            if (text.isEmpty()) {
                error.setText("请粘贴节点链接");
                error.setVisibility(View.VISIBLE);
                return;
            }
            String decoded = SubFetcher.decodeSubscription(text);
            List<ProxyConfig.Node> parsed = ProxyConfig.parseSubscription(decoded);
            List<String> candidates = new ArrayList<>();
            int unsupported = 0;
            for (ProxyConfig.Node n : parsed) {
                if (!n.supported || n.host.isEmpty() || n.port <= 0) {
                    unsupported++;
                    continue;
                }
                candidates.add(n.raw);
            }
            List<String> mergedNodes = new ArrayList<>();
            for (ProxyConfig.Node cur : nodes) mergedNodes.add(cur.raw);
            int added = ManualNodes.appendNew(mergedNodes, candidates);
            List<String> savedManualNow = getSavedManualNodes();
            int newlySaved = ManualNodes.appendNew(savedManualNow, candidates);
            if (newlySaved > 0) saveSavedManualNodes(savedManualNow);
            if (added == 0 && newlySaved > 0) {
                statusView.setText("节点已在备选列表，已保存 " + newlySaved + " 个手动节点");
                dialog.dismiss();
                return;
            }
            if (added == 0) {
                error.setText(unsupported > 0 ? "节点不支持或无效" : "这些节点已经存在");
                error.setVisibility(View.VISIBLE);
                return;
            }
            StringBuilder sb = new StringBuilder();
            for (String raw : mergedNodes) sb.append(raw).append('\n');
            String merged = sb.toString();
            boolean backupMode = prefs.getBoolean("backup_mode", false);
            prefs.edit().putString("nodes", merged).apply();
            setNodes(merged, false, backupMode);
            statusView.setText("已手动添加 " + added + " 个节点"
                    + (unsupported > 0 ? "，忽略 " + unsupported + " 个不支持节点" : ""));
            dialog.dismiss();
        });
        box.addView(buttons, buttonsLp);

        dialog.setContentView(box);
        dialog.setCanceledOnTouchOutside(true);
        Window dw = dialog.getWindow();
        if (dw != null) {
            dw.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            dw.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            WindowManager.LayoutParams dwlp = dw.getAttributes();
            dwlp.dimAmount = 0.72f;
            dw.setAttributes(dwlp);
            dw.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
        dialog.show();
        if (dw != null) {
            int width = Math.min(dp(380),
                    getResources().getDisplayMetrics().widthPixels - dp(30));
            dw.setLayout(width, WindowManager.LayoutParams.WRAP_CONTENT);
        }
    }

    private void setNodes(String text, boolean fromUpdate, boolean backup) {
        ParsedNodes parsed = parseUsable(text);
        ++nodeGeneration;
        applyNodes(parsed, fromUpdate, backup);
    }

    private void applyNodes(ParsedNodes parsed, boolean fromUpdate, boolean backup) {
        nodes.clear();
        nodes.addAll(parsed.usable);
        int skipped = parsed.skipped;
        int selected = -1;
        for (int i = 0; i < nodes.size(); i++) {
            if (nodes.get(i).raw.equals(selectedRaw)) { selected = i; break; }
        }
        if (selected < 0 && !nodes.isEmpty()) {
            selected = 0;
            selectedRaw = nodes.get(0).raw;
            prefs.edit().putString("selected", selectedRaw).apply();
        }
        adapter.notifyDataSetChanged();
        nodeHeaderView.setText(backup ? "备选节点" : "节点列表");
        updateNodeCount();
        if (selected >= 0) {
            listView.setSelection(selected);
        }
        if (backup) {
            statusView.setText("备选快速节点：可用 " + nodes.size() + " 个" + (skipped > 0 ? "，忽略 " + skipped + " 个" : ""));
        } else if (fromUpdate) {
            statusView.setText("订阅更新成功：可用 " + nodes.size() + " 个" + (skipped > 0 ? "，忽略 " + skipped + " 个不支持/无效节点" : ""));
        } else {
            if (!ProxyVpnService.isRunning() && !VpnDnsService.isRunning()) {
                statusView.setText(nodes.isEmpty() ? "列表为空，可更新订阅或从「手动添加」一键导入" : "共 " + nodes.size() + " 个可用节点");
            }
        }
    }

    private void renderCard(boolean proxy, boolean standalone, boolean active) {
        ConnectionCard card = new ConnectionCard(proxy, standalone, active, ProxyVpnService.getActiveLink());
        boolean online = proxy || standalone;
        heroState.setText(card.title);
        heroDot.setBackground(circle(online ? C_GREEN : 0xFF586C84));
        heroChip.setText(card.badge);
        heroChip.setTextColor(online ? 0xFF7CF2C4 : 0xFFA4B7CC);
        heroChip.setBackground(rounded(online ? 0xFF102E28 : 0xFF162333,
                online ? 0xFF235C4C : 0xFF29405C, dp(20)));
        if (!vpnBusy()) statusView.setText(card.description);
        ProxyConfig.Node node = card.node;
        if (node == null) {
            infoView.setTextColor(0xFFA9BCD2);
            infoView.setText(standalone ? "未使用代理节点 · 其他网站直连"
                    : proxy ? "当前节点信息暂不可用" : "当前没有连接代理节点");
        } else {
            SpannableStringBuilder text = new SpannableStringBuilder("当前节点   ");
            text.setSpan(new ForegroundColorSpan(C_CYAN), 0, text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            int start = text.length();
            text.append(node.label());
            text.setSpan(new StyleSpan(Typeface.BOLD), start, text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            text.append("\n");
            start = text.length();
            text.append(node.protoUpper()).append("  ·  ").append(node.meta());
            text.setSpan(new ForegroundColorSpan(0xFFA9BCD2), start, text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            infoView.setTextColor(C_TEXT);
            infoView.setText(text);
        }
        adapter.notifyDataSetChanged();
    }

    private ProxyConfig.Node current() {
        for (ProxyConfig.Node n : nodes) if (n.raw.equals(selectedRaw)) return n;
        return null;
    }

    private void updateRunning(boolean on) {
        if (runningUiInitialized && runningUi == on) return;
        runningUiInitialized = true;
        runningUi = on;
        connectBtn.setText(on ? "断开" : "连接");
        if (on) {
            applyTile(connectBtn, rounded(0xFF2A1720, 0xFF5A303A, dp(16)), C_ROSE, C_ROSE);
        } else {
            applyTile(connectBtn, primaryTileBg(), Color.WHITE, Color.WHITE);
        }
        testBtn.setEnabled(on);
        testBtn.setAlpha(on ? 1f : 0.45f);
        testBtn.setTextColor(on ? C_CYAN : 0xFF73859A);
        testBtn.setBackground(rounded(on ? 0xFF102B35 : 0xFF111C28,
                on ? 0xFF2B6270 : 0xFF29384A, dp(14)));

    }

    private boolean vpnBusy() {
        return vpnPending || VpnDnsService.isBusy() || ProxyVpnService.isStarting();
    }

    private void updateGithubUi() {
        if (githubAccelBtn == null || githubSwitchCard == null) return;
        boolean proxy = ProxyVpnService.isRunning();
        boolean standalone = !proxy && VpnDnsService.isRunning();
        boolean active = proxy ? ProxyVpnService.isGithubActive() : standalone;
        updateRunning(proxy);
        renderCard(proxy, standalone, active);
        boolean busy = vpnBusy();
        githubSwitch.setEnabled(!busy);
        if (connectBtn != null) {
            connectBtn.setEnabled(!standalone && !busy);
            connectBtn.setAlpha(standalone || busy ? 0.4f : 1f);
        }
        boolean ghEnabled = !proxy && !busy;
        githubAccelBtn.setEnabled(ghEnabled);
        githubAccelBtn.setAlpha(ghEnabled || active ? 1f : 0.55f);
        githubAccelBtn.setText(proxy
                ? (active ? "加速中" : "GitHub 加速")
                : (active ? "关闭加速" : "GitHub 加速"));
        if (active) {
            applyTile(githubAccelBtn, rounded(0xFF102E28, 0xFF235C4C, dp(16)), 0xFF7CF2C4, 0xFF7CF2C4);
        } else {
            applyTile(githubAccelBtn, gradientBg(new int[]{0xFFFFEFC5, 0xFFF5D38B},
                    0xFFFFE9B0, dp(16)), 0xFF503710, 0xFF684512);
        }
        githubSwitchCard.setVisibility(proxy ? View.VISIBLE : View.GONE);
        boolean want = proxy && active;
        if (githubSwitch.isChecked() != want) {
            githubSwitchSyncing = true;
            githubSwitch.setChecked(want);
            githubSwitchSyncing = false;
        }
    }

    private void toggleGithubAccel() {
        if (vpnBusy() || ProxyVpnService.isRunning()) return;
        if (VpnDnsService.isRunning()) {
            statusView.setText("正在停止 GitHub 加速…");
            VpnDnsService.stop();
            updateGithubUi();
            return;
        }
        Intent prepare = VpnService.prepare(this);
        if (prepare != null) {
            startActivityForResult(prepare, REQ_GH_VPN);
        } else {
            startGithubAccel();
        }
    }

    private void startGithubAccel() {
        statusView.setText("正在启动 GitHub 加速…");
        requestVpn(new Intent(this, VpnDnsService.class));
    }

    private void requestVpn(Intent intent) {
        vpnPending = true;
        updateGithubUi();
        try {
            if (startService(intent) == null) throw new IllegalStateException();
        } catch (RuntimeException e) {
            vpnPending = false;
            updateGithubUi();
            statusView.setText("无法启动 VPN 服务");
        }
    }

    private void testConnection() {
        if (!ProxyVpnService.isRunning()) {
            statusView.setText("请先连接");
            return;
        }
        testBtn.setEnabled(false);
        statusView.setText("正在测试连接…");
        new Thread(() -> {
            String out;
            try {
                long start = System.currentTimeMillis();
                int code = fetchCode("https://www.gstatic.com/generate_204", 8000);
                long ms = System.currentTimeMillis() - start;
                if (code != 204) throw new RuntimeException("HTTP " + code);
                String ip = fetchExitIp();
                out = "连接正常 · " + ms + " ms" + (ip == null ? "" : " · 出口 IP " + ip);
            } catch (Throwable t) {
                out = "连接测试失败：" + (t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage());
            }
            final String msg = out;
            runOnUiThread(() -> {
                testBtn.setEnabled(ProxyVpnService.isRunning());
                statusView.setText(msg);
            });
        }, "nova-test").start();
    }

    private int fetchCode(String url, int timeoutMs) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection(
                new Proxy(Proxy.Type.HTTP, new InetSocketAddress("127.0.0.1", ProxyConfig.LOCAL_HTTP_PORT)));
        try {
            c.setConnectTimeout(timeoutMs);
            c.setReadTimeout(timeoutMs);
            c.setInstanceFollowRedirects(false);
            c.setRequestProperty("User-Agent", "NovaProxy/1.0");
            c.setRequestMethod("GET");
            return c.getResponseCode();
        } finally {
            c.disconnect();
        }
    }

    private String fetchExitIp() {
        try {
            HttpURLConnection c = (HttpURLConnection) new URL("https://api.ipify.org?format=json").openConnection(
                    new Proxy(Proxy.Type.HTTP, new InetSocketAddress("127.0.0.1", ProxyConfig.LOCAL_HTTP_PORT)));
            c.setConnectTimeout(6000);
            c.setReadTimeout(6000);
            c.setRequestProperty("User-Agent", "NovaProxy/1.0");
            try (BufferedReader r = new BufferedReader(new InputStreamReader(c.getInputStream(), "UTF-8"))) {
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = r.readLine()) != null) sb.append(line);
                return new JSONObject(sb.toString()).optString("ip", null);
            } finally {
                c.disconnect();
            }
        } catch (Throwable t) {
            return null;
        }
    }

    private void toggleProxy() {
        if (vpnBusy() || VpnDnsService.isRunning()) return;
        if (ProxyVpnService.isRunning()) {
            statusView.setText("正在断开…");
            requestVpn(new Intent(this, ProxyVpnService.class).setAction(ProxyVpnService.ACTION_STOP));
            return;
        }
        final ProxyConfig.Node n;
        ProxyConfig.Node cur = current();
        if (cur == null) {
            statusView.setText("请先选择节点");
            return;
        }
        n = cur;
        // Every manual connection starts accelerated. In-session restarts bypass this policy.
        prefs.edit().putBoolean("github_accel", true).apply();
        Intent prepare = VpnService.prepare(this);
        if (prepare != null) {
            startActivityForResult(prepare, REQ_VPN);
        } else {
            startProxy(n);
        }
    }

    private void startProxy(ProxyConfig.Node n) {
        statusView.setText("正在连接：" + n.label());
        Intent i = new Intent(this, ProxyVpnService.class)
                .setAction(ProxyVpnService.ACTION_START)
                .putExtra(ProxyVpnService.EXTRA_LINK, n.raw);
        requestVpn(i);
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_VPN) {
            if (resultCode == RESULT_OK) {
                ProxyConfig.Node n = current();
                if (n != null) startProxy(n);
            } else {
                statusView.setText("未授权 VPN，无法连接");
            }
        } else if (requestCode == REQ_GH_VPN) {
            if (resultCode == RESULT_OK) startGithubAccel();
            else statusView.setText("未授权 VPN，无法开启 GitHub 加速");
        }
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == AppUpdates.REQUEST_UPDATE_STORAGE && appUpdates != null) {
            appUpdates.onStoragePermissionResult(grantResults);
        }
    }

    private void updateSubscription(String url) {
        updateBtn.setEnabled(false);
        updateBtn.setText("更新中…");
        statusView.setText("正在更新订阅…");
        final int gen = ++nodeGeneration;
        new Thread(() -> {
            try {
                final String decoded = fetchSubscription(url);
                final boolean valid = decoded.contains("://");
                final ParsedNodes parsed = valid ? parseUsable(decoded) : null;
                runOnUiThread(() -> {
                    updateBtn.setEnabled(true);
                    updateBtn.setText("更新订阅");
                    if (isFinishing() || isDestroyed() || gen != nodeGeneration) return;
                    if (!valid || parsed.usable.isEmpty()) {
                        statusView.setText("订阅没有可用节点，已保留当前列表");
                        return;
                    }
                    persistCustomSub(url);
                    prefs.edit().putString("sub_url", url).apply();
                    applyNodes(parsed, true, false);
                    prefs.edit().putString("nodes", decoded).putBoolean("backup_mode", false).apply();
                });
            } catch (Throwable t) {
                runOnUiThread(() -> {
                    updateBtn.setEnabled(true);
                    updateBtn.setText("更新订阅");
                    if (isFinishing() || isDestroyed() || gen != nodeGeneration) return;
                    statusView.setText(t instanceof SubFetcher.Failure
                            ? "订阅更新失败：" + t.getMessage() : "订阅解析失败，已保留当前列表");
                });
            }
        }, "nova-sub-fetch").start();
    }

    @Override protected void onResume() {
        super.onResume();
        appUpdates.resume();
        if (!receiverRegistered) {
            IntentFilter f = new IntentFilter(ProxyVpnService.ACTION_STATE);
            f.addAction(VpnDnsService.ACTION_STATE);
            if (Build.VERSION.SDK_INT >= 33) registerReceiver(stateReceiver, f, Context.RECEIVER_NOT_EXPORTED);
            else registerReceiver(stateReceiver, f);
            receiverRegistered = true;
        }
        vpnPending = false;
        updateGithubUi();
    }

    @Override protected void onPause() {
        appUpdates.pause();
        super.onPause();
        if (receiverRegistered) {
            unregisterReceiver(stateReceiver);
            receiverRegistered = false;
        }
    }

    private void deleteNode(String raw) {
        if (ProxyVpnService.isRunning()) {
            String active = ProxyVpnService.getActiveLink();
            if (raw.equals(active) || (active == null && raw.equals(selectedRaw))) {
                statusView.setText("当前已连接的节点不能删除，请先断开连接");
                return;
            }
        }
        ProxyConfig.Node target = null;
        for (ProxyConfig.Node cur : nodes) {
            if (cur.raw.equals(raw)) { target = cur; break; }
        }
        if (target == null) return;
        showDeleteConfirmDialog(target);
    }

    private void showDeleteConfirmDialog(ProxyConfig.Node target) {
        final Dialog dialog = new Dialog(this);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(18), dp(20), dp(16));
        box.setBackground(rounded(0xFF101A27, 0xFF2B425E, dp(24)));
        box.setClipToOutline(true);

        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView badge = new TextView(this);
        badge.setText("×");
        badge.setTextSize(20);
        badge.setTextColor(C_ROSE);
        badge.setGravity(Gravity.CENTER);
        badge.setIncludeFontPadding(false);
        badge.setBackground(rounded(0xFF2A1B26, 0xFF5A2E3D, dp(12)));
        titleRow.addView(badge, new LinearLayout.LayoutParams(dp(40), dp(40)));
        LinearLayout titleCol = new LinearLayout(this);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams titleColLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        titleColLp.setMargins(dp(12), 0, 0, 0);
        TextView title = new TextView(this);
        title.setText("删除节点");
        title.setTextSize(17);
        title.setTextColor(C_TEXT);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setIncludeFontPadding(false);
        titleCol.addView(title);
        TextView subtitle = new TextView(this);
        subtitle.setText("确认后将从当前列表移除");
        subtitle.setTextSize(10.5f);
        subtitle.setTextColor(C_MUTED);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        subLp.setMargins(0, dp(4), 0, 0);
        titleCol.addView(subtitle, subLp);
        titleRow.addView(titleCol, titleColLp);
        box.addView(titleRow);

        LinearLayout infoBox = new LinearLayout(this);
        infoBox.setOrientation(LinearLayout.VERTICAL);
        infoBox.setPadding(dp(13), dp(10), dp(13), dp(10));
        infoBox.setBackground(rounded(0xFF0B141F, 0xFF243A54, dp(14)));
        LinearLayout.LayoutParams infoLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        infoLp.setMargins(0, dp(14), 0, 0);
        TextView nodeName = new TextView(this);
        nodeName.setText(target.label());
        nodeName.setTextSize(12.5f);
        nodeName.setTextColor(C_TEXT);
        nodeName.setTypeface(Typeface.DEFAULT_BOLD);
        nodeName.setMaxLines(2);
        nodeName.setEllipsize(TextUtils.TruncateAt.END);
        infoBox.addView(nodeName);
        TextView nodeMeta = new TextView(this);
        nodeMeta.setText(target.meta());
        nodeMeta.setTextSize(9.5f);
        nodeMeta.setTextColor(C_MUTED);
        nodeMeta.setSingleLine(true);
        nodeMeta.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams metaLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        metaLp.setMargins(0, dp(3), 0, 0);
        infoBox.addView(nodeMeta, metaLp);
        box.addView(infoBox, infoLp);

        boolean savedManual = getSavedManualNodes().contains(target.raw);
        TextView msg = new TextView(this);
        msg.setText(savedManual
                ? "确定删除这个节点吗？它也在手动节点库中，会一并移除。"
                : "确定删除这个节点吗？删除后可通过“更新订阅”重新获取。");
        msg.setTextSize(11f);
        msg.setTextColor(0xFFA9BCD2);
        msg.setLineSpacing(0, 1.15f);
        LinearLayout.LayoutParams msgLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        msgLp.setMargins(0, dp(12), 0, 0);
        box.addView(msg, msgLp);

        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams buttonsLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        buttonsLp.setMargins(0, dp(16), 0, 0);
        TextView cancel = new TextView(this);
        cancel.setText("取消");
        cancel.setTextSize(13);
        cancel.setTextColor(0xFFB5C7DD);
        cancel.setGravity(Gravity.CENTER);
        cancel.setPadding(0, dp(11), 0, dp(11));
        cancel.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), rounded(C_SURFACE_HI, C_BORDER, dp(14)), null));
        cancel.setOnClickListener(v -> dialog.dismiss());
        LinearLayout.LayoutParams cancelLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        cancelLp.setMargins(0, 0, dp(4), 0);
        buttons.addView(cancel, cancelLp);
        TextView confirm = new TextView(this);
        confirm.setText("删除");
        confirm.setTextSize(13);
        confirm.setTextColor(C_ROSE);
        confirm.setTypeface(Typeface.DEFAULT_BOLD);
        confirm.setGravity(Gravity.CENTER);
        confirm.setPadding(0, dp(11), 0, dp(11));
        confirm.setBackground(new RippleDrawable(ColorStateList.valueOf(0x55FF8092), rounded(0xFF2A1720, 0xFF5A303A, dp(14)), null));
        confirm.setOnClickListener(v -> { dialog.dismiss(); doDeleteNode(target.raw); });
        LinearLayout.LayoutParams confirmLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        confirmLp.setMargins(dp(4), 0, 0, 0);
        buttons.addView(confirm, confirmLp);
        box.addView(buttons, buttonsLp);

        dialog.setContentView(box);
        dialog.show();
    }

    private void doDeleteNode(String raw) {
        if (ProxyVpnService.isRunning()) {
            String active = ProxyVpnService.getActiveLink();
            if (raw.equals(active) || (active == null && raw.equals(selectedRaw))) {
                statusView.setText("当前已连接的节点不能删除，请先断开连接");
                return;
            }
        }
        int index = -1;
        for (int i = 0; i < nodes.size(); i++) {
            if (nodes.get(i).raw.equals(raw)) {
                index = i;
                break;
            }
        }
        if (index < 0) return;
        ++nodeGeneration;
        nodes.remove(index);
        boolean wasManual = false;
        List<String> manual = getSavedManualNodes();
        if (manual.remove(raw)) {
            saveSavedManualNodes(manual);
            wasManual = true;
        }
        StringBuilder sb = new StringBuilder();
        for (ProxyConfig.Node cur : nodes) sb.append(cur.raw).append('\n');
        boolean backupMode = prefs.getBoolean("backup_mode", false);
        if (raw.equals(selectedRaw)) {
            if (nodes.isEmpty()) selectedRaw = "";
            else selectedRaw = nodes.get(Math.min(index, nodes.size() - 1)).raw;
            prefs.edit().putString("selected", selectedRaw).apply();
        }
        prefs.edit().putString("nodes", sb.toString()).apply();
        adapter.notifyDataSetChanged();
        updateNodeCount();
        statusView.setText("已删除节点" + (wasManual ? "，并同步移除手动保存节点" : ""));
    }

    private static final class NodeHolder {
        View row;
        ColorDrawable rowBg;
        GradientDrawable barBg;
        TextView name;
        TextView meta;
        TextView latency;
        TextView copy;
        TextView delete;
    }

    private class NodeAdapter extends BaseAdapter {
        @Override public int getCount() { return nodes.size(); }
        @Override public Object getItem(int position) { return nodes.get(position); }
        @Override public long getItemId(int position) { return position; }

        @Override public View getView(int position, View convertView, ViewGroup parent) {
            ProxyConfig.Node n = nodes.get(position);
            boolean selected = n.raw.equals(selectedRaw);
            NodeHolder h;
            if (convertView == null) {
                LinearLayout row = new LinearLayout(MainActivity.this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(10), dp(6), dp(10), dp(6));
                h = new NodeHolder();
                h.row = row;
                h.rowBg = new ColorDrawable(Color.TRANSPARENT);
                row.setBackground(h.rowBg);

                View bar = new View(MainActivity.this);
                h.barBg = new GradientDrawable();
                h.barBg.setCornerRadius(dp(2));
                h.barBg.setColor(0x00000000);
                bar.setBackground(h.barBg);
                LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(dp(3), dp(26));
                barLp.setMargins(0, 0, dp(7), 0);
                row.addView(bar, barLp);

                LinearLayout col = new LinearLayout(MainActivity.this);
                col.setOrientation(LinearLayout.VERTICAL);

                h.name = new TextView(MainActivity.this);
                h.name.setTextSize(12.5f);
                h.name.setSingleLine(true);
                h.name.setEllipsize(android.text.TextUtils.TruncateAt.END);
                h.name.setIncludeFontPadding(false);
                col.addView(h.name);

                LinearLayout details = new LinearLayout(MainActivity.this);
                details.setGravity(Gravity.CENTER_VERTICAL);
                h.meta = new TextView(MainActivity.this);
                h.meta.setTextSize(9.5f);
                h.meta.setTextColor(C_MUTED);
                h.meta.setIncludeFontPadding(false);
                h.meta.setSingleLine(true);
                h.meta.setEllipsize(TextUtils.TruncateAt.MIDDLE);
                details.addView(h.meta, new LinearLayout.LayoutParams(0, -2, 1));

                h.latency = new TextView(MainActivity.this);
                h.latency.setTextSize(10f);
                h.latency.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
                h.latency.setIncludeFontPadding(false);
                h.latency.setSingleLine(true);
                h.latency.setGravity(Gravity.END);
                h.latency.setMinWidth(dp(68));
                // Reserve space independently of the address, including long measured delays.
                LinearLayout.LayoutParams latencyLp = new LinearLayout.LayoutParams(-2, -2);
                latencyLp.leftMargin = dp(4);
                details.addView(h.latency, latencyLp);
                LinearLayout.LayoutParams detailsLp = new LinearLayout.LayoutParams(-1, -2);
                detailsLp.topMargin = dp(3);
                col.addView(details, detailsLp);
                row.addView(col, new LinearLayout.LayoutParams(0, -2, 1));

                h.copy = new TextView(MainActivity.this);
                h.copy.setText("复制");
                h.copy.setTextSize(11);
                h.copy.setTextColor(C_CYAN);
                h.copy.setGravity(Gravity.CENTER);
                h.copy.setBackground(new RippleDrawable(ColorStateList.valueOf(0x3349F0FF),
                        rounded(0xFF152C39, 0xFF255066, dp(8)), null));
                LinearLayout.LayoutParams copyLp = new LinearLayout.LayoutParams(dp(44), dp(32));
                copyLp.leftMargin = dp(6);
                row.addView(h.copy, copyLp);

                h.delete = new TextView(MainActivity.this);
                h.delete.setText("×");
                h.delete.setTextSize(16);
                h.delete.setTextColor(C_ROSE);
                h.delete.setGravity(Gravity.CENTER);
                h.delete.setIncludeFontPadding(false);
                h.delete.setContentDescription("删除节点");
                h.delete.setBackground(new RippleDrawable(ColorStateList.valueOf(0x44FF8092),
                        rounded(0xFF2A1B26, 0xFF5A2E3D, dp(8)), null));
                LinearLayout.LayoutParams delLp = new LinearLayout.LayoutParams(dp(28), dp(28));
                delLp.setMargins(dp(8), 0, 0, 0);
                row.addView(h.delete, delLp);

                row.setLayoutParams(new AbsListView.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, dp(COMPACT_ROW_DP)));
                row.setTag(h);
                convertView = row;
            } else {
                h = (NodeHolder) convertView.getTag();
            }
            h.rowBg.setColor(selected ? 0xFF182B43 : Color.TRANSPARENT);
            boolean inUse = ProxyVpnService.isRunning() && n.raw.equals(ProxyVpnService.getActiveLink());
            h.barBg.setColor(inUse ? C_GREEN : selected ? C_CYAN : Color.TRANSPARENT);
            String prefix = inUse ? "使用中 · " : selected && ProxyVpnService.isRunning() ? "下次连接 · " : "";
            h.name.setText(prefix + n.label());
            h.name.setTextColor(inUse ? 0xFF7CF2C4 : selected ? C_TEXT : 0xFFC8D7E8);
            h.meta.setText(n.protoUpper() + " · " + n.host + ":" + n.port);
            String delay = !n.latencyTested ? "未测速" : n.latencyMs < 0 ? "不可达" : n.latencyMs + " ms";
            h.latency.setText(delay);
            h.latency.setTextColor(!n.latencyTested ? C_MUTED : n.latencyMs < 0 ? C_ROSE
                    : n.latencyMs < 500 ? C_GREEN : n.latencyMs < 1500 ? 0xFFF2CF85 : C_ROSE);
            h.latency.setContentDescription("节点延迟 " + delay);
            h.meta.setContentDescription(n.protoUpper() + " " + n.meta());
            h.copy.setContentDescription("复制节点链接 " + n.label());
            h.copy.setOnClickListener(v -> copyNode(n.raw));
            h.delete.setOnClickListener(v -> deleteNode(n.raw));
            return convertView;
        }
    }

    Dialog showUpdateDialog(String title, String versions, String message,
                            String later, String confirm, final Runnable action) {
        Modal modal = new Modal(title, message, "ic_refresh");
        if (versions != null) {
            TextView badge = modalText(versions, 16, C_CYAN);
            badge.setTypeface(Typeface.DEFAULT_BOLD);
            badge.setGravity(Gravity.CENTER);
            badge.setPadding(dp(8), dp(12), dp(8), dp(12));
            badge.setBackground(rounded(C_SURFACE_HI, C_BORDER, dp(14)));
            modal.content.addView(badge);
        }
        modal.button(later, false, false, () -> modal.dialog.dismiss());
        modal.button(confirm, true, false, () -> {
            modal.dialog.dismiss();
            action.run();
        });
        modal.show();
        return modal.dialog;
    }
}
