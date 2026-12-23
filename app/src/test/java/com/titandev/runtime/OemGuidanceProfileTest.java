package com.titandev.runtime;

import com.titandev.runtime.permission.OemGuidanceProfile;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class OemGuidanceProfileTest {

    @Test
    public void xiaomiMiui14Build_isDetectedFromPublicBuildFields() {
        OemGuidanceProfile profile = OemGuidanceProfile.detect(
                "Xiaomi",
                "MIUI 14",
                "V14.0.3.0.TMOMIXM",
                "Xiaomi/taoyao:13/TKQ1.221114.001/V14.0.3.0.TMOMIXM:user/release-keys");
        assertEquals(OemGuidanceProfile.XIAOMI_MIUI_14, profile);
        assertTrue(profile.isXiaomiMiui());
        assertTrue(profile.isMiui14());
    }

    @Test
    public void redmiIncrementalV14_isDetectedAsMiui14() {
        OemGuidanceProfile profile = OemGuidanceProfile.detect(
                "Redmi",
                "MIUI",
                "V14.0.1.0.SMOMIXM",
                "Redmi/...:12/...");
        assertEquals(OemGuidanceProfile.XIAOMI_MIUI_14, profile);
    }

    @Test
    public void xiaomiV14Incremental_withoutMiuiLiteral_isStillMiui14() {
        OemGuidanceProfile profile = OemGuidanceProfile.detect(
                "Xiaomi",
                "TKQ1.221114.001",
                "V14.0.3.0.TMOMIXM",
                "Xiaomi/taoyao/taoyao:13/TKQ1.221114.001/V14.0.3.0.TMOMIXM:user/release-keys");
        assertEquals(OemGuidanceProfile.XIAOMI_MIUI_14, profile);
    }

    @Test
    public void otherMiuiOrHyperOs_isNotLabelledMiui14() {
        OemGuidanceProfile profile = OemGuidanceProfile.detect(
                "Xiaomi",
                "HyperOS",
                "OS1.0.2.0.TMOMIXM",
                "Xiaomi/taoyao:14/UKQ1.231003.002/OS1.0.2.0:user/release-keys");
        assertEquals(OemGuidanceProfile.XIAOMI_MIUI_OTHER, profile);
        assertTrue(profile.isXiaomiMiui());
        assertFalse(profile.isMiui14());
    }

    @Test
    public void standardAndroidBuild_isGeneric() {
        assertEquals(OemGuidanceProfile.OTHER_ANDROID,
                OemGuidanceProfile.detect(
                        "Google",
                        "Pixel 8",
                        "AP2A.240805.005",
                        "google/shiba/shiba:14/AP2A.240805.005/...:user/release-keys"));
        assertEquals(OemGuidanceProfile.OTHER_ANDROID,
                OemGuidanceProfile.detect("samsung", "One UI", "V14.0", ""));
        assertEquals(OemGuidanceProfile.OTHER_ANDROID,
                OemGuidanceProfile.detect(null, null, null, null));
    }
}
