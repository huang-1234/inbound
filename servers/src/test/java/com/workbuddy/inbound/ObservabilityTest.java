package com.workbuddy.inbound;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 观测端点自测：跑真实内嵌 Tomcat，验证探针与指标端点
 * 在完整过滤器链下免鉴权可达（业务 filter 曾把 /actuator 拦成 401）。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
// Spring Boot 测试默认关闭指标导出（management.defaults.metrics.export.enabled=false），
// 不显式打开则 prometheus 端点不会被注册。
@AutoConfigureObservability
class ObservabilityTest {

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url",
                () -> "jdbc:h2:mem:observability;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE");
    }

    @Autowired
    private TestRestTemplate http;


    @Test
    @DisplayName("健康探针免鉴权：无 Authorization 也返回 UP，且带 liveness/readiness 分组")
    void healthIsPublic() {
        ResponseEntity<String> health = http.getForEntity("/actuator/health", String.class);
        assertEquals(200, health.getStatusCode().value(), health.getBody());
        assertTrue(health.getBody().contains("\"status\":\"UP\""), health.getBody());
        assertTrue(health.getBody().contains("liveness"), health.getBody());
        assertTrue(health.getBody().contains("readiness"), health.getBody());

        assertEquals(200, http.getForEntity("/actuator/health/readiness", String.class)
                .getStatusCode().value());
        assertEquals(200, http.getForEntity("/actuator/health/liveness", String.class)
                .getStatusCode().value());
    }

    @Test
    @DisplayName("Prometheus 端点免鉴权，且 §10 自定义指标已注册")
    void prometheusExposesTradeMetrics() {
        ResponseEntity<String> result = http.getForEntity("/actuator/prometheus", String.class);
        assertEquals(200, result.getStatusCode().value());
        String text = result.getBody();
        assertNotNull(text);
        // backlog 类 Gauge 在启动时即注册，可直接断言
        assertTrue(text.contains("refund_backlog"), "缺少 refund_backlog");
        assertTrue(text.contains("outbox_pending"), "缺少 outbox_pending");
        assertTrue(text.contains("jvm_memory_used_bytes"), "缺少 JVM 指标");
    }
}
