package com.campus.lab.util;

import io.jsonwebtoken.Claims;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class JwtUtilTest {

    private static final String SECRET = "0123456789abcdef0123456789abcdef";

    @Test
    void tokenCarriesUserAndTokenVersion() {
        JwtUtil jwt = new JwtUtil(SECRET, 10);
        String token = jwt.generate(7L, "student1", "STUDENT", 3);

        Claims claims = jwt.parse(token);
        assertEquals("7", claims.getSubject());
        assertEquals("student1", claims.get("username"));
        assertEquals("STUDENT", claims.get("role"));
        assertEquals(3, ((Number) claims.get("ver")).intValue());
    }

    @Test
    void tamperedTokenIsRejected() {
        JwtUtil jwt = new JwtUtil(SECRET, 10);
        String token = jwt.generate(1L, "admin", "ADMIN", 0);
        String tampered = token.substring(0, token.length() - 2) + "xx";

        assertThrows(Exception.class, () -> jwt.parse(tampered));
    }
}
