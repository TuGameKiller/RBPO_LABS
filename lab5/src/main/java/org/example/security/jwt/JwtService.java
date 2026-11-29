package org.example.security.jwt;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jws;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;

@Service
public class JwtService {

    public static final String CLAIM_TYPE = "type";
    public static final String TYPE_ACCESS = "access";
    public static final String TYPE_REFRESH = "refresh";

    private final SecretKey signingKey;
    private final long accessTtlSeconds;
    private final long refreshTtlSeconds;

    public JwtService(
            @Value("${spring.jwt.secret:}") String secret,
            @Value("${spring.jwt.access-seconds:900}") long accessSeconds,
            @Value("${spring.jwt.refresh-seconds:604800}") long refreshSeconds
    ) {
        String effectiveSecret = StringUtils.hasText(secret)
                ? secret
                : " ";
        if (effectiveSecret.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalStateException("spring.jwt.secret должен быть не короче 32 байт для HS256");
        }
        this.signingKey = Keys.hmacShaKeyFor(effectiveSecret.getBytes(StandardCharsets.UTF_8)); //key
        this.accessTtlSeconds = accessSeconds;
        this.refreshTtlSeconds = refreshSeconds;
    }

    public record IssuedToken(String token, Instant expiresAt) {}

    public IssuedToken generateAccessToken(String username, String role) {
        return buildToken(username, role, TYPE_ACCESS, accessTtlSeconds);
    }

    public IssuedToken generateRefreshToken(String username, String role) {
        return buildToken(username, role, TYPE_REFRESH, refreshTtlSeconds);
    }

    private IssuedToken buildToken(String username, String role, String tokenType, long ttlSeconds) {
        long nowEpochSec = Instant.now().getEpochSecond();
        Instant expiry = Instant.ofEpochSecond(nowEpochSec + ttlSeconds);

        var builder = Jwts.builder() //claims (payload)
                .id(UUID.randomUUID().toString()) //jti
                .subject(username)
                .issuedAt(Date.from(Instant.ofEpochSecond(nowEpochSec)))
                .expiration(Date.from(expiry))
                .claim(CLAIM_TYPE, tokenType);

        if (StringUtils.hasText(role)) {
            builder.claim("role", role);
        }

        String token = builder.signWith(signingKey, Jwts.SIG.HS256).compact(); //Header.Payload.Signature
        return new IssuedToken(token, expiry);
    }

    public Claims parseAndValidate(String token, String expectedType) {
        if (!StringUtils.hasText(token)) {
            throw new JwtException("Пустой токен");
        }
        Jws<Claims> jws = Jwts.parser()
                .verifyWith(signingKey) //signKEy, exp and jwt-structure
                .build()
                .parseSignedClaims(token);

        Claims claims = jws.getPayload();
        String subject = claims.getSubject();
        String jti = claims.getId();
        Date expiration = claims.getExpiration();
        String type = claims.get(CLAIM_TYPE, String.class);

        if (!StringUtils.hasText(subject) || !StringUtils.hasText(jti) || expiration == null) {
            throw new JwtException("Отсутствуют обязательные claims");
        }
        if (!expectedType.equals(type)) {
            throw new JwtException("Неверный тип токена: ожидался " + expectedType);
        }
        if (!expiration.toInstant().isAfter(Instant.now())) {
            throw new JwtException("Токен просрочен");
        }
        return claims;
    }
}