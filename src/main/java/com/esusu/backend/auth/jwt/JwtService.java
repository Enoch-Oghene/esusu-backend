package com.esusu.backend.auth.jwt;

import com.esusu.backend.user.KycTier;
import com.esusu.backend.user.Role;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;
import javax.crypto.SecretKey;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;


@Service
@Profile("!test")
public class JwtService {

    private static final Logger log = LoggerFactory.getLogger(JwtService.class);

    private final JwtProperties props;
    private final SecretKey signingKey;

    public JwtService(JwtProperties props) {
        this.props = props;
        byte[] secretBytes = props.secret().getBytes(StandardCharsets.UTF_8);
        if (secretBytes.length < 32) {
            throw new IllegalStateException(
                    "esusu.jwt.secret is too short for HS256 (needs >= 32 bytes / 256 bits, got "
                            + secretBytes.length + "). Set JWT_SECRET to a longer value.");
        }
        this.signingKey = Keys.hmacShaKeyFor(secretBytes);
    }

    public IssuedToken issueAccessToken(UUID userId, String phone, KycTier kycTier, Role role) {
        return issue(TokenType.ACCESS, userId, phone, kycTier, role,
                Duration.ofSeconds(props.accessTtlSeconds()));
    }

    public IssuedToken issueRefreshToken(UUID userId, String phone, KycTier kycTier, Role role) {
        return issue(TokenType.REFRESH, userId, phone, kycTier, role,
                Duration.ofSeconds(props.refreshTtlSeconds()));
    }

    private IssuedToken issue(TokenType type, UUID userId, String phone, KycTier kycTier,
                              Role role, Duration ttl) {
        Instant now = Instant.now();
        Instant expiry = now.plus(ttl);
        String jti = UUID.randomUUID().toString();

        String jwt = Jwts.builder()
                .subject(userId.toString())
                .issuer(props.issuer())
                .issuedAt(Date.from(now))
                .expiration(Date.from(expiry))
                .id(jti)
                .claim("phone", phone)
                .claim("kycTier", kycTier.name())
                .claim("role", role.name())
                .claim("type", type.name())
                .signWith(signingKey, Jwts.SIG.HS256)
                .compact();

        return new IssuedToken(jwt, jti, userId, phone, kycTier, role, type, expiry);
    }

    public ParsedToken parse(String token, TokenType expectedType) {
        Claims claims;
        try {
            claims = Jwts.parser()
                    .verifyWith(signingKey)
                    .requireIssuer(props.issuer())
                    .build()
                    .parseSignedClaims(token)
                    .getPayload();
        } catch (ExpiredJwtException e) {
            throw new JwtValidationException("Token expired", e);
        } catch (JwtException | IllegalArgumentException e) {
            throw new JwtValidationException("Token invalid: " + e.getMessage(), e);
        }

        String typeClaim = claims.get("type", String.class);
        if (typeClaim == null || !expectedType.name().equals(typeClaim)) {
            throw new JwtValidationException(
                    "Wrong token type: expected " + expectedType + " got " + typeClaim);
        }

        UUID userId;
        try {
            userId = UUID.fromString(claims.getSubject());
        } catch (IllegalArgumentException e) {
            throw new JwtValidationException("Token subject is not a valid UUID", e);
        }

        String phone = claims.get("phone", String.class);
        String kycTierStr = claims.get("kycTier", String.class);
        KycTier kycTier;
        try {
            kycTier = KycTier.valueOf(kycTierStr);
        } catch (IllegalArgumentException | NullPointerException e) {
            throw new JwtValidationException("Token kycTier claim invalid: " + kycTierStr);
        }

        // Role claim: default USER for tokens issued before Phase 11 that
        // don't carry the claim. Belt-and-braces during rollout.
        String roleStr = claims.get("role", String.class);
        Role role;
        if (roleStr == null) {
            role = Role.USER;
        } else {
            try {
                role = Role.valueOf(roleStr);
            } catch (IllegalArgumentException e) {
                throw new JwtValidationException("Token role claim invalid: " + roleStr);
            }
        }

        return new ParsedToken(
                userId,
                phone,
                kycTier,
                role,
                expectedType,
                claims.getId(),
                claims.getExpiration().toInstant());
    }

    public record IssuedToken(
            String token,
            String jti,
            UUID userId,
            String phone,
            KycTier kycTier,
            Role role,
            TokenType type,
            Instant expiresAt
    ) {
    }

    public record ParsedToken(
            UUID userId,
            String phone,
            KycTier kycTier,
            Role role,
            TokenType type,
            String jti,
            Instant expiresAt
    ) {
    }
}
