package com.dsh.novaproxy;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

final class AppRouting {
    static final String KEY = "direct_apps";
    private static final Set<String> DEFAULTS = new HashSet<>(Arrays.asList(
            "com.tencent.mm", "com.ss.android.ugc.aweme", "com.ss.android.ugc.aweme.lite",
            "com.eastmoney.android", "com.hexin.plat.android", "com.autonavi.minimap"));

    static final class App {
        final String pkg;
        final String label;
        App(String pkg, String label) { this.pkg = pkg; this.label = label; }
    }

    static List<App> installed(Context context) {
        PackageManager pm = context.getPackageManager();
        List<App> apps = new ArrayList<>();
        for (ApplicationInfo info : pm.getInstalledApplications(0)) {
            if (context.getPackageName().equals(info.packageName)) continue;
            if (pm.checkPermission("android.permission.INTERNET", info.packageName)
                    != PackageManager.PERMISSION_GRANTED) continue;
            // Include launchable system apps, plus all user-installed internet apps.
            if ((info.flags & ApplicationInfo.FLAG_SYSTEM) != 0
                    && pm.getLaunchIntentForPackage(info.packageName) == null) continue;
            apps.add(new App(info.packageName, info.loadLabel(pm).toString()));
        }
        java.text.Collator collation = java.text.Collator.getInstance(java.util.Locale.CHINA);
        java.util.Collections.sort(apps, (a, b) -> collation.compare(a.label, b.label));
        return apps;
    }

    static Set<String> direct(SharedPreferences prefs, List<App> installed) {
        if (prefs.contains(KEY))
            return new HashSet<>(prefs.getStringSet(KEY, java.util.Collections.emptySet()));
        Set<String> result = new HashSet<>(DEFAULTS);
        // The package name for this app is unknown. Resolve its displayed name locally.
        for (App app : installed) {
            if ("盈界".equals(app.label.trim())) result.add(app.pkg);
        }
        return result;
    }

    private AppRouting() {}
}
