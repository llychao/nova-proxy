package com.dsh.novaproxy;

import java.util.*;

public class ManualNodesTest {
    static volatile List<String> result;

    static long run(boolean baseline, String saved, List<String> current) {
        long start = System.nanoTime();
        List<String> merged = new ArrayList<>(current);
        if (baseline) {
            List<String> out = new ArrayList<>();
            for (String line : saved.split("\n")) {
                String v = line.trim();
                if (!v.isEmpty() && !out.contains(v)) out.add(v);
            }
            for (String v : out) if (!merged.contains(v)) merged.add(v);
        } else {
            ManualNodes.appendNew(merged, ManualNodes.read(saved));
        }
        result = merged;
        return System.nanoTime() - start;
    }

    public static void main(String[] args) {
        List<String> rows = ManualNodes.read(" a \r\nb\na\n\n");
        if (ManualNodes.appendNew(rows, Arrays.asList("b", "c", "c", "d")) != 2
                || !rows.equals(Arrays.asList("a", "b", "c", "d"))
                || ManualNodes.appendNew(rows, Arrays.asList("c", "c")) != 0)
            throw new AssertionError("Duplicate or ordering error");

        List<String> savedOnly = ManualNodes.read("a\nb");
        List<String> activeRows = new ArrayList<>(savedOnly);
        savedOnly.remove("a");
        if (ManualNodes.appendNew(activeRows, Collections.singletonList("a")) != 0
                || ManualNodes.appendNew(savedOnly, Collections.singletonList("a")) != 1)
            throw new AssertionError("Cannot re-save an existing candidate");
        savedOnly.clear();
        if (!activeRows.equals(Arrays.asList("a", "b")) || !ManualNodes.read("").isEmpty())
            throw new AssertionError("Clearing saved links affected candidates");

        List<String> current = new ArrayList<>();
        StringBuilder data = new StringBuilder();
        for (int i = 0; i < 2000; i++) {
            current.add("trojan://test@node" + i + ".example:443");
            data.append("trojan://test@node").append(i + 1000).append(".example:443\n");
        }
        String saved = data.toString();
        long[] old = new long[15], updated = new long[15];
        for (int i = -10; i < old.length; i++) {
            long a = run(true, saved, current);
            List<String> expected = result;
            long b = run(false, saved, current);
            if (!expected.equals(result) || result.size() != 3000) throw new AssertionError();
            if (i >= 0) {
                old[i] = a;
                updated[i] = b;
            }
        }
        Arrays.sort(old);
        Arrays.sort(updated);
        System.out.printf("Median %.3f ms -> %.3f ms (%.1fx)%n",
                old[7]/1e6, updated[7]/1e6, (double) old[7]/updated[7]);
    }
}
