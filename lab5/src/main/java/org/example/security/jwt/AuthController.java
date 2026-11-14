package org.example.security.jwt;

import org.example.API.user.UserClass;
import org.example.API.user.UserRepository;
import org.example.security.user_session.TokenSessionService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/auth")
public class AuthController {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final TokenSessionService tokenSessionService;

    public AuthController(
            UserRepository userRepository,
            PasswordEncoder passwordEncoder,
            TokenSessionService tokenSessionService
    ) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.tokenSessionService = tokenSessionService;
    }

    public record LoginRequest(String username, String password, String deviceId) {}
    public record RegisterRequest(String username, String password, String role, String deviceId) {}
    public record RefreshRequest(String refreshToken) {}

    @PostMapping("/login")
    public ResponseEntity<TokenSessionService.TokenPairResponse> login(@RequestBody LoginRequest request) {
        if (request == null || !StringUtils.hasText(request.username()) || !StringUtils.hasText(request.password())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Не указаны username или password");
        }

        UserClass user = userRepository.findByUsername(request.username().trim())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Неверный логин или пароль"));

        if (!"ENABLED".equalsIgnoreCase(user.getStatus())) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Учётная запись отключена");
        }

        if (!passwordEncoder.matches(request.password(), user.getPassword())) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Неверный логин или пароль");
        }

        return ResponseEntity.ok(tokenSessionService.issuePair(user, request.deviceId()));
    }

    @PostMapping("/register")
    @Transactional
    public ResponseEntity<TokenSessionService.TokenPairResponse> register(@RequestBody RegisterRequest request) {
        if (request == null || !StringUtils.hasText(request.username()) || !StringUtils.hasText(request.password())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Не указаны username или password");
        }

        String rawPassword = request.password();
        if (rawPassword.length() < 8
                || !rawPassword.matches(".*[A-Za-z].*")
                || !rawPassword.matches(".*\\d.*")) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Пароль должен быть не короче 8 символов и содержать букву и цифру"
            );
        }

        if (StringUtils.hasText(request.role()) && !"READER".equalsIgnoreCase(request.role().trim())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Самостоятельный выбор повышенной роли запрещён");
        }

        String username = request.username().trim();
        if (userRepository.existsByUsername(username)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Пользователь с таким логином уже существует");
        }

        UserClass newUser = new UserClass();
        newUser.setUsername(username);
        newUser.setPassword(passwordEncoder.encode(rawPassword));
        newUser.setRole("READER");
        newUser.setStatus("ENABLED");
        userRepository.save(newUser);

        return ResponseEntity.status(HttpStatus.CREATED)
                .body(tokenSessionService.issuePair(newUser, request.deviceId()));
    }

    @PostMapping("/refresh")
    public ResponseEntity<TokenSessionService.TokenPairResponse> refresh(@RequestBody RefreshRequest request) {
        if (request == null || !StringUtils.hasText(request.refreshToken())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Не указан refreshToken");
        }
        return ResponseEntity.ok(tokenSessionService.refreshPair(request.refreshToken().trim()));
    }
}