package net.lab1024.sa.base.module.support.apiencrypt.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class ApiEncryptServiceCompatibilityTest {

    private static final String PLAINTEXT = "quant-security-中文-20261029";

    @Test
    void sm4MustRemainCompatibleWithUpgradedBouncyCastleProvider() {
        ApiEncryptService service = new ApiEncryptServiceSmImpl();

        String encrypted = service.encrypt(PLAINTEXT);

        assertFalse(encrypted.isEmpty());
        assertEquals(PLAINTEXT, service.decrypt(encrypted));
    }

    @Test
    void aesMustRemainCompatibleWithUpgradedBouncyCastleProvider() {
        ApiEncryptService service = new ApiEncryptServiceAesImpl();

        String encrypted = service.encrypt(PLAINTEXT);

        assertFalse(encrypted.isEmpty());
        assertEquals(PLAINTEXT, service.decrypt(encrypted));
    }
}
