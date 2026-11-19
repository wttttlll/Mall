package com.mallagent.inventory.integration;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mallagent.framework.security.InternalAuthProperties;
import com.mallagent.framework.security.ServiceTokenSigner;
import com.mallagent.framework.security.TokenVersionResolver;
import com.mallagent.inventory.internal.InventoryCommandService;
import com.mallagent.inventory.support.TestJwt;
import com.mallagent.module.inventory.entity.StockSku;
import com.mallagent.module.inventory.mapper.StockFlowMapper;
import com.mallagent.module.inventory.mapper.StockSkuMapper;
import com.mallagent.module.product.api.ProductSkuQueryApi;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
public abstract class AbstractInventoryServiceIntegrationTest {

    @Autowired
    protected MockMvc mockMvc;
    @Autowired
    protected ObjectMapper objectMapper;
    @Autowired
    protected StockSkuMapper stockSkuMapper;
    @Autowired
    protected StockFlowMapper stockFlowMapper;
    @Autowired
    protected InventoryCommandService commandService;
    @Autowired
    protected InternalAuthProperties internalAuthProperties;

    @MockitoBean
    protected ProductSkuQueryApi productSkuQueryApi;
    @MockitoBean
    protected TokenVersionResolver tokenVersionResolver;

    @DynamicPropertySource
    static void jwtProperties(DynamicPropertyRegistry registry) {
        TestJwt.register(registry);
    }

    @BeforeEach
    void baseSetup() {
        when(tokenVersionResolver.resolve(anyLong())).thenReturn(0);
    }

    protected Long seedStock(int stock) {
        Long skuId = Math.abs(UUID.randomUUID().getMostSignificantBits()) % 1_000_000_000L + 10_000_000L;
        stockSkuMapper.upsertPositive(skuId, stock, null);
        return skuId;
    }

    protected StockSku stock(Long skuId) {
        return stockSkuMapper.selectBySkuId(skuId);
    }

    protected String serviceToken(String caller, String target) {
        return new ServiceTokenSigner(internalAuthProperties).sign(caller, target);
    }

    protected MvcResult perform(MockHttpServletRequestBuilder builder) throws Exception {
        return mockMvc.perform(builder).andReturn();
    }

    protected MvcResult internalGet(String path, String token) throws Exception {
        MockHttpServletRequestBuilder builder = get(path);
        if (token != null) {
            builder.header(ServiceTokenSigner.HEADER, token);
        }
        return mockMvc.perform(builder).andReturn();
    }

    protected com.mallagent.module.inventory.api.dto.StockCommand command(
            String bizNo, Long skuId, int quantity) {
        return new com.mallagent.module.inventory.api.dto.StockCommand(
                bizNo,
                List.of(new com.mallagent.module.inventory.api.dto.StockItem(skuId, quantity)));
    }

    protected void assertAvailable(Long skuId, int available, int locked) {
        StockSku current = stock(skuId);
        assertThat(current.getAvailableStock()).isEqualTo(available);
        assertThat(current.getLockedStock()).isEqualTo(locked);
    }
}
