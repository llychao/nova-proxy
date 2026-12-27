package com.dsh.novaproxy;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

final class ManualNodes {
    private ManualNodes() {}

    static List<String> read(String raw) {
        List<String> result = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (String line : raw.split("\n")) {
            String value = line.trim();
            if (!value.isEmpty() && seen.add(value)) result.add(value);
        }
        return result;
    }

    // Preserve existing rows and append only the first occurrence of each new link.
    static int appendNew(List<String> current, List<String> incoming) {
        Set<String> seen = new HashSet<>(current);
        int before = current.size();
        for (String raw : incoming) {
            if (seen.add(raw)) current.add(raw);
        }
        return current.size() - before;
    }
}
