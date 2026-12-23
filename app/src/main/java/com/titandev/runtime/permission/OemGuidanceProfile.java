package com.titandev.runtime.permission;

import java.util.Locale;

/**
 * Device/ROM profile used only to choose honest, device-specific manual settings guidance.
 *
 * <p>Detection uses public {@code Build} fields only (no reflection, hidden APIs or
 * vendor system properties). MIUI menu labels differ between MIUI/HyperOS versions, so only
 * a confirmed Xiaomi MIUI 14 build receives the MIUI 14 paths; everyone else receives generic
 * Android guidance.</p>
 */
public enum OemGuidanceProfile {
    OTHER_ANDROID,
    XIAOMI_MIUI_OTHER,
    XIAOMI_MIUI_14;

    public boolean isXiaomiMiui() {
        return this != OTHER_ANDROID;
    }

    public boolean isMiui14() {
        return this == XIAOMI_MIUI_14;
    }

    public static OemGuidanceProfile detect(
            String manufacturer,
            String display,
            String incremental,
            String fingerprint) {
        String mfr = safeLower(manufacturer);
        boolean xiaomiBrand = mfr.contains("xiaomi")
                || mfr.contains("redmi")
                || mfr.contains("poco");
        if (!xiaomiBrand) {
            return OTHER_ANDROID;
        }
        String identity = safeLower(display) + " "
                + safeLower(incremental) + " "
                + safeLower(fingerprint);
        boolean miuiMarker = identity.contains("miui")
                || identity.contains("hyperos")
                || identity.contains("hyper-os");
        boolean miui14Token = isMiui14Marker(display) || isMiui14Marker(incremental);
        if (miui14Token) {
            return XIAOMI_MIUI_14;
        }
        if (!miuiMarker) {
            return OTHER_ANDROID;
        }
        return XIAOMI_MIUI_OTHER;
    }

    private static boolean isMiui14Marker(String value) {
        String text = safeLower(value);
        if (text.isEmpty()) {
            return false;
        }
        if (text.contains("miui 14") || text.contains("miui14")
                || text.contains("miui_v14") || text.contains("miui-v14")
                || text.contains("miui v14")) {
            return true;
        }
        // Xiaomi MIUI 14 builds use incremental/display tokens such as "V14.0.3.0.TMOMIXM".
        int index = 0;
        while ((index = text.indexOf("v14", index)) >= 0) {
            boolean boundaryBefore = index == 0
                    || !Character.isLetterOrDigit(text.charAt(index - 1));
            int after = index + 3;
            boolean boundaryAfter = after >= text.length()
                    || text.charAt(after) == '.'
                    || text.charAt(after) == '_'
                    || text.charAt(after) == '-'
                    || Character.isWhitespace(text.charAt(after));
            if (boundaryBefore && boundaryAfter) {
                return true;
            }
            index = after;
        }
        return false;
    }

    private static String safeLower(String value) {
        return value == null ? "" : value.toLowerCase(Locale.ROOT);
    }
}
