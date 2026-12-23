package io.github.vasilkalchev.nodoff;

import android.content.Context;
import android.provider.Settings;
import android.util.Log;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * TCL's TGuard memory manager kills background processes, accessibility services included,
 * within seconds of boot and keeps doing it. Its debug dump command can add packages to its
 * kill whitelist, which lasts until reboot, so IdleService calls this every time it starts.
 * Needs android.permission.DUMP and PACKAGE_USAGE_STATS (TCL checks both), granted over adb. Whitelists every package that has an
 * enabled accessibility service, so other key-handling apps (Button Mapper) survive too.
 */
final class GuardWhitelist {
    private static final String TAG = "IdleAutoOff";
    private static final String GUARD = "com.tcl.guard/.memorymanager.TGuardService";

    private GuardWhitelist() {}

    static void applyAsync(Context c) {
        Set<String> pkgs = new LinkedHashSet<>();
        pkgs.add(c.getPackageName());
        String list = Settings.Secure.getString(c.getContentResolver(),
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (list != null) {
            for (String s : list.split(":")) {
                int slash = s.indexOf('/');
                if (slash > 0) pkgs.add(s.substring(0, slash));
            }
        }
        new Thread(() -> apply(pkgs), "guard-whitelist").start();
    }

    private static void apply(Set<String> pkgs) {
        try {
            String dump = run("dumpsys", "activity", "service", GUARD);
            Set<String> listed = new LinkedHashSet<>();
            for (String line : dump.split("\n")) {
                String t = line.trim();
                if (t.startsWith("KillWhiteList:")) listed.add(t.substring(14).trim());
            }
            Set<String> missing = new LinkedHashSet<>(pkgs);
            missing.removeAll(listed);
            if (missing.isEmpty()) return;
            String out = run("dumpsys", "activity", "service", GUARD, "--ma", "mKillWhiteList",
                    String.join(",", missing));
            if (out.contains("Permission Denial")) {
                Log.w(TAG, "TGuard whitelist refused: " + out.trim());
            } else {
                Log.i(TAG, "TGuard kill whitelist += " + missing);
            }
        } catch (Exception e) {
            Log.w(TAG, "TGuard whitelist failed", e);
        }
    }

    private static String run(String... cmd) throws Exception {
        Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
        StringBuilder out = new StringBuilder();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
            String line;
            while ((line = r.readLine()) != null) out.append(line).append('\n');
        }
        p.waitFor();
        return out.toString();
    }
}
