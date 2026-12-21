package com.krikbuzz.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.jsonwebtoken.JwtException;
import org.junit.jupiter.api.Test;

class JwtServiceTest {

    private static final String VALID_SECRET = "0123456789abcdef0123456789abcdef";

    @Test
    void missingOrShortSecretFailsFast() {
        assertThatThrownBy(() -> new JwtService("", 24))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("JWT_SECRET");
        assertThatThrownBy(() -> new JwtService(null, 24))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("JWT_SECRET");
        assertThatThrownBy(() -> new JwtService("too-short-secret", 24))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("32");
        // 31 characters is still too short.
        assertThatThrownBy(() -> new JwtService("0123456789abcdef0123456789abcde", 24))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void secretOfExactly32CharactersIsAccepted() {
        JwtService service = new JwtService(VALID_SECRET, 24);
        assertThat(service).isNotNull();
    }

    @Test
    void nonPositiveExpiryIsRejected() {
        assertThatThrownBy(() -> new JwtService(VALID_SECRET, 0))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void garbageTokenIsRejected() {
        JwtService service = new JwtService(VALID_SECRET, 24);
        assertThatThrownBy(() -> service.parseUserId("not.a.jwt"))
                .isInstanceOf(JwtException.class);
    }
}
