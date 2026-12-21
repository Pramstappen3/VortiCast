package com.vorticast.repository;

import com.vorticast.entity.AuthSession;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface AuthSessionRepository extends JpaRepository<AuthSession, Integer> {
    Optional<AuthSession> findByTokenHash(String tokenHash);
    List<AuthSession> findByUserIdAndRevokedFalse(Integer userId);
}
