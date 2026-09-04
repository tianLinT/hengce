package net.lab1024.sa.admin.module.business.quant.notification.config;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PushPlusNotificationConfigTest {

    @Test
    void autoShouldPreferMemberAndReuseItForFreeWhenNoBackupExists() {
        PushPlusNotificationConfig config = new PushPlusNotificationConfig();
        config.setMode("AUTO"); config.setMemberToken("member-token");
        assertEquals("MEMBER", config.primaryProfile());
        assertEquals("member-token", config.tokenFor("FREE"));
        assertFalse(config.hasDistinctFreeToken());
    }

    @Test
    void distinctFreeTokenShouldEnableRealFallback() {
        PushPlusNotificationConfig config = new PushPlusNotificationConfig();
        config.setMemberToken("member-token"); config.setFreeToken("free-token");
        assertTrue(config.hasDistinctFreeToken());
        assertEquals("free-token", config.tokenFor("FREE"));
    }

    @Test
    void freeModeShouldUseFreeProfile() {
        PushPlusNotificationConfig config = new PushPlusNotificationConfig();
        config.setMode("FREE"); config.setMemberToken("member-token");
        assertEquals("FREE", config.primaryProfile());
    }

    @Test
    void candidateScanMustHaveConservativeDefaultCapacity() {
        assertEquals(40, new PushPlusNotificationConfig().getMaxCandidateScanPerUser());
    }
}
