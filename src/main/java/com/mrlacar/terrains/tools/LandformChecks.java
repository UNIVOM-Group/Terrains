package com.mrlacar.terrains.tools;

import it.unimi.dsi.fastutil.doubles.DoubleArrayList;

import java.util.Arrays;
import java.util.Locale;

final class LandformChecks {
    private final StringBuilder verdicts = new StringBuilder();
    private final StringBuilder details = new StringBuilder();
    private int failed;

    void check(boolean pass, String format, Object... values) {
        if (!pass) {
            failed++;
        }
        verdicts.append(pass ? "  PASS  " : "  FAIL  ").append(String.format(Locale.ROOT, format, values)).append('\n');
    }

    void info(String format, Object... values) {
        verdicts.append("  info  ").append(String.format(Locale.ROOT, format, values)).append('\n');
    }

    void detail(String format, Object... values) {
        details.append("  ").append(String.format(Locale.ROOT, format, values)).append('\n');
    }

    String report(String title, long startNanos) {
        return title + "\n\nTargets (" + (failed == 0 ? "all passed" : failed + " FAILED") + ")\n" + verdicts + "\nDetails\n" + details
                + String.format(Locale.ROOT, "%n%.0f s%n", (System.nanoTime() - startNanos) / 1.0e9);
    }

    static double quantile(DoubleArrayList values, double share) {
        if (values.isEmpty()) {
            return Double.NaN;
        }
        double[] sorted = values.toDoubleArray();
        Arrays.sort(sorted);
        return sorted[Math.min(sorted.length - 1, (int) Math.floor(share * sorted.length))];
    }

    static String spread(DoubleArrayList values) {
        return values.isEmpty() ? "none" : String.format(Locale.ROOT, "%.1f / %.1f / %.1f / %.1f / %.1f (n %d)", quantile(values, 0), quantile(values, 0.1),
                quantile(values, 0.5), quantile(values, 0.9), quantile(values, 1), values.size());
    }
}
