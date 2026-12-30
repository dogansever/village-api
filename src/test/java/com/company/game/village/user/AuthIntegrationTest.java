package com.company.game.village.user;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
        "spring.profiles.active=local",
        "spring.datasource.url=jdbc:h2:mem:village-auth-test;DB_CLOSE_DELAY=-1",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.show-sql=false",
        "spring.h2.console.enabled=false"
})
@AutoConfigureMockMvc
class AuthIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired UserRepository users;

    @Test
    void registerLoginRecoverAndRevokePersistentSessions() throws Exception {
        String username = name();
        String initial = token(postAuth("register", Map.of(
                "username", username, "password", "first-password", "recoveryHint", "First car",
                "recoveryPassword", "secret-recovery"), null, 200));
        assertThat(users.findByUsername(username).orElseThrow().getPassword()).isNotEqualTo("first-password");
        assertThat(users.findByUsername(username).orElseThrow().getRecoveryHash()).isNotEqualTo("secret-recovery");
        mvc.perform(get("/api/auth/me").header("Authorization", bearer(initial)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.username").value(username));
        mvc.perform(get("/api/rooms")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/rooms").header("Authorization", bearer(initial))).andExpect(status().isOk());

        postAuth("login", Map.of("username", username, "password", "wrong-password"), null, 401);
        String second = token(postAuth("login", Map.of("username", username, "password", "first-password"), null, 200));
        assertThat(second).isNotEqualTo(initial);
        postAuth("recovery/hint", Map.of("username", username), null, 200)
                .andExpect(jsonPath("$.hint").value("First car"));

        String recovered = token(postAuth("recovery/reset", Map.of(
                "username", username, "recoveryPassword", "secret-recovery", "password", "new-password"), null, 200));
        mvc.perform(get("/api/auth/me").header("Authorization", bearer(initial))).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/auth/me").header("Authorization", bearer(second))).andExpect(status().isUnauthorized());
        postAuth("login", Map.of("username", username, "password", "first-password"), null, 401);
        postAuth("login", Map.of("username", username, "password", "new-password"), null, 200);
        mvc.perform(post("/api/auth/logout").header("Authorization", bearer(recovered)))
                .andExpect(status().isNoContent());
        mvc.perform(get("/api/auth/me").header("Authorization", bearer(recovered))).andExpect(status().isUnauthorized());
    }

    @Test
    void guestCannotBeClaimedByNameAndUpgradePreservesIdentity() throws Exception {
        String username = name();
        String guest = token(postAuth("guest", Map.of("username", username), null, 200));
        UUID id = users.findByUsername(username).orElseThrow().getId();
        postAuth("guest", Map.of("username", username), null, 409);
        postAuth("login", Map.of("username", username, "password", "guest-password"), null, 401);
        String upgraded = token(postAuth("upgrade", Map.of("password", "guest-password",
                "recoveryHint", "Saved clue", "recoveryPassword", "guest-recovery"), guest, 200));
        assertThat(users.findByUsername(username).orElseThrow().getId()).isEqualTo(id);
        mvc.perform(get("/api/auth/me").header("Authorization", bearer(guest))).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/auth/me").header("Authorization", bearer(upgraded)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.guest").value(false));
        postAuth("login", Map.of("username", username, "password", "guest-password"), null, 200);
    }

    @Test
    void fifthWrongRecoveryAttemptLocksEvenCorrectPassword() throws Exception {
        String username = name();
        postAuth("register", Map.of("username", username, "password", "valid-password",
                "recoveryHint", "Clue", "recoveryPassword", "right-recovery"), null, 200);
        for (int attempt = 1; attempt <= 5; attempt++) {
            postAuth("recovery/reset", Map.of("username", username, "password", "new-password",
                    "recoveryPassword", "wrong-recovery"), null, attempt == 5 ? 429 : 401);
        }
        postAuth("recovery/reset", Map.of("username", username, "password", "new-password",
                "recoveryPassword", "right-recovery"), null, 429);
        assertThat(users.findByUsername(username).orElseThrow().getRecoveryFailures()).isEqualTo(5);
    }

    @Test
    void lockedRoomInviteAdmitsGuestsAndExistingUsersAndCanBeRotated() throws Exception {
        String ownerName = name();
        String owner = token(postAuth("guest", Map.of("username", ownerName), null, 200));
        String roomId = room(owner, 5);
        String invite = invite(roomId, owner, false);
        assertThat(invite).hasSize(43);
        assertThat(invite(roomId, owner, false)).isEqualTo(invite);
        postJson("/api/invites/info", Map.of("token", invite), null, 200)
                .andExpect(jsonPath("$.canJoin").value(true));

        String guestName = name();
        JsonNode joined = body(postJson("/api/invites/join", Map.of("token", invite, "username", guestName), null, 200));
        String guestToken = joined.get("token").asText();
        assertThat(joined.get("roomId").asText()).isEqualTo(roomId);
        assertThat(joined.get("guest").asBoolean()).isTrue();

        String registered = token(postAuth("register", Map.of("username", name(), "password", "first-password",
                "recoveryHint", "Clue", "recoveryPassword", "secret-recovery"), null, 200));
        mvc.perform(post("/api/rooms/" + roomId + "/join").header("Authorization", bearer(registered)))
                .andExpect(status().isForbidden());
        postJson("/api/invites/join", Map.of("token", invite), registered, 200)
                .andExpect(jsonPath("$.guest").value(false)).andExpect(jsonPath("$.token").doesNotExist());
        postJson("/api/invites/join", Map.of("token", invite), registered, 200);
        mvc.perform(get("/api/rooms/" + roomId).header("Authorization", bearer(owner)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.players.length()").value(3))
                .andExpect(jsonPath("$.inviteToken").doesNotExist()).andExpect(jsonPath("$.joinKey").doesNotExist());
        postJson("/api/rooms/" + roomId + "/invite", Map.of("rotate", true), guestToken, 403);

        String rotated = invite(roomId, owner, true);
        assertThat(rotated).isNotEqualTo(invite);
        postJson("/api/invites/info", Map.of("token", invite), null, 404);
        String rejected = name();
        postJson("/api/invites/join", Map.of("token", invite, "username", rejected), null, 404);
        assertThat(users.findByUsername(rejected)).isEmpty();
        for (int i = 0; i < 2; i++) postJson("/api/invites/join", Map.of("token", rotated, "username", name()), null, 200);
        String excess = name();
        postJson("/api/invites/join", Map.of("token", rotated, "username", excess), null, 409);
        assertThat(users.findByUsername(excess)).isEmpty();
        postJson("/api/rooms/" + roomId + "/phase", Map.of("phase", "start-game"), owner, 200);
        postJson("/api/invites/join", Map.of("token", rotated), guestToken, 200);
        postJson("/api/invites/join", Map.of("token", rotated, "username", name()), null, 409);
        String upgraded = token(postAuth("upgrade", Map.of("password", "guest-password",
                "recoveryHint", "Saved clue", "recoveryPassword", "guest-recovery"), guestToken, 200));
        mvc.perform(get("/api/rooms/" + roomId).header("Authorization", bearer(upgraded))).andExpect(status().isOk());
    }

    @Test
    void concurrentInviteJoinsNeverOverfillRoomOrLeaveRejectedGuest() throws Exception {
        String owner = token(postAuth("guest", Map.of("username", name()), null, 200));
        String roomId = room(owner, 5);
        String invite = invite(roomId, owner, false);
        for (int i = 0; i < 3; i++) postJson("/api/invites/join", Map.of("token", invite, "username", name()), null, 200);
        String first = name();
        String second = name();
        var executor = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            var tasks = java.util.List.<java.util.concurrent.Callable<Integer>>of(
                    () -> joinStatus(invite, first), () -> joinStatus(invite, second));
            var results = executor.invokeAll(tasks);
            assertThat(java.util.List.of(results.get(0).get(), results.get(1).get())).containsExactlyInAnyOrder(200, 409);
        } finally { executor.shutdownNow(); }
        assertThat(java.util.List.of(users.findByUsername(first).isPresent(), users.findByUsername(second).isPresent()))
                .containsExactlyInAnyOrder(true, false);
        mvc.perform(get("/api/rooms/" + roomId).header("Authorization", bearer(owner)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.players.length()").value(5));
    }

    @Test
    void superadminManagementRequiresPersistedRoleAndPreservesGameRules() throws Exception {
        String adminName=name();
        String admin=token(postAuth("register",Map.of("username",adminName,"password","admin-password",
                "recoveryHint","Admin clue","recoveryPassword","admin-recovery"),null,200));
        String playerName=name();
        String player=token(postAuth("register",Map.of("username",playerName,"password","player-password",
                "recoveryHint","Player clue","recoveryPassword","player-recovery","superAdmin",true),null,200));
        UUID playerId=users.findByUsername(playerName).orElseThrow().getId();
        String guest=token(postAuth("guest",Map.of("username",name()),null,200));
        mvc.perform(get("/api/admin/overview")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/admin/overview").header("Authorization",bearer(player))).andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/overview").header("Authorization",bearer(guest))).andExpect(status().isForbidden());
        mvc.perform(get("/api/auth/me").header("Authorization",bearer(player)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.superAdmin").value(false));
        var account=users.findByUsername(adminName).orElseThrow();
        account.setSuperAdmin(true);
        users.saveAndFlush(account);
        mvc.perform(get("/api/auth/me").header("Authorization",bearer(admin)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.superAdmin").value(true));
        String playerRoom=room(player,5);
        mvc.perform(get("/api/admin/overview").header("Authorization",bearer(admin)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.players").isArray()).andExpect(jsonPath("$.rooms").isArray())
                .andExpect(jsonPath("$.rooms[*].inviteToken").doesNotExist())
                .andExpect(jsonPath("$.rooms[*].joinKey").doesNotExist());
        mvc.perform(get("/api/rooms/"+playerRoom).header("Authorization",bearer(admin))).andExpect(status().isForbidden());
        mvc.perform(delete("/api/admin/rooms/"+playerRoom).header("Authorization",bearer(player))).andExpect(status().isForbidden());
        mvc.perform(delete("/api/admin/users/"+playerId).header("Authorization",bearer(admin))).andExpect(status().isConflict());
        mvc.perform(delete("/api/admin/users/"+account.getId()).header("Authorization",bearer(admin))).andExpect(status().isForbidden());
        mvc.perform(delete("/api/admin/rooms/"+playerRoom).header("Authorization",bearer(admin))).andExpect(status().isNoContent());
        mvc.perform(get("/api/rooms/"+playerRoom).header("Authorization",bearer(player))).andExpect(status().isNotFound());
        mvc.perform(post("/api/admin/users/"+playerId+"/revoke-sessions").header("Authorization",bearer(admin))).andExpect(status().isNoContent());
        mvc.perform(get("/api/auth/me").header("Authorization",bearer(player))).andExpect(status().isUnauthorized());
        String second=token(postAuth("login",Map.of("username",playerName,"password","player-password"),null,200));
        mvc.perform(delete("/api/admin/users/"+playerId).header("Authorization",bearer(admin))).andExpect(status().isNoContent());
        mvc.perform(get("/api/auth/me").header("Authorization",bearer(second))).andExpect(status().isUnauthorized());
        postAuth("login",Map.of("username",playerName,"password","player-password"),null,401);
        var removed=users.findById(playerId).orElseThrow();
        assertThat(removed.getDeletedAt()).isNotNull();
        assertThat(removed.getPassword()).isNull();
        assertThat(removed.getRecoveryHash()).isNull();
        assertThat(removed.getUsername()).isNotEqualTo(playerName);
        assertThat(users.findByUsername(playerName)).isEmpty();
        String adminRoom=room(admin,5);
        postJson("/api/rooms",Map.of("name",name(),"maxPlayers",5),admin,400);
        mvc.perform(delete("/api/admin/rooms/"+adminRoom).header("Authorization",bearer(admin))).andExpect(status().isNoContent());
    }

    private int joinStatus(String invite, String name) throws Exception {
        return mvc.perform(post("/api/invites/join").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("token", invite, "username", name))))
                .andReturn().getResponse().getStatus();
    }

    private String room(String token, int capacity) throws Exception {
        return body(postJson("/api/rooms", Map.of("name", name(), "maxPlayers", capacity, "joinKey", "secret"), token, 200))
                .get("id").asText();
    }

    private String invite(String roomId, String token, boolean rotate) throws Exception {
        return body(postJson("/api/rooms/" + roomId + "/invite", Map.of("rotate", rotate), token, 200)).get("token").asText();
    }

    private JsonNode body(org.springframework.test.web.servlet.ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }

    private org.springframework.test.web.servlet.ResultActions postJson(String path, Map<String, ?> body, String token, int expected) throws Exception {
        var request = post(path).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        if (token != null) request.header("Authorization", bearer(token));
        return mvc.perform(request).andExpect(status().is(expected));
    }

    private org.springframework.test.web.servlet.ResultActions postAuth(String path, Map<String, ?> body, String token, int expected) throws Exception {
        var request = post("/api/auth/" + path).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(body));
        if (token != null) request.header("Authorization", bearer(token));
        return mvc.perform(request).andExpect(status().is(expected));
    }

    private String token(org.springframework.test.web.servlet.ResultActions result) throws Exception {
        MvcResult response = result.andReturn();
        JsonNode value = json.readTree(response.getResponse().getContentAsString());
        return value.get("token").asText();
    }

    private static String bearer(String token) { return "Bearer " + token; }
    private static String name() { return "test-" + UUID.randomUUID().toString().substring(0, 12); }
}
