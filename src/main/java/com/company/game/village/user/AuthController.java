package com.company.game.village.user;

import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {
    private final UserService userService;

    @PostMapping("/register")
    public UserService.AuthResult register(@RequestBody Credentials body) {
        return userService.register(body.username(), body.password(), body.recoveryHint(), body.recoveryPassword());
    }

    @PostMapping("/login")
    public UserService.AuthResult login(@RequestBody Credentials body) {
        return userService.login(body.username(), body.password());
    }

    @PostMapping("/guest")
    public UserService.AuthResult guest(@RequestBody Credentials body) {
        return userService.guest(body.username());
    }

    @PostMapping("/recovery/hint")
    public Map<String, String> hint(@RequestBody Credentials body) {
        return Map.of("hint", userService.recoveryHint(body.username()));
    }

    @PostMapping("/recovery/reset")
    public UserService.AuthResult reset(@RequestBody Credentials body) {
        return userService.recover(body.username(), body.recoveryPassword(), body.password());
    }

    @PostMapping("/upgrade")
    public UserService.AuthResult upgrade(@RequestHeader(value = "Authorization", required = false) String token,
                                          @RequestBody Credentials body) {
        return userService.upgrade(token, body.password(), body.recoveryHint(), body.recoveryPassword());
    }

    @GetMapping("/me")
    public Map<String, Object> me(@RequestHeader(value = "Authorization", required = false) String token) {
        User user = userService.requireUser(token);
        return Map.of("username", user.getUsername(), "guest", Boolean.TRUE.equals(user.getGuest()), "superAdmin", user.isSuperAdminAccount());
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(@RequestHeader(value = "Authorization", required = false) String token) {
        userService.logout(token);
        return ResponseEntity.noContent().build();
    }

    record Credentials(String username, String password, String recoveryHint, String recoveryPassword) {}
}
