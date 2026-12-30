package com.company.game.village.user;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface AuthSessionRepository extends JpaRepository<AuthSession, String> {
    @Query("select s.user from AuthSession s where s.digest = :digest")
    Optional<User> findUser(@Param("digest") String digest);

    long countByUserId(UUID userId);

    @Modifying
    @Query("delete from AuthSession s where s.user.id = :id")
    void revokeAll(@Param("id") UUID userId);
}
