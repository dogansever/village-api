package com.company.game.village.user;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

@Entity(name = "users")
@Data
@NoArgsConstructor
@AllArgsConstructor
public class User {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(unique = true)
    private String username;

    @JsonIgnore
    private String email;
    @JsonIgnore
    private String password;
    @JsonIgnore
    private String recoveryHint;
    @JsonIgnore
    private String recoveryHash;
    @JsonIgnore
    private Integer loginFailures;
    @JsonIgnore
    private Instant loginBlockedUntil;
    @JsonIgnore
    private Integer recoveryFailures;
    @JsonIgnore
    private Instant recoveryBlockedUntil;
    private Boolean guest;
    private String avatarUrl;
    private Boolean isAdmin;
    @JsonIgnore
    private Boolean superAdmin;
    @JsonIgnore
    private Instant deletedAt;

    @JsonIgnore
    public boolean isSuperAdminAccount() {
        return Boolean.TRUE.equals(superAdmin) && !Boolean.TRUE.equals(guest)
                && password != null && recoveryHash != null && deletedAt == null;
    }
    private Integer wins;
    private Integer evils;
    private Integer plays;

    public void wins() {
        wins = Optional.ofNullable(wins).orElse(0) + 1;
    }

    public void evils() {
        evils = Optional.ofNullable(evils).orElse(0) + 1;
    }

    public void plays() {
        plays = Optional.ofNullable(plays).orElse(0) + 1;
    }
}
