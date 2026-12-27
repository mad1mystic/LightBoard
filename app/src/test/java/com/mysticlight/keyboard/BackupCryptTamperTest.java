package com.mysticlight.keyboard;

import static org.junit.Assert.*;
import org.junit.Test;

public class BackupCryptTamperTest {
    @Test public void anyChangedByteIsRejected() throws Exception {
        char[] pw = "correct horse battery".toCharArray();
        byte[] box = BackupCrypt.encrypt("secret".getBytes("UTF-8"), pw);
        assertTrue(BackupCrypt.isEncrypted(box));
        for (int i = 0; i < box.length; i += 7) {
            byte[] bad = box.clone();
            bad[i] ^= 1;
            try { BackupCrypt.decrypt(bad, pw); fail("accepted change at " + i); }
            catch (java.security.GeneralSecurityException | RuntimeException expected) { }
        }
    }

    @Test public void sameInputNeverGivesSameOutput() throws Exception {
        char[] pw = "correct horse battery".toCharArray();
        assertFalse(java.util.Arrays.equals(BackupCrypt.encrypt(new byte[]{1}, pw), BackupCrypt.encrypt(new byte[]{1}, pw)));
    }
}
