package com.company.game.village.room;

import com.company.game.village.user.User;
import com.company.game.village.user.UserService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Transactional
public class RoomInviteService {
    private final RoomRepository rooms;
    private final RoomPlayerService players;
    private final UserService users;
    private final SecureRandom random = new SecureRandom();

    public Invite invite(UUID roomId, User user, boolean rotate) {
        Room room = rooms.lockById(roomId).orElseThrow(RoomInviteService::notFound);
        boolean owner = room.getOwner().getId().equals(user.getId());
        if (!players.isPlayerInRoom(room, user) || rotate && !owner)
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Bu daveti yönetemezsin.");
        if (room.getInviteToken() == null || rotate) {
            byte[] bytes = new byte[32];
            random.nextBytes(bytes);
            room.setInviteToken(Base64.getUrlEncoder().withoutPadding().encodeToString(bytes));
        }
        return new Invite(room.getInviteToken(), owner);
    }

    @Transactional(readOnly = true)
    public InviteInfo info(String token) {
        Room room = rooms.findByInviteToken(validate(token)).orElseThrow(RoomInviteService::notFound);
        return new InviteInfo(room.getName(), players.canJoin(room));
    }

    public Joined join(String token, String username, String authorization) {
        // Check the capability and available slot before creating any guest.
        Room room = rooms.lockByInviteToken(validate(token)).orElseThrow(RoomInviteService::notFound);
        if (authorization != null && !authorization.isBlank()) {
            User user = users.requireUser(authorization);
            players.join(room, user);
            return new Joined(room.getId(), user.getUsername(), Boolean.TRUE.equals(user.getGuest()), null);
        }
        players.requireOpenSlot(room);
        UserService.AuthResult guest = users.guest(username);
        User user = users.requireUser(guest.token());
        players.join(room, user);
        return new Joined(room.getId(), guest.username(), true, guest.token());
    }

    private static String validate(String token) {
        if (token == null || !token.matches("[A-Za-z0-9_-]{43}")) throw notFound();
        return token;
    }

    private static ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Davet bağlantısı geçersiz veya yenilenmiş.");
    }

    public record Invite(String token, boolean canRotate) {}
    public record InviteInfo(String roomName, boolean canJoin) {}
    public record Joined(UUID roomId, String username, boolean guest, String token) {}
}
