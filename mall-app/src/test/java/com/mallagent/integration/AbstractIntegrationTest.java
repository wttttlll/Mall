package com.mallagent.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mallagent.framework.security.TokenVersionResolver;
import com.mallagent.module.product.api.ProductSkuQueryApi;
import com.mallagent.module.product.api.ProductSpuQueryApi;
import com.mallagent.module.user.api.UserAddressQueryApi;
import com.mallagent.module.user.api.UserQueryApi;
import com.mallagent.module.user.api.dto.UserBrief;
import com.mallagent.support.TestJwt;
import com.mallagent.support.TestProductCatalog;
import com.mallagent.support.TestUsers;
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

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
public abstract class AbstractIntegrationTest {

    protected static final String ADMIN_USERNAME = "admin";
    protected static final String TEST_PASSWORD = "Test@123456";

    @Autowired
    protected MockMvc mockMvc;

    @Autowired
    protected ObjectMapper objectMapper;

    @Autowired
    protected StringRedisTemplate redisTemplate;

    @MockitoBean
    protected UserQueryApi userQueryApi;

    @MockitoBean
    protected UserAddressQueryApi userAddressQueryApi;

    @MockitoBean
    protected TokenVersionResolver tokenVersionResolver;

    @MockitoBean
    protected ProductSkuQueryApi productSkuQueryApi;

    @MockitoBean
    protected ProductSpuQueryApi productSpuQueryApi;

    @DynamicPropertySource
    static void jwtProperties(DynamicPropertyRegistry registry) {
        TestJwt.register(registry);
    }

    @BeforeEach
    void prepareUserServices() {
        when(userQueryApi.findUser(anyLong())).thenAnswer(invocation -> {
            Long id = invocation.getArgument(0);
            return TestUsers.findById(id)
                    .map(user -> Optional.of(new UserBrief(
                            user.id(), user.username(), user.nickname())))
                    .orElse(Optional.empty());
        });
        when(userQueryApi.findUsers(anyCollection())).thenAnswer(invocation ->
                TestUsers.briefs(List.copyOf(invocation.getArgument(0))));
        when(userAddressQueryApi.findForUser(anyLong(), anyLong()))
                .thenAnswer(invocation -> TestUsers.findAddress(
                        invocation.getArgument(0), invocation.getArgument(1)));
        when(tokenVersionResolver.resolve(anyLong())).thenReturn(0);
        when(productSkuQueryApi.findSku(anyLong())).thenAnswer(invocation ->
                TestProductCatalog.findSku(invocation.getArgument(0)));
        when(productSkuQueryApi.findSkus(anyCollection())).thenAnswer(invocation ->
                TestProductCatalog.findSkus(List.copyOf(invocation.getArgument(0))));
        when(productSpuQueryApi.findSpu(anyLong())).thenAnswer(invocation ->
                TestProductCatalog.findSpu(invocation.getArgument(0)));
        when(productSpuQueryApi.findSpus(anyCollection())).thenAnswer(invocation ->
                TestProductCatalog.findSpus(List.copyOf(invocation.getArgument(0))));
    }

    protected String uniqueUsername() {
        return "u" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    }

    protected TokenPair register(String username) {
        TestUsers.TestUser user = TestUsers.register(username);
        cacheVersion(user);
        return new TokenPair(
                TestJwt.accessToken(user.id(), username, user.roles(), user.permissions(), user.version()),
                TestJwt.refreshToken(user.id(), username, user.roles(), user.permissions(), user.version())
        );
    }

    protected TokenPair login(String username, String password) {
        TestUsers.TestUser user = TestUsers.find(username);
        assertThat(user).as("test user must be registered first").isNotNull();
        cacheVersion(user);
        return new TokenPair(
                TestJwt.accessToken(user.id(), username, user.roles(), user.permissions(), user.version()),
                TestJwt.refreshToken(user.id(), username, user.roles(), user.permissions(), user.version())
        );
    }

    protected TokenPair adminLogin() {
        TestUsers.TestUser admin = TestUsers.admin();
        cacheVersion(admin);
        return new TokenPair(
                TestJwt.accessToken(admin.id(), admin.username(), admin.roles(),
                        admin.permissions(), admin.version()),
                TestJwt.refreshToken(admin.id(), admin.username(), admin.roles(),
                        admin.permissions(), admin.version())
        );
    }

    protected TestUsers.TestUser user(String username) {
        TestUsers.TestUser user = TestUsers.find(username);
        assertThat(user).isNotNull();
        return user;
    }

    protected MvcResult getJson(String url, String accessToken) throws Exception {
        return perform(get(url), accessToken);
    }

    protected MvcResult postJson(String url, Object body) throws Exception {
        return postJson(url, body, null);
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

    private void cacheVersion(TestUsers.TestUser user) {
        redisTemplate.opsForValue().set(
                "mallagent:auth:user:ver:" + user.id(), String.valueOf(user.version()));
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
