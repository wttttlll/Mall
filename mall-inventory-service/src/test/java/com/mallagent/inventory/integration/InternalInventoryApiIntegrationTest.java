package com.mallagent.inventory.integration;

import com.mallagent.framework.security.ServiceTokenSigner;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

class InternalInventoryApiIntegrationTest extends AbstractInventoryServiceIntegrationTest {

    @Test
    void internalApiRequiresServiceToken() throws Exception {
        MvcResult result = internalGet("/internal/inventory/stocks/1", null);
        assertThat(result.getResponse().getStatus()).isEqualTo(401);
    }

    @Test
    void validCallerAndTargetCanReserve() throws Exception {
        Long skuId = seedStock(10);
        String orderNo = "HTTP_" + System.nanoTime();
        String token = serviceToken("mall-app", "mall-inventory");
        MvcResult result = mockMvc.perform(post("/internal/inventory/reservations")
                        .header(ServiceTokenSigner.HEADER, token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                java.util.Map.of("bizNo", orderNo,
                                        "items", List.of(java.util.Map.of(
                                                "skuId", skuId, "quantity", 2))))))
                .andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(body(result).path("status").asText()).isEqualTo("RESERVED");
        assertAvailable(skuId, 8, 2);
        // 同一个服务 Token 的 nonce 不能重放。
        MvcResult replay = mockMvc.perform(post("/internal/inventory/reservations")
                        .header(ServiceTokenSigner.HEADER, token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                java.util.Map.of("bizNo", orderNo,
                                        "items", List.of(java.util.Map.of(
                                                "skuId", skuId, "quantity", 2))))))
                .andReturn();
        assertThat(replay.getResponse().getStatus()).isEqualTo(401);
    }

    @Test
    void wrongTargetOrCallerIsRejected() throws Exception {
        String wrongTarget = serviceToken("mall-app", "mall-product");
        String wrongCaller = serviceToken("mall-product", "mall-inventory");
        assertThat(internalGet("/internal/inventory/stocks/1", wrongTarget)
                .getResponse().getStatus()).isEqualTo(401);
        assertThat(internalGet("/internal/inventory/stocks/1", wrongCaller)
                .getResponse().getStatus()).isEqualTo(401);
    }

    @Test
    void batchQueryReturnsSnapshots() throws Exception {
        Long skuId = seedStock(7);
        String token = serviceToken("mall-app", "mall-inventory");
        MvcResult result = mockMvc.perform(post("/internal/inventory/stocks/batch")
                        .header(ServiceTokenSigner.HEADER, token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(List.of(skuId))))
                .andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(body(result).get(0).path("availableStock").asInt()).isEqualTo(7);
        assertThat(internalGet("/internal/inventory/stocks/" + skuId,
                serviceToken("mall-app", "mall-inventory"))
                .getResponse().getStatus()).isEqualTo(200);
    }

    private com.fasterxml.jackson.databind.JsonNode body(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }
}
