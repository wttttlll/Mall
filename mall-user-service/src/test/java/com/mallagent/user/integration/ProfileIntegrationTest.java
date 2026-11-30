package com.mallagent.user.integration;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ProfileIntegrationTest extends AbstractUserServiceIntegrationTest {

    @Test
    void profileUpdateIsIsolatedPerUser() throws Exception {
        TokenPair owner = register(uniqueUsername());
        TokenPair other = register(uniqueUsername());

        MvcResult updated = putJson("/api/v1/users/me",
                Map.of("nickname", "订单本人"), owner.accessToken());
        assertThat(updated.getResponse().getStatus()).isEqualTo(200);
        assertThat(body(updated).path("data").path("nickname").asText()).isEqualTo("订单本人");

        JsonNode otherProfile = body(getJson("/api/v1/users/me", other.accessToken())).path("data");
        assertThat(otherProfile.path("nickname").asText(null)).isNotEqualTo("订单本人");
    }
}
