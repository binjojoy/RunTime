package com.titandev.runtime.permission;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.os.Build;

/**
 * Android adapter for settings handoff: resolves the planned intent, verifies any vendor
 * shortcut with PackageManager, and lets {@link SettingsHandoffExecutor} fall back to the
 * public App Details page on launch failure.
 */
public final class SettingsHandoffLauncher {

    private SettingsHandoffLauncher() {
    }

    public static boolean launch(Context context, SettingsHandoffTarget target) {
        if (context == null) {
            return false;
        }
        OemGuidanceProfile profile = OemGuidanceProfile.detect(
                Build.MANUFACTURER,
                Build.DISPLAY,
                Build.VERSION.INCREMENTAL,
                Build.FINGERPRINT);
        String packageName = context.getPackageName();
        SettingsHandoffPlanner.Resolver resolver = spec -> canResolve(context, spec);
        SettingsHandoffPlanner.HandoffPlan plan =
                SettingsHandoffPlanner.plan(target, profile, packageName, resolver);
        SettingsHandoffExecutor.Launcher launcher = spec -> {
            Intent intent = toIntent(spec);
            context.startActivity(intent);
        };
        return SettingsHandoffExecutor.execute(plan, launcher).isLaunched();
    }

    static Intent toIntent(SettingsIntentSpec spec) {
        Intent intent = new Intent();
        if (spec.getAction() != null) {
            intent.setAction(spec.getAction());
        }
        if (spec.getData() != null) {
            intent.setData(Uri.parse(spec.getData()));
        }
        if (spec.isExplicitComponent()) {
            intent.setComponent(new ComponentName(
                    spec.getComponentPackage(), spec.getComponentClass()));
        }
        for (java.util.Map.Entry<String, String> extra : spec.getExtras().entrySet()) {
            intent.putExtra(extra.getKey(), extra.getValue());
        }
        return intent;
    }

    private static boolean canResolve(Context context, SettingsIntentSpec spec) {
        try {
            PackageManager packageManager = context.getPackageManager();
            if (spec.getComponentPackage() != null) {
                packageManager.getPackageInfo(spec.getComponentPackage(), 0);
            }
            Intent intent = toIntent(spec);
            ResolveInfo info = packageManager.resolveActivity(
                    intent, PackageManager.MATCH_DEFAULT_ONLY);
            if (info == null || info.activityInfo == null) {
                return false;
            }
            if (spec.getComponentPackage() != null) {
                return spec.getComponentPackage().equals(info.activityInfo.packageName)
                        && spec.getComponentClass().equals(info.activityInfo.name);
            }
            return true;
        } catch (PackageManager.NameNotFoundException ignored) {
            return false;
        } catch (RuntimeException ignored) {
            return false;
        }
    }
}
