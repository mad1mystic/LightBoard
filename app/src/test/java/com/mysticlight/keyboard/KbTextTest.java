package com.mysticlight.keyboard;

import static org.junit.Assert.assertEquals;
import org.junit.Test;

public class KbTextTest {

    @Test public void resizeLabelsHaveEnglishTranslations() {
        KbText.set("en");
        assertEquals("Reset", KbText.t("Сбросить"));
        assertEquals("Apply", KbText.t("Применить"));
    }

    @Test public void resizeLabelsFollowTheAppLanguage() {
        KbText.set("de");
        assertEquals("Zurücksetzen", KbText.t("Сбросить"));
        assertEquals("Übernehmen", KbText.t("Применить"));
    }

    @Test public void unknownLanguageFallsBackToEnglish() {
        KbText.set("hi");
        assertEquals("Apply", KbText.t("Применить"));
    }
}
