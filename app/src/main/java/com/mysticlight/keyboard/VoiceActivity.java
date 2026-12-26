package com.mysticlight.keyboard;

import android.Manifest;
import android.app.Activity;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.SystemClock;
import android.widget.Toast;

public final class VoiceActivity extends Activity {
    private static volatile boolean granted;
    private static volatile long asked;

    static void ask() { asked = SystemClock.uptimeMillis(); granted = false; }

    static boolean takeGranted() {
        boolean g = granted && asked != 0L && SystemClock.uptimeMillis() - asked < 60_000L;
        granted = false; asked = 0L;
        return g;
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            granted = true;
            MysticLightIme.pokeVoice();
            finish();
            return;
        }
        requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 1);
    }

    @Override public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        granted = res.length > 0 && res[0] == PackageManager.PERMISSION_GRANTED;
<<<<<<< HEAD:app/src/main/java/com/mysticlight/keyboard/VoiceActivity.java
        if (granted) MysticLightIme.pokeVoice();
        else {
            Toast.makeText(this, KbText.t("Нужен доступ к микрофону для голосового ввода"), Toast.LENGTH_LONG).show();
=======
        if (!granted) {
            Toast.makeText(this, L10n.t("Нужен доступ к микрофону для голосового ввода"), Toast.LENGTH_LONG).show();
>>>>>>> upstream/main:app/src/main/java/com/lightboard/keyboard/VoiceActivity.java
            if (!shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)) {
                try { startActivity(new android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:" + getPackageName()))); } catch (RuntimeException ignored) { }
            }
        }
        finish();
        overridePendingTransition(0, 0);
    }
}
