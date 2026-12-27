package com.mysticlight.keyboard;

import static org.junit.Assert.*;
import org.junit.Test;

import java.nio.file.Files;
import java.nio.file.Paths;

public class LegalTest {
    @Test public void everyDocumentIsInItsPlace() throws Exception {
        String all = new String(Files.readAllBytes(Paths.get("src/main/res/raw/legal.txt")), "UTF-8");
        assertEquals(7, all.split("\u0001", -1).length);
        assertTrue(Legal.part(all, Legal.APACHE).contains("Apache License"));
        assertTrue(Legal.part(all, Legal.LICENSE_EN).contains("LICENSE"));
        assertTrue(Legal.part(all, Legal.LICENSE_RU).contains("ЛИЦЕНЗИЯ"));
        assertTrue(Legal.part(all, Legal.NOTICES_EN).contains("Unicode"));
        assertTrue(Legal.part(all, Legal.NOTICES_RU).contains("СТОРОННИЕ"));
        assertTrue(Legal.part(all, Legal.PRIVACY_EN).length() > 1000);
        assertTrue(Legal.part(all, Legal.PRIVACY_RU).length() > 1000);
    }
}
