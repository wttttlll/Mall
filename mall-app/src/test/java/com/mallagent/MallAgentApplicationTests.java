package com.mallagent;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest
@ActiveProfiles("test")
class MallAgentApplicationTests extends AbstractJwtTest {

    @Test
    void contextLoads() {
    }
}
