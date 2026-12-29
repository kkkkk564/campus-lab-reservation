package com.campus.lab.util;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PasswordUtilTest {

    @Test
    void bcryptHashAndVerify() {
        String hash = PasswordUtil.hash("123456");
        assertTrue(hash.startsWith("$2"), "新哈希应为 BCrypt");
        assertTrue(PasswordUtil.verify("123456", hash));
        assertFalse(PasswordUtil.verify("654321", hash));
        assertFalse(PasswordUtil.needsUpgrade(hash));
    }

    @Test
    void legacySha256HashStillVerifies() throws Exception {
        byte[] salt = "0123456789abcdef".getBytes(StandardCharsets.UTF_8);
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        md.update(salt);
        byte[] digest = md.digest("123456".getBytes(StandardCharsets.UTF_8));
        String stored = toHex(salt) + "$" + toHex(digest);

        assertTrue(PasswordUtil.verify("123456", stored), "旧 SHA-256 数据必须仍可登录");
        assertFalse(PasswordUtil.verify("bad", stored));
        assertTrue(PasswordUtil.needsUpgrade(stored), "旧哈希应在登录后升级");
    }

    private static String toHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder();
        for (byte b : bytes) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }
}
