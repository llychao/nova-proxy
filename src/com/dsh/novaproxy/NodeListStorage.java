package com.dsh.novaproxy;

import android.content.SharedPreferences;

final class NodeListStorage {
    private NodeListStorage() {}

    // Only an absent key means first launch. An empty string is an intentional clear.
    static String loadCurrent(SharedPreferences prefs) {
        return prefs.getString("nodes", null);
    }

    static void clearCurrent(SharedPreferences prefs) {
        prefs.edit().putString("nodes", "").remove("selected").apply();
    }
}
