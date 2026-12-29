package com.mysticlight.keyboard;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.HashMap;
import java.util.LinkedHashMap;
import org.junit.Test;

public class OldPrefsTest {
    @Test public void oldPrefixedKeysLoadIntoNewKeys() {
        HashMap<String, Object> old = new HashMap<>();
        old.put("design", "material");
        old.put("g_height", 120);
        old.put("g_width", 80);
        old.put("g_theme", "dark");
        old.put("g_logo", true);
        old.put("g_micpos", "bottom");
        old.put("g_panelPct", 70);
        old.put("g_neon_enter", 3);
        old.put("g_bd_all", 2);
        old.put("i_blur", true);
        old.put("i_blurDp", 24);
        old.put("i_panelPct", 40);
        old.put("g_round", 33);
        old.put("padl0", 100);
        old.put("padr0", 100);
        old.put("gesturegap", 12);
        old.put("hidesysbar", true);
        old.put("clipright", true);
        old.put("clippin", true);
        old.put("autopair", false);
        old.put("slidervib", false);
        old.put("hapticpct", 90);
        old.put("lpms", 420);
        old.put("currency", "₹");
        old.put("g_dotpos", "left");
        LinkedHashMap<String, Object> n = OldPrefs.normalize(old);
        assertEquals("left", n.get("dotpos"));
        assertEquals(120, n.get("height"));
        assertEquals(80, n.get("width"));
        assertEquals("dark", n.get("theme"));
        assertEquals(true, n.get("logo"));
        assertEquals("bottom", n.get("micpos"));
        assertEquals(70, n.get("panelPct"));
        assertEquals(3, n.get("neon_enter"));
        assertEquals(2, n.get("bd_all"));
        assertEquals(true, n.get("blur"));
        assertEquals(24, n.get("blurDp"));
        assertEquals(33, n.get("round"));
        assertEquals(100, n.get("padl0"));
        assertEquals(12, n.get("gesturegap"));
        assertEquals(true, n.get("hidesysbar"));
        assertEquals(true, n.get("clipright"));
        assertEquals(true, n.get("clippin"));
        assertEquals(false, n.get("autopair"));
        assertEquals(false, n.get("slidervib"));
        assertEquals(90, n.get("hapticpct"));
        assertEquals(420, n.get("lpms"));
        assertEquals("₹", n.get("currency"));
        assertNull(n.get("g_height"));
        assertNull(n.get("g_theme"));
        assertNull(n.get("g_logo"));
        assertNull(n.get("g_neon_enter"));
        assertNull(n.get("i_blur"));
        assertNull(n.get("i_blurDp"));
        assertNull(n.get("i_panelPct"));
    }

    @Test public void cupertinoPrefersCupertinoValues() {
        HashMap<String, Object> old = new HashMap<>();
        old.put("design", "cupertino");
        old.put("i_theme", "light");
        old.put("g_theme", "dark");
        old.put("i_panelPct", 65);
        old.put("g_panelPct", 20);
        old.put("i_round", 50);
        LinkedHashMap<String, Object> n = OldPrefs.normalize(old);
        assertEquals("light", n.get("theme"));
        assertEquals(65, n.get("panelPct"));
        assertEquals(50, n.get("round"));
        assertNull(n.get("g_theme"));
        assertNull(n.get("g_panelPct"));
    }

    @Test public void oldAppsStringBecomesScopedOverrides() {
        HashMap<String, Object> old = new HashMap<>();
        old.put("apps", "com.example.a:cupertino:dark:gruvbox:12:80:34:55;com.example.b:-:light:-:10:70:20:40;bad;com.example.c:material:-:nord;com.example.d:cupertino:dark:auto");
        LinkedHashMap<String, Object> n = OldPrefs.normalize(old);
        assertNull(n.get("apps"));
        assertEquals("cupertino", n.get("a:com.example.a:design"));
        assertEquals("dark", n.get("a:com.example.a:theme"));
        assertEquals("gruvbox", n.get("a:com.example.a:g_material"));
        assertEquals(12, n.get("a:com.example.a:panelHue"));
        assertEquals(80, n.get("a:com.example.a:panelInt"));
        assertEquals(34, n.get("a:com.example.a:keyHue"));
        assertEquals(55, n.get("a:com.example.a:keyInt"));
        assertEquals(true, n.get("a:com.example.a:_"));
        assertEquals("light", n.get("a:com.example.b:theme"));
        assertEquals(10, n.get("a:com.example.b:panelHue"));
        assertFalse(n.containsKey("a:bad:_"));
        assertEquals("material", n.get("a:com.example.c:design"));
        assertEquals("nord", n.get("a:com.example.c:g_material"));
        assertEquals(true, n.get("a:com.example.c:_"));
        assertEquals("cupertino", n.get("a:com.example.d:design"));
        assertEquals(true, n.get("a:com.example.d:_"));
    }

    @Test public void legacyUnprefixedValuesAreKeptWhenNoPrefixedCopy() {
        HashMap<String, Object> old = new HashMap<>();
        old.put("theme", "light");
        old.put("height", 140);
        old.put("g_theme", "dark");
        LinkedHashMap<String, Object> n = OldPrefs.normalize(old);
        assertEquals("light", n.get("theme"));
        assertEquals(140, n.get("height"));
        assertTrue(n.containsKey("g_theme"));
        assertNull(n.get("g_theme"));
    }
}
