package com.company.game.village.user;

import com.company.game.village.room.Room;
import com.company.game.village.room.RoomRepository;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@RequiredArgsConstructor
@Slf4j
@Transactional
public class AdminService {
    private final UserService users;
    private final UserRepository accounts;
    private final AuthSessionRepository sessions;
    private final RoomRepository rooms;

    @Transactional(readOnly = true)
    public Overview overview(String token) {
        users.requireSuperAdmin(token);
        var players = accounts.findByDeletedAtIsNullOrderByUsernameAsc().stream()
                .map(user -> new PlayerSummary(user.getId(), user.getUsername(), Boolean.TRUE.equals(user.getGuest()),
                        user.isSuperAdminAccount(), count(user.getPlays()), count(user.getWins()),
                        sessions.countByUserId(user.getId()), rooms.findRoomsForUser(user.getId()).size()))
                .toList();
        var activeRooms = rooms.findAll().stream().sorted(Comparator.comparingLong(Room::getCreatedAt).reversed())
                .map(room -> new RoomSummary(room.getId(), room.getName(), room.getOwner().getUsername(),
                        room.getCurrentPhase(), room.getPlayers().size(), room.getMaxPlayers()))
                .toList();
        return new Overview(players, activeRooms);
    }

    public void closeRoom(String token, UUID id) {
        User actor = users.requireSuperAdmin(token);
        Room room = rooms.lockById(id).orElseThrow(() -> failure(HttpStatus.NOT_FOUND, "Oda bulunamadı."));
        rooms.delete(room);
        log.info("Superadmin {} closed room {}", actor.getId(), id);
    }

    public void revokeSessions(String token, UUID id) {
        User actor = users.requireSuperAdmin(token);
        User target = manageable(id);
        sessions.revokeAll(target.getId());
        log.info("Superadmin {} revoked sessions for {}", actor.getId(), id);
    }

    public void deleteAccount(String token, UUID id) {
        User actor = users.requireSuperAdmin(token);
        User target = manageable(id);
        // Keep room and vote history consistent. Close or leave visible rooms
        // before anonymizing their accounts.
        if (!rooms.findRoomsForUser(id).isEmpty())
            throw failure(HttpStatus.CONFLICT, "Oyuncunun açık odası var. Önce ilgili odayı kapatın veya oyuncuyu çıkarın.");
        sessions.revokeAll(id);
        target.setUsername("deleted-" + UUID.randomUUID().toString().replace("-", ""));
        target.setEmail(null);
        target.setPassword(null);
        target.setRecoveryHint(null);
        target.setRecoveryHash(null);
        target.setAvatarUrl(null);
        target.setLoginFailures(null);
        target.setLoginBlockedUntil(null);
        target.setRecoveryFailures(null);
        target.setRecoveryBlockedUntil(null);
        target.setIsAdmin(false);
        target.setSuperAdmin(false);
        target.setWins(null);
        target.setEvils(null);
        target.setPlays(null);
        target.setDeletedAt(Instant.now());
        log.info("Superadmin {} deleted account {}", actor.getId(), id);
    }

    private User manageable(UUID id) {
        User target = accounts.lockById(id).filter(user -> user.getDeletedAt() == null)
                .orElseThrow(() -> failure(HttpStatus.NOT_FOUND, "Hesap bulunamadı."));
        if (target.isSuperAdminAccount()) throw failure(HttpStatus.FORBIDDEN, "Süper yönetici hesabı bu ekrandan değiştirilemez.");
        return target;
    }

    private static int count(Integer value) {
        return value == null ? 0 : value;
    }

    private static ResponseStatusException failure(HttpStatus status, String message) {
        return new ResponseStatusException(status, message);
    }

    public record PlayerSummary(UUID id, String username, boolean guest, boolean superAdmin,
                                int plays, int wins, long sessions, int rooms) {}
    public record RoomSummary(UUID id, String name, String owner, Room.GamePhase phase, int players, int capacity) {}
    public record Overview(List<PlayerSummary> players, List<RoomSummary> rooms) {}
}
