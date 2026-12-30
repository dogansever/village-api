package com.company.game.village.user;

import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Transactional
public class UserService {
    private static final int MAX_ATTEMPTS = 5;
    private static final Duration LOCK_TIME = Duration.ofMinutes(15);
    private final UserRepository userRepository;
    private final AuthSessionRepository sessions;
    private final PasswordEncoder passwordEncoder;
    private final SecureRandom random = new SecureRandom();

    public AuthResult register(String username, String password, String hint, String recoveryPassword) {
        String name = validateName(username);
        validateCredentials(password, hint, recoveryPassword);
        ensureAvailable(name);
        User user = new User();
        user.setUsername(name);
        user.setIsAdmin(false);
        user.setSuperAdmin(false);
        configureAccount(user, password, hint, recoveryPassword);
        return issue(userRepository.saveAndFlush(user));
    }

    public AuthResult guest(String username) {
        String name = validateName(username);
        ensureAvailable(name);
        User user = new User();
        user.setUsername(name);
        user.setIsAdmin(false);
        user.setSuperAdmin(false);
        user.setGuest(true);
        // Guest identity is bound to its random session token, never its display name.
        return issue(userRepository.saveAndFlush(user));
    }

    @Transactional(noRollbackFor = ResponseStatusException.class)
    public AuthResult login(String username, String password) {
        String name = validateName(username);
        User user = userRepository.lockByUsername(name).orElseThrow(UserService::invalidLogin);
        if (user.getDeletedAt() != null || Boolean.TRUE.equals(user.getGuest()) || user.getRecoveryHash() == null || user.getPassword() == null)
            throw invalidLogin();
        Instant now = Instant.now();
        if (isBlocked(user.getLoginBlockedUntil(), now)) throw locked();
        if (!validSecret(password) || !passwordEncoder.matches(password, user.getPassword())) {
            int failures = failures(user.getLoginFailures(), user.getLoginBlockedUntil(), now) + 1;
            user.setLoginFailures(failures);
            user.setLoginBlockedUntil(null);
            if (failures >= MAX_ATTEMPTS) {
                user.setLoginBlockedUntil(now.plus(LOCK_TIME));
                throw locked();
            }
            throw invalidLogin();
        }
        user.setLoginFailures(0);
        user.setLoginBlockedUntil(null);
        return issue(user);
    }

    @Transactional(readOnly = true)
    public String recoveryHint(String username) {
        User user = userRepository.findByUsername(validateName(username))
                .filter(value -> value.getDeletedAt() == null && !Boolean.TRUE.equals(value.getGuest()) && value.getRecoveryHash() != null)
                .orElseThrow(() -> failure(HttpStatus.NOT_FOUND, "Kurtarma ipucu bulunamadı."));
        return user.getRecoveryHint();
    }

    @Transactional(noRollbackFor = ResponseStatusException.class)
    public AuthResult recover(String username, String recoveryPassword, String newPassword) {
        String name = validateName(username);
        validateSecret(newPassword, "Yeni parola");
        User user = userRepository.lockByUsername(name)
                .filter(value -> value.getDeletedAt() == null && !Boolean.TRUE.equals(value.getGuest()) && value.getRecoveryHash() != null)
                .orElseThrow(UserService::invalidRecovery);
        Instant now = Instant.now();
        if (isBlocked(user.getRecoveryBlockedUntil(), now)) throw locked();
        if (!validSecret(recoveryPassword) || !passwordEncoder.matches(recoveryPassword, user.getRecoveryHash())) {
            int failures = failures(user.getRecoveryFailures(), user.getRecoveryBlockedUntil(), now) + 1;
            user.setRecoveryFailures(failures);
            user.setRecoveryBlockedUntil(null);
            if (failures >= MAX_ATTEMPTS) {
                user.setRecoveryBlockedUntil(now.plus(LOCK_TIME));
                throw locked();
            }
            throw invalidRecovery();
        }
        if (newPassword.equals(recoveryPassword) || user.getRecoveryHint().contains(newPassword))
            throw failure(HttpStatus.BAD_REQUEST, "Yeni parola kurtarma bilgileriyle aynı olmamalı.");
        user.setPassword(passwordEncoder.encode(newPassword));
        user.setRecoveryFailures(0);
        user.setRecoveryBlockedUntil(null);
        user.setLoginFailures(0);
        user.setLoginBlockedUntil(null);
        sessions.revokeAll(user.getId());
        return issue(user);
    }

    public AuthResult upgrade(String token, String password, String hint, String recoveryPassword) {
        validateCredentials(password, hint, recoveryPassword);
        User current = requireUser(token);
        User user = lockActiveUser(current.getId());
        if (!Boolean.TRUE.equals(user.getGuest()))
            throw failure(HttpStatus.CONFLICT, "Bu hesap zaten kayıtlı.");
        configureAccount(user, password, hint, recoveryPassword);
        sessions.revokeAll(user.getId());
        return issue(user);
    }

    @Transactional(readOnly = true)
    public User getUserFromToken(String tokenHeader) {
        String digest = tokenDigest(tokenHeader);
        return digest == null ? null : sessions.findUser(digest).filter(user -> user.getDeletedAt() == null).orElse(null);
    }

    public User requireUser(String token) {
        User user = getUserFromToken(token);
        if (user == null) throw unauthorized();
        return user;
    }

    public User requireSuperAdmin(String token) {
        User user = requireUser(token);
        if (!user.isSuperAdminAccount())
            throw failure(HttpStatus.FORBIDDEN, "Bu işlem için süper yönetici yetkisi gerekiyor.");
        return user;
    }

    public User lockActiveUser(UUID id) {
        return userRepository.lockById(id).filter(user -> user.getDeletedAt() == null)
                .orElseThrow(UserService::unauthorized);
    }

    public void logout(String token) {
        String digest = tokenDigest(token);
        if (digest != null) sessions.deleteById(digest);
    }

    private void configureAccount(User user, String password, String hint, String recoveryPassword) {
        user.setPassword(passwordEncoder.encode(password));
        user.setRecoveryHint(hint.strip());
        user.setRecoveryHash(passwordEncoder.encode(recoveryPassword));
        user.setGuest(false);
    }

    private AuthResult issue(User user) {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        sessions.save(new AuthSession(tokenDigest(token), user, Instant.now()));
        return new AuthResult(token, user.getUsername(), Boolean.TRUE.equals(user.getGuest()), user.isSuperAdminAccount());
    }

    private void ensureAvailable(String username) {
        if (userRepository.findByUsername(username).isPresent())
            throw failure(HttpStatus.CONFLICT, "Bu kullanıcı adı kullanılıyor.");
    }

    private static String validateName(String username) {
        if (username == null || username.isBlank() || username.strip().length() > 40)
            throw failure(HttpStatus.BAD_REQUEST, "1–40 karakterlik kullanıcı adı girin.");
        String name = username.strip();
        if (name.chars().anyMatch(Character::isISOControl))
            throw failure(HttpStatus.BAD_REQUEST, "Geçersiz kullanıcı adı.");
        return name;
    }

    private static void validateCredentials(String password, String hint, String recoveryPassword) {
        validateSecret(password, "Parola");
        validateSecret(recoveryPassword, "Kurtarma cevabı");
        if (hint == null || hint.isBlank() || hint.strip().length() > 160)
            throw failure(HttpStatus.BAD_REQUEST, "1–160 karakterlik kurtarma ipucu girin.");
        if (password.equals(recoveryPassword) || hint.contains(password) || hint.contains(recoveryPassword))
            throw failure(HttpStatus.BAD_REQUEST, "Parola ve kurtarma bilgileri birbirinden farklı olmalı.");
    }

    private static void validateSecret(String secret, String name) {
        if (!validSecret(secret)) throw failure(HttpStatus.BAD_REQUEST, name + " 8–72 karakter olmalı (en fazla 72 UTF-8 bayt).");
    }

    private static boolean validSecret(String secret) {
        return secret != null && secret.length() >= 8 && secret.getBytes(StandardCharsets.UTF_8).length <= 72;
    }

    private static int failures(Integer count, Instant blockedUntil, Instant now) {
        return blockedUntil != null && !blockedUntil.isAfter(now) ? 0 : count == null ? 0 : count;
    }

    private static boolean isBlocked(Instant until, Instant now) {
        return until != null && until.isAfter(now);
    }

    private static String tokenDigest(String header) {
        if (header == null) return null;
        String token = header.startsWith("Bearer ") ? header.substring(7) : header;
        if (!token.matches("[A-Za-z0-9_-]{43}")) return null;
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.US_ASCII)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }

    private static ResponseStatusException invalidLogin() { return failure(HttpStatus.UNAUTHORIZED, "Kullanıcı adı veya parola yanlış."); }
    private static ResponseStatusException invalidRecovery() { return failure(HttpStatus.UNAUTHORIZED, "Kurtarma cevabı yanlış."); }
    private static ResponseStatusException locked() { return failure(HttpStatus.TOO_MANY_REQUESTS, "Çok sayıda yanlış deneme. 15 dakika sonra tekrar deneyin."); }
    private static ResponseStatusException unauthorized() { return failure(HttpStatus.UNAUTHORIZED, "Oturum bulunamadı."); }
    private static ResponseStatusException failure(HttpStatus status, String message) { return new ResponseStatusException(status, message); }

    public record AuthResult(String token, String username, boolean guest, boolean superAdmin) {}
}
