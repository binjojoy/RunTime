package com.titandev.runtime.ui;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import org.junit.Test;

/**
 * UI-15 final integration / QA regression guards:
 * subtle 6% card shadow tint, normalized elevations, diagnostics typography/state colors,
 * appearance preview alignment, consent copy/top bar and onboarding action shape.
 */
public class Ui15FinalQaResourceTest {

    @Test
    public void subtleShadowUsesSixPercentTintAndDarkIsTransparent() throws IOException {
        String styles = read("app/src/main/res/values/styles.xml");
        assertTrue(styles.contains("<style name=\"Widget.RunTime.SubtleShadow\" parent=\"\">"));
        assertTrue(styles.contains("<item name=\"android:outlineAmbientShadowColor\">@color/rt_card_shadow</item>"));
        assertTrue(styles.contains("<item name=\"android:outlineSpotShadowColor\">@color/rt_card_shadow</item>"));

        String light = read("app/src/main/res/values/colors.xml");
        assertTrue(light.contains("<color name=\"rt_card_shadow\">#0F1D1A05</color>"));
        String dark = read("app/src/main/res/values-night/colors.xml");
        assertTrue(dark.contains("<color name=\"rt_card_shadow\">@android:color/transparent</color>"));
    }

    @Test
    public void layoutsUseNormalizedElevationDimensAndSubtleShadow() throws IOException {
        String layoutDir = "app/src/main/res/layout/";
        try (java.util.stream.Stream<Path> files = Files.list(root().resolve(layoutDir))) {
            for (Path file : (Iterable<Path>) files::iterator) {
                if (!file.toString().endsWith(".xml")) {
                    continue;
                }
                String layout = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
                String name = file.getFileName().toString();
                assertFalse(name + " has raw card elevation",
                        layout.contains("app:cardElevation=\"2dp\"") || layout.contains("app:cardElevation=\"6dp\"")
                                || layout.contains("app:cardElevation=\"8dp\""));
                assertFalse(name + " has raw view elevation",
                        layout.contains("android:elevation=\"2dp\"") || layout.contains("android:elevation=\"6dp\"")
                                || layout.contains("android:elevation=\"8dp\""));
            }
        }
        assertTrue(read(layoutDir + "activity_profile.xml").contains("@style/Widget.RunTime.SubtleShadow"));
        assertTrue(read(layoutDir + "fragment_settings.xml").contains("@style/Widget.RunTime.SubtleShadow"));
        assertTrue(read(layoutDir + "fragment_history.xml").contains("@style/Widget.RunTime.SubtleShadow"));
        assertTrue(read(layoutDir + "activity_consent_local_data.xml").contains("@style/Widget.RunTime.SubtleShadow"));
        assertTrue(read(layoutDir + "activity_welcome.xml").contains("@style/Widget.RunTime.SubtleShadow"));
        assertTrue(read(layoutDir + "activity_diagnostics.xml").contains("@style/Widget.RunTime.SubtleShadow"));
    }

    @Test
    public void diagnosticsFixesArePresent() throws IOException {
        String styles = read("app/src/main/res/values/styles.xml");
        assertTrue(styles.contains("name=\"RunTimeText.DiagLabelSm\""));
        int toggle = styles.indexOf("name=\"RunTimeText.DiagDetailsToggle\"");
        assertTrue(toggle > 0);
        String toggleBlock = styles.substring(toggle, styles.indexOf("</style>", toggle));
        assertTrue(toggleBlock.contains("@font/dm_sans_regular"));
        assertTrue(toggleBlock.contains("<item name=\"android:lineHeight\">14sp</item>"));

        String diag = read("app/src/main/res/layout/activity_diagnostics.xml");
        int stopBtn = diag.indexOf("android:id=\"@+id/btnStopSimulationTrip\"");
        assertTrue(stopBtn > 0);
        String stopBlock = diag.substring(stopBtn, diag.indexOf("/>", stopBtn));
        assertTrue(stopBlock.contains("@drawable/bg_control_surface_high"));
        assertTrue(stopBlock.contains("@color/rt_on_surface_variant"));
        assertTrue(diag.contains("android:paddingStart=\"@dimen/rt_space_xs\"\n                android:paddingEnd=\"@dimen/rt_space_xs\">"));
    }

    @Test
    public void appearancePreviewTimesBaselineAlignAndSubtitlesHaveNoGap() throws IOException {
        String appearance = read("app/src/main/res/layout/activity_appearance.xml");
        assertTrue(appearance.contains("android:baselineAligned=\"true\""));
        assertFalse(appearance.contains("android:gravity=\"bottom\""));
        String[] subtitles = {"tvModeLightSubtitle", "tvModeDarkSubtitle", "tvModeSystemSubtitle"};
        for (String id : subtitles) {
            int start = appearance.indexOf("android:id=\"@+id/" + id + "\"");
            assertTrue(start > 0);
            int end = appearance.indexOf("/>", start);
            String block = appearance.substring(start, end);
            assertFalse(id + " should not add extra top margin", block.contains("layout_marginTop"));
        }
    }

    @Test
    public void consentAndLegalCopyMatchDesign() throws IOException {
        String strings = read("app/src/main/res/values/strings.xml");
        assertTrue(strings.contains("Accept the agreement above to continue."));
        assertFalse(strings.contains("Accept the agreement above to start RunTime."));
        String consent = read("app/src/main/res/layout/activity_consent_local_data.xml");
        assertTrue(consent.contains("@layout/view_top_bar_back_wide"));
        assertTrue(read("app/src/main/res/layout/activity_privacy_policy.xml")
                .contains("@layout/view_top_bar_back_wide"));
        assertTrue(read("app/src/main/res/layout/activity_terms.xml")
                .contains("@layout/view_top_bar_back_wide"));
        String welcome = read("app/src/main/res/layout/activity_welcome.xml");
        assertTrue(welcome.contains("@drawable/bg_onboarding_text_action"));
    }

    private static String read(String relativePath) throws IOException {
        Path path = root().resolve(relativePath);
        assertTrue("Missing file: " + path, Files.isRegularFile(path));
        return new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
    }

    private static Path root() {
        Path cwd = Paths.get(System.getProperty("user.dir"));
        Path[] candidates = {
                cwd,
                cwd.getParent(),
                cwd.getParent() == null ? null : cwd.getParent().getParent()
        };
        for (Path candidate : candidates) {
            if (candidate != null
                    && Files.isRegularFile(candidate.resolve("app/src/main/res/values/strings.xml"))) {
                return candidate;
            }
        }
        return cwd;
    }
}
