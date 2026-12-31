package com.project.his.utils;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class LogMaskUtilsTest {

    @Test
    void maskPhone_keepsHead3AndTail4() {
        assertEquals("138****5678", LogMaskUtils.maskPhone("13812345678"));
    }

    @Test
    void maskIdCard_keepsHead4AndTail4() {
        assertEquals("1101**********1234", LogMaskUtils.maskIdCard("110101199001011234"));
    }

    @Test
    void maskEmail_keepsDomain() {
        assertEquals("ab****@example.com", LogMaskUtils.maskEmail("abcdef@example.com"));
        assertEquals("**@example.com", LogMaskUtils.maskEmail("ab@example.com"));
    }

    @Test
    void maskToken_neverOutputsPlaintext() {
        String masked = LogMaskUtils.maskToken("abcdef1234567890");
        assertEquals("****(len=16)", masked);
        assertFalse(masked.contains("abcdef"));
        assertNull(LogMaskUtils.maskToken(null));
    }

    @Test
    void mask_shortValueFullyMasked() {
        assertEquals("***", LogMaskUtils.mask("abc", 2, 2));
        assertEquals("****", LogMaskUtils.mask("1234", 3, 4));
        assertNull(LogMaskUtils.mask(null, 1, 1));
    }
}
