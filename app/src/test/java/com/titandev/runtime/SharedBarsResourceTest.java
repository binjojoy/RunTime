package com.titandev.runtime;

import org.junit.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * Guards the UI-01 shared-bar and icon contract against accidental regressions.
 * Reads repository resources directly so it runs as a pure-JVM unit test without Robolectric.
 */
public class SharedBarsResourceTest {

    private static final String[] CANONICAL_ICONS_ADDED_WITH_UI_01 = {
            "arrow_downward", "arrow_upward", "departure_board", "summarize", "expand_less"
    };

    @Test
    public void iconMapListsEveryCanonicalIconWithOutlinedAndFilledVectors() throws IOException {
        Path res = resDir();
        Path map = repoRoot().resolve("ICON_RESOURCE_MAP.md");
        assertTrue("ICON_RESOURCE_MAP.md must exist at repository root", Files.isRegularFile(map));

        String markdown = read(map);
        Pattern row = Pattern.compile(
                "^\\| `([a-z0-9_]+)` \\| `@drawable/ic_([a-z0-9_]+)` "
                        + "\\| `@drawable/ic_([a-z0-9_]+)_filled` \\|$",
                Pattern.MULTILINE);
        Matcher matcher = row.matcher(markdown);
        Set<String> names = new HashSet<>();
        int count = 0;
        while (matcher.find()) {
            String name = matcher.group(1);
            assertTrue("Outlined mapping must match icon name: " + name,
                    name.equals(matcher.group(2)));
            assertTrue("Filled mapping must match icon name: " + name,
                    name.equals(matcher.group(3)));
            assertTrue("Duplicate icon mapping: " + name, names.add(name));
            count++;

            Path outlined = res.resolve("drawable").resolve("ic_" + name + ".xml");
            Path filled = res.resolve("drawable").resolve("ic_" + name + "_filled.xml");
            assertTrue("Missing outlined vector for " + name, Files.isRegularFile(outlined));
            assertTrue("Missing filled vector for " + name, Files.isRegularFile(filled));
            assertVector(outlined, name, false);
            assertVector(filled, name, true);
        }
        assertTrue("Expected at least 112 canonical HTML icons, found " + count, count >= 112);
        for (String required : CANONICAL_ICONS_ADDED_WITH_UI_01) {
            assertTrue("Mapping must include literal/dynamic HTML icon: " + required,
                    names.contains(required));
        }
    }

    @Test
    public void layoutIconReferencesDeclareExplicitTint() throws IOException {
        List<String> missingTint = new ArrayList<>();
        Files.walk(resDir().resolve("layout"))
                .filter(path -> path.toString().endsWith(".xml"))
                .forEach(path -> {
                    String xml;
                    try {
                        xml = read(path);
                    } catch (IOException e) {
                        throw new RuntimeException(e);
                    }
                    Matcher tags = Pattern.compile("<[A-Za-z0-9_.]+\\b[^>]*>", Pattern.DOTALL)
                            .matcher(xml);
                    while (tags.find()) {
                        String tag = tags.group();
                        if (!tag.contains("@drawable/ic_") || tag.contains("@drawable/ic_launcher_")) {
                            continue;
                        }
                        if (!tag.toLowerCase().contains("tint=")) {
                            missingTint.add(path.getFileName() + " -> " + tag.replaceAll("\\s+", " "));
                        }
                    }
                });
        assertTrue("Every layout icon reference must set a tint: " + missingTint, missingTint.isEmpty());
    }

    @Test
    public void bottomNavDefinesOnlyHomeHistoryAndRoutesAndOnlyAppearsInMainShell()
            throws IOException {
        Path res = resDir();
        Path nav = res.resolve("layout").resolve("view_bottom_nav.xml");
        String navXml = read(nav);
        assertTrue(navXml.contains("@+id/nav_home"));
        assertTrue(navXml.contains("@+id/nav_history"));
        assertTrue(navXml.contains("@+id/nav_routes"));
        assertFalse("Add route must not be a bottom-navigation destination",
                navXml.contains("nav_add_route"));
        assertTrue(navXml.contains("@drawable/bg_bottom_nav_pill"));
        assertTrue(navXml.contains("@color/rt_bottom_nav_item_selected"));
        assertTrue(navXml.contains("@drawable/ic_home"));
        assertTrue(navXml.contains("@drawable/ic_history"));
        assertTrue(navXml.contains("@drawable/ic_alt_route"));
        assertTrue(navXml.contains("android:minHeight=\"@dimen/rt_touch_target_min\""));
        assertTrue(navXml.contains("android:paddingHorizontal=\"@dimen/rt_space_lg\""));
        assertTrue(navXml.contains("android:paddingVertical=\"@dimen/rt_space_sm\""));

        String strings = read(res.resolve("values").resolve("strings.xml"));
        assertTrue(strings.contains("<string name=\"nav_home\">Home</string>"));
        assertTrue(strings.contains("<string name=\"nav_history\">History</string>"));
        assertTrue(strings.contains("<string name=\"nav_routes\">Routes</string>"));

        Path layoutDir = res.resolve("layout");
        List<String> usersOfBottomNav = new ArrayList<>();
        Files.list(layoutDir)
                .filter(path -> path.toString().endsWith(".xml"))
                .forEach(path -> {
                    try {
                        if (read(path).contains("@layout/view_bottom_nav")) {
                            usersOfBottomNav.add(path.getFileName().toString());
                        }
                    } catch (IOException e) {
                        throw new RuntimeException(e);
                    }
                });
        assertTrue("Bottom navigation must only be included by activity_main.xml, found "
                + usersOfBottomNav, usersOfBottomNav.size() == 1
                && usersOfBottomNav.get(0).equals("activity_main.xml"));
    }

    @Test
    public void sharedTopBarsMatchFinalStylesAndGeometry() throws IOException {
        Path layout = resDir().resolve("layout");

        String brand = read(layout.resolve("view_top_bar_brand.xml"));
        assertTrue(brand.contains("@drawable/ic_runtime_bus_mark"));
        assertTrue(brand.contains("@drawable/ic_person"));
        assertTrue(brand.contains("@drawable/bg_profile_action"));
        assertTrue(brand.contains("@style/TextAppearance.RunTime.HeadlineLg"));
        assertTrue(brand.contains("@dimen/rt_touch_target_min"));

        String root = read(layout.resolve("view_top_bar_root.xml"));
        assertTrue(root.contains("@style/TextAppearance.RunTime.HeadlineLg"));
        assertTrue(root.contains("@style/TextAppearance.RunTime.BodyMd"));
        assertTrue(root.contains("android:layout_marginTop=\"@dimen/rt_space_xs\""));

        String back = read(layout.resolve("view_top_bar_back.xml"));
        assertTrue(back.contains("@drawable/ic_arrow_back"));
        assertTrue(back.contains("@style/TextAppearance.RunTime.HeadlineMd"));
        assertTrue(back.contains("android:layout_marginStart=\"-8dp\""));
        assertTrue(back.contains("android:visibility=\"gone\""));

        String live = read(layout.resolve("view_top_bar_live_timeline.xml"));
        assertTrue(live.contains("@style/TextAppearance.RunTime.TitleLg"));
        assertTrue(live.contains("@style/TextAppearance.RunTime.NumSm"));
        assertTrue(live.contains("@drawable/ic_expand_more"));
        assertTrue(live.contains("@drawable/ic_more_vert"));
        assertTrue(live.contains("android:minHeight=\"36dp\""));
        assertTrue(live.contains("android:layout_marginTop=\"-4dp\""));
        assertTrue(live.contains("android:layout_marginBottom=\"-4dp\""));

        String compass = read(layout.resolve("view_top_bar_compass.xml"));
        assertTrue(compass.contains("@style/TextAppearance.RunTime.TitleLg"));
        assertTrue(compass.contains("@style/TextAppearance.RunTime.NumSm"));
        assertFalse("Prototype-only preview selector must never become a product header control",
                compass.contains("compass-state-select"));
        assertFalse(compass.contains("State preview"));
        assertFalse(compass.contains("Preview state"));

        assertTrue(read(layout.resolve("fragment_home.xml"))
                .contains("@layout/view_top_bar_brand"));
        assertTrue(read(layout.resolve("fragment_history.xml"))
                .contains("@layout/view_top_bar_root"));
        assertTrue(read(layout.resolve("fragment_routes.xml"))
                .contains("@layout/view_top_bar_root"));
        assertTrue(read(layout.resolve("activity_timeline.xml"))
                .contains("@layout/view_top_bar_live_timeline"));
        assertTrue(read(layout.resolve("activity_add_corridor.xml"))
                .contains("@layout/view_top_bar_back"));
        assertTrue(read(layout.resolve("fragment_settings.xml"))
                .contains("@layout/view_top_bar_back"));
        assertTrue(read(layout.resolve("activity_diagnostics.xml"))
                .contains("@layout/view_top_bar_back"));
    }

    @Test
    public void headerTypographyUsesAuthoritativeMediumFontWithNormalStyle() throws IOException {
        Path res = resDir();
        String type = read(res.resolve("values").resolve("type.xml"));

        assertTextStyle(type, "HeadlineLg", "dm_sans_medium", "22sp", "28sp", "-0.018");
        assertTextStyle(type, "HeadlineMd", "dm_sans_medium", "20sp", "26sp", "-0.015");
        assertTextStyle(type, "TitleLg", "dm_sans_medium", "18sp", "24sp", "-0.011");
        assertTextStyle(type, "TitleMd", "dm_sans_medium", "16sp", "22sp", null);

        String layouts = allLayoutXml();
        assertFalse("Layouts must not force synthetic bold headers",
                layouts.contains("android:textStyle=\"bold\""));
        assertFalse("Layouts must not apply synthetic bold via fontWeight",
                layouts.contains("android:fontWeight=\"bold\""));
        assertFalse("Layouts must not apply fake bold", layouts.contains("android:fakeBold"));
    }

    @Test
    public void freshLaunchLoadsHomeInsteadOfRelyingOnTabChangedGuard() throws IOException {
        Path activity = resDir().getParent().resolve("java").resolve("com")
                .resolve("titandev").resolve("runtime").resolve("MainActivity.java");
        String source = read(activity);
        Pattern freshLaunch = Pattern.compile(
                "if\\s*\\(savedInstanceState\\s*!=\\s*null\\)\\s*\\{.*?\\}\\s*else\\s*\\{"
                        + ".*?selectedTabId\\s*=\\s*R\\.id\\.nav_home;"
                        + ".*?updateBottomNavSelection\\(\\);"
                        + ".*?switchFragment\\(new\\s+HomeFragment\\(\\)\\);"
                        + ".*?\\}",
                Pattern.DOTALL);
        assertTrue("Fresh launch must load HomeFragment even when selectedTabId already "
                + "defaults to nav_home", freshLaunch.matcher(source).find());
    }

    private static void assertTextStyle(
            String type,
            String styleName,
            String font,
            String size,
            String lineHeight,
            String letterSpacing) {
        Pattern block = Pattern.compile(
                "<style\\s+name=\"TextAppearance\\.RunTime\\." + styleName
                        + "\"[^>]*>(.*?)</style>",
                Pattern.DOTALL);
        Matcher matcher = block.matcher(type);
        assertTrue("Missing TextAppearance.RunTime." + styleName, matcher.find());
        String body = matcher.group(1);
        assertTrue(styleName + " must use " + font,
                body.contains("<item name=\"android:fontFamily\">@font/" + font + "</item>"));
        assertTrue(styleName + " must use " + size,
                body.contains("<item name=\"android:textSize\">" + size + "</item>"));
        assertTrue(styleName + " must use line height " + lineHeight,
                body.contains("<item name=\"lineHeight\">" + lineHeight + "</item>"));
        if (letterSpacing != null) {
            assertTrue(styleName + " must use letter spacing " + letterSpacing,
                    body.contains("<item name=\"android:letterSpacing\">" + letterSpacing + "</item>"));
        }
        assertTrue(styleName + " must explicitly force normal (non-synthetic-bold) text style",
                body.contains("<item name=\"android:textStyle\">normal</item>"));
    }

    private static String allLayoutXml() throws IOException {
        StringBuilder all = new StringBuilder();
        Files.walk(resDir().resolve("layout"))
                .filter(path -> path.toString().endsWith(".xml"))
                .forEach(path -> {
                    try {
                        all.append(read(path)).append('\n');
                    } catch (IOException e) {
                        throw new RuntimeException(e);
                    }
                });
        return all.toString();
    }

    private static void assertVector(Path path, String name, boolean filled) throws IOException {
        String xml = read(path);
        assertTrue(name + " vector width must be 24dp", xml.contains("android:width=\"24dp\""));
        assertTrue(name + " vector must use the canonical 960 viewport",
                xml.contains("android:viewportWidth=\"960\""));
        assertTrue(name + " vector must be a white-filled path for explicit tinting",
                xml.contains("android:fillColor=\"#FFFFFFFF\""));
        assertTrue(name + " vector must contain path data", xml.contains("android:pathData="));
        if (filled) {
            assertTrue("Filled vector must exist at " + path.getFileName(), path.getFileName()
                    .toString().equals("ic_" + name + "_filled.xml"));
        }
    }

    private static String read(Path path) throws IOException {
        return new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
    }

    private static Path resDir() {
        Path cwd = Paths.get(System.getProperty("user.dir"));
        Path[] candidates = {
                cwd.resolve("app").resolve("src").resolve("main").resolve("res"),
                cwd.resolve("src").resolve("main").resolve("res"),
                cwd.getParent() == null ? null
                        : cwd.getParent().resolve("app").resolve("src").resolve("main").resolve("res")
        };
        for (Path candidate : candidates) {
            if (candidate != null && Files.isDirectory(candidate)) {
                return candidate;
            }
        }
        fail("Could not locate app/src/main/res from " + cwd);
        return cwd; // unreachable
    }

    private static Path repoRoot() {
        // res -> main -> src -> app -> repository root
        return resDir().getParent().getParent().getParent().getParent();
    }
}
