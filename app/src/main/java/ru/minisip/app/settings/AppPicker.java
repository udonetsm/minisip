package ru.minisip.app.settings;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Dialog for selecting the split tunneling app package list.
 */
public final class AppPicker {

    public interface Listener {
        /** Newline-separated package names; empty if nothing is selected. */
        void onSelected(String packages);
    }

    private AppPicker() {
    }

    /**
     * Lists launchable apps except this one. Nothing is reported if the dialog is cancelled.
     *
     * @param selected whitespace-separated package names to pre-check
     */
    public static void show(Context ctx, String selected, Listener listener) {
        PackageManager pm = ctx.getPackageManager();
        Intent main = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        List<String> pkgs = new ArrayList<>(), names = new ArrayList<>();
        List<ResolveInfo> all = pm.queryIntentActivities(main, 0);
        all.sort((a, b) -> a.loadLabel(pm).toString().compareToIgnoreCase(b.loadLabel(pm).toString()));
        String self = ctx.getPackageName();
        for (ResolveInfo r : all) {
            String p = r.activityInfo.packageName;
            if (p.equals(self) || pkgs.contains(p)) continue;
            pkgs.add(p);
            names.add(r.loadLabel(pm) + "\n" + p);
        }
        Set<String> chosen = new HashSet<>();
        Collections.addAll(chosen, selected.split("\\s+"));
        boolean[] on = new boolean[pkgs.size()];
        for (int i = 0; i < on.length; i++) on[i] = chosen.contains(pkgs.get(i));
        new MaterialAlertDialogBuilder(ctx)
                .setTitle("Apps that use the VPN")
                .setMultiChoiceItems(names.toArray(new String[0]), on, (d, i, c) -> on[i] = c)
                .setPositiveButton("OK", (d, w) -> {
                    StringBuilder sb = new StringBuilder();
                    for (int i = 0; i < on.length; i++)
                        if (on[i]) sb.append(pkgs.get(i)).append('\n');
                    listener.onSelected(sb.toString().trim());
                })
                .setNegativeButton("Cancel", null)
                .show();
    }
}
