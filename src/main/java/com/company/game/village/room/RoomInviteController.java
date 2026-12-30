package com.company.game.village.room;

import com.company.game.village.user.UserService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequiredArgsConstructor
public class RoomInviteController {
    private final RoomInviteService invites;
    private final UserService users;

    @PostMapping("/api/rooms/{id}/invite")
    public RoomInviteService.Invite invite(@PathVariable UUID id,
                                           @RequestHeader("Authorization") String authorization,
                                           @RequestBody InviteRequest request) {
        return invites.invite(id, users.requireUser(authorization), request.rotate());
    }

    // The capability is in the request body rather than the logged URL.
    @PostMapping("/api/invites/info")
    public RoomInviteService.InviteInfo info(@RequestBody JoinRequest request) {
        return invites.info(request.token());
    }

    @PostMapping("/api/invites/join")
    public RoomInviteService.Joined join(@RequestBody JoinRequest request,
                                         @RequestHeader(value = "Authorization", required = false) String authorization) {
        return invites.join(request.token(), request.username(), authorization);
    }

    record InviteRequest(boolean rotate) {}
    record JoinRequest(String token, String username) {}
}
