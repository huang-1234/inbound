package com.workbuddy.inbound.service;

import com.workbuddy.inbound.repository.TradeRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * PENDING_PAY 超时关单：状态机该迁移的唯一写入方（方案 §2.1）。
 */
@Component
public class OrderTimeoutTask {
    private static final Logger log = LoggerFactory.getLogger(OrderTimeoutTask.class);

    private final TradeRepository repo;
    private final long payTimeoutMs;

    public OrderTimeoutTask(TradeRepository repo,
                            @Value("${app.pay-timeout-minutes:15}") long payTimeoutMinutes) {
        this.repo = repo;
        this.payTimeoutMs = payTimeoutMinutes * 60_000L;
    }

    @Scheduled(initialDelay = 60000, fixedDelay = 60000)
    public void closeExpired() {
        int rows = repo.closeExpiredOrders(System.currentTimeMillis() - payTimeoutMs);
        if (rows > 0) log.info("closed expired pending-pay orders count={}", rows);
    }
}
