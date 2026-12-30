package com.company.game.village.room;

import com.company.game.village.user.User;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface RoomRepository extends JpaRepository<Room, UUID> {
    @Query("select distinct r.id from Room r left join r.players p where r.owner.id = :id or p.user.id = :id")
    List<UUID> findRoomsForUser(@Param("id") UUID userId);

    Optional<Room> findByName(String name);

    List<Room> findByOwner(User owner);

    Optional<Room> findByInviteToken(String inviteToken);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from Room r where r.id = :id")
    Optional<Room> lockById(@Param("id") UUID id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from Room r where r.inviteToken = :token")
    Optional<Room> lockByInviteToken(@Param("token") String token);
}
