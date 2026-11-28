package com.workbuddy.inbound.common;

import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

/**
 * 方案 §10 指标口径的服务端实现。命名固定，Prometheus 侧自动加 {@code _total} 后缀：
 * <ul>
 *   <li>{@code order_create_total{result,code}} → 提单 QPS = rate(order_create_total{result="success"}[1m])</li>
 *   <li>{@code idempotency_request_total{result}} → 命中率 = 1 - rate(result="new") / rate(全部)</li>
 *   <li>{@code pay_callback_total{result,code}} → 回调失败率 = rate(result="fail") / rate(全部)</li>
 *   <li>{@code api_error_total{code}} → 状态冲突率 / 证件校验失败率 / 汇率不可用等按 code 取</li>
 * </ul>
 * 只做计数，不查库；需要查库的 backlog 类指标见 {@code MetricsSnapshotTask}。
 */
@Component
public class TradeMetrics {
    /** 无细分错误码时统一取值，保证同一指标名下标签集稳定。 */
    static final String NO_CODE = "none";

    private final MeterRegistry registry;

    public TradeMetrics(MeterRegistry registry) {
        this.registry = registry;
    }

    public void orderCreated() {
        registry.counter("order.create", "result", "success", "code", NO_CODE).increment();
    }

    public void orderCreateFailed(String code) {
        registry.counter("order.create", "result", "fail", "code", code).increment();
    }

    /** @param result new / done / processing / failed / conflict */
    public void idempotency(String result) {
        registry.counter("idempotency.request", "result", result).increment();
    }

    /** @param result ok / duplicate / fail */
    public void payCallback(String result, String code) {
        registry.counter("pay.callback", "result", result, "code", code).increment();
    }

    /** 对外错误统一计数，供各错误率告警使用。 */
    public void apiError(String code) {
        registry.counter("api.error", "code", code).increment();
    }
}
