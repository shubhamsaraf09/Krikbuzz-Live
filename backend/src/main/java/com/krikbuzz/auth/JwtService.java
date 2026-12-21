package com.krikbuzz.auth;

import com.krikbuzz.user.User;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.Optional;
import javax.crypto.SecretKey;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Signs and verifies HS256 JWTs. The constructor throws when the secret is
 * missing or shorter than 32 characters, so the application fails fast at startup.
 */
@Service
public class JwtService {

    public static final int MIN_SECRET_LENGTH = 32;

    private final SecretKey key;
    private final Duration expiry;

    public JwtService(
            @Value("${app.jwt.secret:}") String secret,
            @Value("${app.jwt.expiry-hours:24}") long expiryHours) {
        if (secret == null || secret.length() < MIN_SECRET_LENGTH) {
            throw new IllegalStateException(
                    "JWT_SECRET is missing or shorter than " + MIN_SECRET_LENGTH
                            + " characters. Set JWT_SECRET to a long random value.");
        }
        if (expiryHours <= 0) {
            throw new IllegalStateException("JWT_EXPIRY_HOURS must be greater than 0");
        }
        this.key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
        this.expiry = Duration.ofHours(expiryHours);
    }

    public String generate(User user) {
        Instant now = Instant.now();
        return Jwts.builder()
                .subject(String.valueOf(user.getId()))
                .claim("email", user.getEmail())
                .claim("role", user.getRole().name().toLowerCase(java.util.Locale.ROOT))
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plus(expiry)))
                .signWith(key, Jwts.SIG.HS256)
                .compact();
    }

    /**
     * Returns the user id from a valid, signed, unexpired token.
     *
     * @throws io.jsonwebtoken.JwtException when the token is invalid or expired
     */
    public Optional<Long> parseUserId(String token) {
        Claims claims = Jwts.parser()
                .verifyWith(key)
                .build()
                .parseSignedClaims(token)
                .getPayload();
        String subject = claims.getSubject();
        if (subject == null || subject.isBlank()) {
            return Optional.empty();
        }
        try {
            return Optional.of(Long.valueOf(subject));
        } catch (NumberFormatException ex) {
            return Optional.empty();
        }
    }
}
