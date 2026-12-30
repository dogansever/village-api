package com.company.game.village.user;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.SignatureAlgorithm;
import io.jsonwebtoken.security.Keys;
import jakarta.annotation.PostConstruct;
import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.beans.factory.annotation.Value;
import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import org.springframework.stereotype.Service;

import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional
public class UserService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;

    @Value("${village.jwt-secret:}")
    private String configuredJwtSecret;
    private SecretKey jwtKey;

    @PostConstruct
    public void onStart() {
        jwtKey = configuredJwtSecret.isBlank()
                ? Keys.secretKeyFor(SignatureAlgorithm.HS256)
                : Keys.hmacShaKeyFor(configuredJwtSecret.getBytes(StandardCharsets.UTF_8));
        try {
            register("DoganS", "dogansever@test.com", "1", true);
        } catch (Exception e) {
            // zaten varsa hata fırlatır, yoksa oluşturur
        }
    }

    public User register(String username, String email, String password, boolean isAdmin) {
        if (userRepository.findByUsername(username).isPresent())
            throw new RuntimeException("Username already exists");

        //if (userRepository.findByEmail(email).isPresent())
        //    throw new RuntimeException("Email already exists");

        User user = new User();
        user.setUsername(username);
        user.setEmail(email);
        user.setIsAdmin(isAdmin);
        user.setPassword(passwordEncoder.encode(password));

        return userRepository.save(user);
    }

    public String login(String username, String password) {
        log.info("Login attempt for user: {}.", username);
        User user = null;
        try {
            user = userRepository.findByUsername(username)
                    .orElseThrow(() -> new RuntimeException("User not found"));
        } catch (RuntimeException e) {
            user = register(username, username + "@test.com", password, false);
        }

        // if (!passwordEncoder.matches(password, user.getPassword()))
       //     throw new RuntimeException("Invalid password");

        // Basit JWT token üretimi (örnek)
        return Jwts.builder()
                .setSubject(user.getId().toString())
                .signWith(jwtKey)
                .compact();
    }

    public User getUserFromToken(String tokenHeader) {
        try {
            String token = tokenHeader.replace("Bearer ", "");
            Claims claims = Jwts.parserBuilder()
                    .setSigningKey(jwtKey)
                    .build()
                    .parseClaimsJws(token)
                    .getBody();
            UUID userId = UUID.fromString(claims.getSubject());
            return userRepository.findById(userId).orElse(null);
        } catch (Exception e) {
            return null;
        }
    }
}


