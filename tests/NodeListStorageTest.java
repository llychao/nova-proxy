package com.dsh.novaproxy;

import android.content.SharedPreferences;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class NodeListStorageTest {
    private static SharedPreferences preferences(Map<String, String> data) {
        return (SharedPreferences) Proxy.newProxyInstance(NodeListStorageTest.class.getClassLoader(),
                new Class<?>[]{SharedPreferences.class, SharedPreferences.Editor.class},
                (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "getString": return data.getOrDefault(args[0], (String) args[1]);
                        case "edit": return proxy;
                        case "putString": data.put((String) args[0], (String) args[1]); return proxy;
                        case "remove": data.remove(args[0]); return proxy;
                        case "apply": return null;
                        default: throw new AssertionError(method.getName());
                    }
                });
    }

    public static void main(String[] args) {
        Map<String, String> data = new HashMap<>();
        SharedPreferences prefs = preferences(data);
        if (NodeListStorage.loadCurrent(prefs) != null) throw new AssertionError("First launch");
        String saved = "trojan://test@192.0.2.1:443\ntrojan://test@192.0.2.2:443";
        data.put("manual_nodes", saved);
        data.put("nodes", saved + "\ntrojan://test@192.0.2.3:443");
        data.put("selected", saved.split("\n")[0]);
        data.put("sub_url", "https://example.org/sub");

        NodeListStorage.clearCurrent(prefs);
        SharedPreferences reopened = preferences(data);
        if (!"".equals(NodeListStorage.loadCurrent(reopened)) || data.containsKey("selected")
                || !saved.equals(data.get("manual_nodes")) || !data.containsKey("sub_url"))
            throw new AssertionError("Clear changed saved data or re-enabled initial nodes");

        List<String> current = new ArrayList<>();
        List<String> manual = ManualNodes.read(reopened.getString("manual_nodes", ""));
        if (ManualNodes.appendNew(current, manual) != 2 || !String.join("\n", current).equals(saved)
                || ManualNodes.appendNew(current, manual) != 0)
            throw new AssertionError("Manual import did not restore exactly the saved nodes");
    }
}
