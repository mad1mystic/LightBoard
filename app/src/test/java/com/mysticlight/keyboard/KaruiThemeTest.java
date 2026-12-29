package com.mysticlight.keyboard;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import java.util.HashMap;
import java.util.LinkedHashMap;
import org.junit.Test;

public class KaruiThemeTest {
    @Test public void sixKaruiPalettesHaveLightAndDarkColours() {
        assertEquals(6, Theme.KARUI_PALETTES.length);
        assertEquals(Theme.KARUI_PALETTES.length, Theme.KARUI_NAMES.length);
        for (int i = 0; i < Theme.KARUI_PALETTES.length; i++) {
            String p = Theme.KARUI_PALETTES[i];
            assertTrue(Theme.isKaruiPalette(p));
            assertEquals(i, Theme.karuiIndex(p));
            assertNotEquals(Theme.karuiColor(p, true, 0), Theme.karuiColor(p, false, 0));
            assertNotEquals(Theme.karuiColor(p, true, 1), Theme.karuiColor(p, true, 0));
            assertNotEquals(Theme.karuiColor(p, false, 3), Theme.karuiColor(p, false, 0));
            assertNotEquals(Theme.karuiColor(p, true, 6), Theme.karuiColor(p, true, 1));
        }
        assertFalse(Theme.isKaruiPalette("not-a-palette"));
        assertEquals(0, Theme.karuiIndex("not-a-palette"));
    }

    @Test public void karuiDesignIsNotLegacyCupertinoAndDefaultsToKarui() {
        assertEquals("karui", Ui.designId("karui"));
        assertTrue(Ui.karuiId("karui"));
        assertFalse(Ui.cupertinoId("karui"));
        assertEquals("cupertino", Ui.designId("cupertino"));
        assertEquals("cupertino", Ui.designId("cup"));
        assertEquals("material", Ui.designId("material"));
        assertEquals("karui", Ui.designId(null));
        assertEquals("karui", Ui.designId("unknown-long-design"));
        assertTrue(Ui.isLookKey("karui_palette"));
        assertFalse(Ui.isLookKey("app_lang"));
    }

    @Test public void oldPrefsKeepKaruiAndLegacyAppsMapToKarui() {
        HashMap<String, Object> old = new HashMap<>();
        old.put("design", "karui");
        old.put("g_karui_palette", "dracula");
        old.put("g_theme", "dark");
        old.put("apps", "com.example.a:karui:dark:green:12:80:34:55");
        LinkedHashMap<String, Object> n = OldPrefs.normalize(old);
        assertEquals("karui", n.get("design"));
        assertEquals("dracula", n.get("karui_palette"));
        assertEquals("dark", n.get("theme"));
        assertEquals("karui", n.get("a:com.example.a:design"));
    }
}
