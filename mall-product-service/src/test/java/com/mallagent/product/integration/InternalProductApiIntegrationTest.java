package com.mallagent.product.integration;

import com.mallagent.framework.security.InternalAuthProperties;
import com.mallagent.framework.security.ServiceTokenSigner;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

class InternalProductApiIntegrationTest extends AbstractProductServiceIntegrationTest {

    @Autowired
    private InternalAuthProperties internalAuthProperties;

    @Test
    void internalApiRequiresServiceToken() throws Exception {
        MvcResult result = mockMvc.perform(get("/internal/products/skus/1")).andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(401);
    }

    @Test
    void validServiceTokenCanReadSkuAndBatch() throws Exception {
        TokenPair admin = adminLogin();
        Long categoryId = createCategory(admin.accessToken(), "internal_cat_" + uniqueSuffix(), 0L, 1);
        Long spuId = createSpu(admin.accessToken(), "internal_spu_" + uniqueSuffix(),
                categoryId, null, "https://example.com/internal.png");
        Long skuId = createSku(admin.accessToken(), spuId, "INTERNAL-SKU-" + uniqueSuffix(),
                "12.34", List.of());
        publish(admin.accessToken(), spuId);

        ServiceTokenSigner signer = new ServiceTokenSigner(internalAuthProperties);
        String token = signer.sign("mall-app", "mall-product");
        MvcResult single = mockMvc.perform(get("/internal/products/skus/" + skuId)
                .header(ServiceTokenSigner.HEADER, token)).andReturn();
        assertThat(single.getResponse().getStatus()).isEqualTo(200);
        assertThat(body(single).path("skuId").asLong()).isEqualTo(skuId);
        assertThat(body(single).path("price").decimalValue()).isEqualByComparingTo("12.34");

        MvcResult batch = mockMvc.perform(post("/internal/products/skus/batch")
                        .header(ServiceTokenSigner.HEADER,
                                signer.sign("mall-app", "mall-product"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(List.of(skuId))))
                .andReturn();
        assertThat(batch.getResponse().getStatus()).isEqualTo(200);
        assertThat(body(batch)).hasSize(1);
    }

    @Test
    void wrongTargetOrCallerIsRejected() throws Exception {
        ServiceTokenSigner signer = new ServiceTokenSigner(internalAuthProperties);
        String wrongTarget = signer.sign("mall-app", "mall-user");
        String wrongCaller = signer.sign("mall-gateway", "mall-product");

        assertThat(mockMvc.perform(get("/internal/products/skus/1")
                .header(ServiceTokenSigner.HEADER, wrongTarget)).andReturn()
                .getResponse().getStatus()).isEqualTo(401);
        assertThat(mockMvc.perform(get("/internal/products/skus/1")
                .header(ServiceTokenSigner.HEADER, wrongCaller)).andReturn()
                .getResponse().getStatus()).isEqualTo(401);
    }

    @Test
    void oversizedBatchIsRejected() throws Exception {
        ServiceTokenSigner signer = new ServiceTokenSigner(internalAuthProperties);
        String token = signer.sign("mall-app", "mall-product");
        List<Long> ids = java.util.stream.LongStream.rangeClosed(1, 201).boxed().toList();
        MvcResult result = mockMvc.perform(post("/internal/products/skus/batch")
                        .header(ServiceTokenSigner.HEADER, token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(ids)))
                .andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(400);
    }
}
