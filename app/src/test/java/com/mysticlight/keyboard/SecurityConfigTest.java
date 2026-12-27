package com.mysticlight.keyboard;

import static org.junit.Assert.*;
import org.junit.Test;

import java.nio.file.Files;
import java.nio.file.Paths;

public class SecurityConfigTest {
    private static String manifest() throws Exception {
        return new String(Files.readAllBytes(Paths.get("src/main/AndroidManifest.xml")), "UTF-8");
    }

    @Test public void noNetworkAccess() throws Exception {
        assertFalse(manifest().contains("android.permission.INTERNET"));
        assertFalse(manifest().contains("android.permission.ACCESS_NETWORK_STATE"));
    }

    @Test public void systemBackupIsOff() throws Exception {
        assertTrue(manifest().contains("android:allowBackup=\"false\""));
    }

    @Test public void releaseIsShrunk() throws Exception {
        String g = new String(Files.readAllBytes(Paths.get("build.gradle")), "UTF-8");
        assertTrue(g.contains("minifyEnabled true"));
        assertTrue(g.contains("shrinkResources true"));
    }
}
