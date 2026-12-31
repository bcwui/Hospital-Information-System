package com.project.his.utils;

import com.project.his.common.Constants;
import org.apache.commons.codec.digest.DigestUtils;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PasswordUtilsTest {

    @Test
    void encodeAndMatches_bcrypt() {
        String hash = PasswordUtils.encode("Abc123456");
        assertTrue(hash.startsWith("$2"), "新密码应是 BCrypt 格式");
        assertTrue(PasswordUtils.matches("Abc123456", hash));
        assertFalse(PasswordUtils.matches("wrong-pass", hash));
        assertFalse(PasswordUtils.isLegacyHash(hash));
    }

    @Test
    void encode_usesRandomSalt() {
        String hash1 = PasswordUtils.encode("Abc123456");
        String hash2 = PasswordUtils.encode("Abc123456");
        assertNotEquals(hash1, hash2, "相同明文每次加密结果应不同（随机盐）");
        assertTrue(PasswordUtils.matches("Abc123456", hash1));
        assertTrue(PasswordUtils.matches("Abc123456", hash2));
    }

    @Test
    void matches_legacyMd5Password() {
        String legacyHash = DigestUtils.md5Hex("Abc123456" + Constants.SALT);
        assertTrue(PasswordUtils.isLegacyHash(legacyHash));
        assertTrue(PasswordUtils.matches("Abc123456", legacyHash));
        assertFalse(PasswordUtils.matches("wrong-pass", legacyHash));
    }
}
