package com.company.game.village.user;

import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/admin")
@RequiredArgsConstructor
public class AdminController {
    private final AdminService admin;

    @GetMapping("/overview")
    public AdminService.Overview overview(@RequestHeader("Authorization") String token) {
        return admin.overview(token);
    }

    @DeleteMapping("/rooms/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void closeRoom(@RequestHeader("Authorization") String token, @PathVariable UUID id) {
        admin.closeRoom(token, id);
    }

    @PostMapping("/users/{id}/revoke-sessions")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void revokeSessions(@RequestHeader("Authorization") String token, @PathVariable UUID id) {
        admin.revokeSessions(token, id);
    }

    @DeleteMapping("/users/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteAccount(@RequestHeader("Authorization") String token, @PathVariable UUID id) {
        admin.deleteAccount(token, id);
    }
}
