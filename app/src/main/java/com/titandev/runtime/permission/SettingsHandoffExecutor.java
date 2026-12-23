package com.titandev.runtime.permission;

/**
 * Launches a planned settings intent and falls back to the public App Details page when a
 * best-effort vendor shortcut (or other settings page) cannot be launched.
 */
public final class SettingsHandoffExecutor {

    public interface Launcher {
        void launch(SettingsIntentSpec spec);
    }

    public static final class Result {
        private final boolean launched;
        private final boolean fallbackUsed;
        private final SettingsIntentSpec spec;

        Result(boolean launched, boolean fallbackUsed, SettingsIntentSpec spec) {
            this.launched = launched;
            this.fallbackUsed = fallbackUsed;
            this.spec = spec;
        }

        public boolean isLaunched() {
            return launched;
        }

        public boolean isFallbackUsed() {
            return fallbackUsed;
        }

        public SettingsIntentSpec getSpec() {
            return spec;
        }
    }

    private SettingsHandoffExecutor() {
    }

    public static Result execute(SettingsHandoffPlanner.HandoffPlan plan, Launcher launcher) {
        if (plan == null || launcher == null) {
            return new Result(false, false, null);
        }
        SettingsIntentSpec primary = plan.getPrimary();
        try {
            launcher.launch(primary);
            return new Result(true, false, primary);
        } catch (RuntimeException ignored) {
            SettingsIntentSpec fallback = plan.getFallback();
            if (fallback == null || fallback.equals(primary)) {
                return new Result(false, false, primary);
            }
            try {
                launcher.launch(fallback);
                return new Result(true, true, fallback);
            } catch (RuntimeException ignoredFallback) {
                return new Result(false, true, fallback);
            }
        }
    }
}
