package com.krikbuzz.auth;

import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.blankOrNullString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc
class RoleGuardApiTest {

    // Must match src/test/resources/application.yml
    private static final String ADMIN_EMAIL = "admin@krikbuzz.test";
    private static final String ADMIN_PASSWORD = "AdminPass123!";

    @Autowired
    MockMvc mockMvc;

    @Autowired
    ObjectMapper objectMapper;

    private String loginToken(String email, String password) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"%s"}
                                """.formatted(email, password)))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).get("token").asText();
    }

    private String signupFanToken() throws Exception {
        String email = "fan-" + UUID.randomUUID() + "@test.local";
        MvcResult result = mockMvc.perform(post("/api/auth/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"Password123!","name":"Fan"}
                                """.formatted(email)))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).get("token").asText();
    }

    @Test
    void adminIsSeededFromEnvAndCanLogIn() throws Exception {
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"%s"}
                                """.formatted(ADMIN_EMAIL, ADMIN_PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token", not(blankOrNullString())))
                .andExpect(jsonPath("$.user.role").value("admin"));
    }

    @Test
    void signupCannotTakeTheAdminEmail() throws Exception {
        mockMvc.perform(post("/api/auth/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"Password123!","name":"Copycat","role":"admin"}
                                """.formatted(ADMIN_EMAIL)))
                .andExpect(status().isConflict());
    }

    @Test
    void simulateWithoutTokenReturns401() throws Exception {
        mockMvc.perform(post("/api/matches/demo/simulate"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("Unauthorized"));
    }

    @Test
    void simulateWithFanTokenReturns403() throws Exception {
        String fanToken = signupFanToken();
        mockMvc.perform(post("/api/matches/demo/simulate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fanToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").value("Forbidden"));
    }

    @Test
    void simulateWithAdminTokenIsAllowed() throws Exception {
        String adminToken = loginToken(ADMIN_EMAIL, ADMIN_PASSWORD);
        mockMvc.perform(post("/api/matches/demo/simulate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk());
    }

    @Test
    void invalidTokenIsTreatedAsUnauthenticated() throws Exception {
        mockMvc.perform(post("/api/matches/demo/simulate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer not.a.real.token"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/matches/demo/simulate")
                        .header(HttpHeaders.AUTHORIZATION, "Basic dXNlcjpwYXNz"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void fanFeaturesRequireToken() throws Exception {
        // /api/matches/:id/ask is public by contract (optional token, rate limited).
        for (String path : new String[] {
                "/api/matches/demo/predictions",
                "/api/matches/demo/chat"}) {
            mockMvc.perform(post(path)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{}"))
                    .andExpect(status().isUnauthorized());
        }
    }
}
