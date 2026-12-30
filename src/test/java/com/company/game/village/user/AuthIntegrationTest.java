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

    private org.springframework.test.web.servlet.ResultActions postAuth(String path, Map<String, String> body, String token, int expected) throws Exception {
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
