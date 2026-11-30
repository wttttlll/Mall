package com.mallagent.product.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mallagent.framework.security.TokenVersionResolver;
import com.mallagent.module.product.service.ProductCacheService;
import com.mallagent.product.support.TestJwt;
import com.mallagent.product.support.TestUsers;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
public abstract class AbstractProductServiceIntegrationTest {

    protected static final String TEST_PASSWORD = "Test@123456";
    protected static final String CATEGORY_TREE_CACHE_KEY = "mallagent:product:category:tree:v1";

    @Autowired
    protected MockMvc mockMvc;

    @Autowired
    protected ObjectMapper objectMapper;

    @Autowired
    protected StringRedisTemplate stringRedisTemplate;

    @Autowired
    protected ProductCacheService productCacheService;

    @MockitoBean
    protected TokenVersionResolver tokenVersionResolver;

    @DynamicPropertySource
    static void jwtProperties(DynamicPropertyRegistry registry) {
        TestJwt.register(registry);
    }

    @BeforeEach
    void prepareTokenVersion() {
        when(tokenVersionResolver.resolve(anyLong())).thenReturn(0);
    }

    protected String uniqueUsername() {
        return "p" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    }

    protected TokenPair register(String username) {
        TestUsers.TestUser user = TestUsers.register(username);
        return new TokenPair(
                TestJwt.accessToken(user.id(), username, user.roles(),
                        user.permissions(), user.version()),
                TestJwt.refreshToken(user.id(), username, user.roles(),
                        user.permissions(), user.version())
        );
    }

    protected TokenPair login(String username, String password) {
        TestUsers.TestUser user = TestUsers.find(username);
        assertThat(user).as("test user must be registered first").isNotNull();
        return new TokenPair(
                TestJwt.accessToken(user.id(), username, user.roles(),
                        user.permissions(), user.version()),
                TestJwt.refreshToken(user.id(), username, user.roles(),
                        user.permissions(), user.version())
        );
    }

    protected TokenPair adminLogin() {
        TestUsers.TestUser admin = TestUsers.admin();
        return new TokenPair(
                TestJwt.accessToken(admin.id(), admin.username(), admin.roles(),
                        admin.permissions(), admin.version()),
                TestJwt.refreshToken(admin.id(), admin.username(), admin.roles(),
                        admin.permissions(), admin.version())
        );
    }

    protected void assignRole(String adminToken, String username, String roleCode) {
        TestUsers.assignRole(username, roleCode);
    }

    protected String uniqueSuffix() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 8);
    }

    protected Long createCategory(String token, String name, Long parentId, Integer status) throws Exception {
        Map<String, Object> request = new LinkedHashMap<>();
        request.put("name", name);
        request.put("parentId", parentId);
        request.put("sort", 0);
        request.put("status", status == null ? 1 : status);

        MvcResult result = postJson("/api/v1/admin/product/categories", request, token);
        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        return body(result).path("data").path("id").asLong();
    }

    protected Long createBrand(String token, String name) throws Exception {
        Map<String, Object> request = new LinkedHashMap<>();
        request.put("name", name);
        request.put("logoUrl", "https://example.com/logo.png");
        request.put("description", "测试品牌");
        request.put("status", 1);
        request.put("sort", 0);

        MvcResult result = postJson("/api/v1/admin/product/brands", request, token);
        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        return body(result).path("data").path("id").asLong();
    }

    protected Long createSpu(String token,
                             String name,
                             Long categoryId,
                             Long brandId,
                             String mainImage) throws Exception {
        Map<String, Object> request = new LinkedHashMap<>();
        request.put("name", name);
        request.put("subtitle", "测试副标题");
        request.put("categoryId", categoryId);
        request.put("brandId", brandId);
        request.put("mainImage", mainImage);
        request.put("images", mainImage == null
                ? List.of()
                : List.of(mainImage, "https://example.com/gallery.jpg"));
        request.put("description", "测试商品描述");
        request.put("sort", 0);

        MvcResult result = postJson("/api/v1/admin/product/spus", request, token);
        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        return body(result).path("data").path("id").asLong();
    }

    protected Long createSpec(String token, Long spuId, String name) throws Exception {
        MvcResult result = postJson("/api/v1/admin/product/spus/" + spuId + "/specs",
                Map.of("name", name, "sort", 0), token);
        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        return body(result).path("data").path("id").asLong();
    }

    protected Long createSpecValue(String token, Long spuId, Long specId, String value) throws Exception {
        MvcResult result = postJson(
                "/api/v1/admin/product/spus/" + spuId + "/specs/" + specId + "/values",
                Map.of("value", value, "sort", 0), token);
        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        return body(result).path("data").path("id").asLong();
    }

    protected Long createSku(String token,
                             Long spuId,
                             String skuCode,
                             String price,
                             List<Long> specValueIds) throws Exception {
        Map<String, Object> request = new LinkedHashMap<>();
        request.put("skuCode", skuCode);
        request.put("price", new BigDecimal(price));
        request.put("marketPrice", new BigDecimal("199.00"));
        request.put("imageUrl", "https://example.com/sku.png");
        request.put("specValueIds", specValueIds);
        request.put("status", 1);

        MvcResult result = postJson("/api/v1/admin/product/spus/" + spuId + "/skus", request, token);
        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        return body(result).path("data").path("id").asLong();
    }

    protected MvcResult publish(String token, Long spuId) throws Exception {
        return putEmpty("/api/v1/admin/product/spus/" + spuId + "/on-shelf", token);
    }

    protected MvcResult offShelf(String token, Long spuId) throws Exception {
        return putEmpty("/api/v1/admin/product/spus/" + spuId + "/off-shelf", token);
    }

    protected JsonNode userDetail(String token, Long spuId) throws Exception {
        return body(getJson("/api/v1/products/" + spuId, token));
    }

    protected String spuDetailCacheKey(Long spuId) {
        return "mallagent:product:spu:detail:v1:" + spuId;
    }

    protected MvcResult getJson(String url, String accessToken) throws Exception {
        return perform(get(url), accessToken);
    }

    protected MvcResult postJson(String url, Object body, String accessToken) throws Exception {
        return perform(post(url)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(body)), accessToken);
    }

    protected MvcResult putJson(String url, Object body, String accessToken) throws Exception {
        return perform(put(url)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(body)), accessToken);
    }

    protected MvcResult putEmpty(String url, String accessToken) throws Exception {
        return perform(put(url), accessToken);
    }

    protected MvcResult deleteJson(String url, String accessToken) throws Exception {
        return perform(delete(url), accessToken);
    }

    protected JsonNode body(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private MvcResult perform(MockHttpServletRequestBuilder builder, String accessToken) throws Exception {
        if (accessToken != null) {
            builder.header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken);
        }
        return mockMvc.perform(builder).andReturn();
    }

    protected record TokenPair(String accessToken, String refreshToken) {
    }
}
