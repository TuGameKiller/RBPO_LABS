package org.example.security.user_session;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import org.example.API.user.UserClass;
import org.example.API.user.UserRepository;
import org.example.security.jwt.JwtService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;

@Service
public class TokenSessionService {

    private final JwtService jwtService;
    private final UserSessionRepository sessionRepository;
    private final UserRepository userRepository;

    public TokenSessionService(
            JwtService jwtService,
            UserSessionRepository sessionRepository,
            UserRepository userRepository
    ) {
        this.jwtService = jwtService;
        this.sessionRepository = sessionRepository;
        this.userRepository = userRepository;
    }

    public record TokenPairResponse(String accessToken, String refreshToken) {}

    @Transactional
    public TokenPairResponse issuePair(UserClass user, String deviceId) {
        if (user == null || !StringUtils.hasText(user.getUsername())) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Пользователь не найден");
        }
        if (!"ENABLED".equalsIgnoreCase(user.getStatus())) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Учётная запись отключена");
        }

        JwtService.IssuedToken access = jwtService.generateAccessToken(user.getUsername(), user.getRole());
        JwtService.IssuedToken refresh = jwtService.generateRefreshToken(user.getUsername(), user.getRole());

        UserSessionClass session = new UserSessionClass();
        session.setUsername(user.getUsername());
        session.setDeviceId(StringUtils.hasText(deviceId) ? deviceId.trim() : null);
        session.setAccessToken(access.token());
        session.setRefreshToken(refresh.token());
        session.setAccessTokenExpiry(access.expiresAt());
        session.setRefreshTokenExpiry(refresh.expiresAt());
        session.setStatus(SessionStatus.ACTIVE);

        sessionRepository.save(session);
        return new TokenPairResponse(access.token(), refresh.token());
    }

    @Transactional(noRollbackFor = ResponseStatusException.class)
    public TokenPairResponse refreshPair(String refreshToken) {
        if (!StringUtils.hasText(refreshToken)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "refreshToken обязателен");
        }

        final Claims claims;
        try {
            claims = jwtService.parseAndValidate(refreshToken, JwtService.TYPE_REFRESH);
        } catch (JwtException ex) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Недействительный refresh-токен");
        }

        UserSessionClass session = sessionRepository.findByRefreshToken(refreshToken)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Сессия не найдена"));

        Instant now = Instant.now();

        if (session.getStatus() == SessionStatus.USED && session.getRefreshTokenExpiry().isAfter(now)) {
            session.setStatus(SessionStatus.REVOKED);
            sessionRepository.saveAndFlush(session);
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Refresh-токен уже использован");
        }

        if (session.getStatus() != SessionStatus.ACTIVE) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Сессия не активна");
        }

        if (!session.getRefreshTokenExpiry().isAfter(now)) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Срок действия refresh-токена истёк");
        }

        if (!session.getUsername().equals(claims.getSubject())) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Несовпадение владельца токена");
        }

        UserClass user = userRepository.findByUsername(claims.getSubject())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Пользователь не найден"));

        if (!"ENABLED".equalsIgnoreCase(user.getStatus())) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Учётная запись отключена");
        }

        session.setStatus(SessionStatus.USED);
        sessionRepository.save(session);

        JwtService.IssuedToken nextAccess = jwtService.generateAccessToken(user.getUsername(), user.getRole());
        JwtService.IssuedToken nextRefresh = jwtService.generateRefreshToken(user.getUsername(), user.getRole());

        UserSessionClass nextSession = new UserSessionClass();
        nextSession.setUsername(user.getUsername());
        nextSession.setDeviceId(session.getDeviceId());
        nextSession.setAccessToken(nextAccess.token());
        nextSession.setRefreshToken(nextRefresh.token());
        nextSession.setAccessTokenExpiry(nextAccess.expiresAt());
        nextSession.setRefreshTokenExpiry(nextRefresh.expiresAt());
        nextSession.setStatus(SessionStatus.ACTIVE);

        sessionRepository.save(nextSession);
        return new TokenPairResponse(nextAccess.token(), nextRefresh.token());
    }
}