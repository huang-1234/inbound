package com.workbuddy.inbound;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import static org.junit.jupiter.api.Assertions.assertNotNull;

@SpringBootTest
@ActiveProfiles("test")
class InboundTradeApplicationTest {

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url",
                () -> "jdbc:h2:mem:context_test;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE");
    }

    @Autowired
    private ApplicationContext context;

    @Test
    void contextLoadsWithAllCollaboratorsWired() {
        assertNotNull(context.getBean("quoteService"));
        assertNotNull(context.getBean("orderService"));
        assertNotNull(context.getBean("cancelService"));
        assertNotNull(context.getBean("paymentService"));
        assertNotNull(context.getBean("termsService"));
        assertNotNull(context.getBean("tradeRequestContextFilter"));
    }
}
