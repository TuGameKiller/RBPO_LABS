package org.example.security.user_session;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface UserSessionRepository extends JpaRepository<UserSessionClass, UUID> {
    Optional<UserSessionClass> findByRefreshToken(String refreshToken);
}