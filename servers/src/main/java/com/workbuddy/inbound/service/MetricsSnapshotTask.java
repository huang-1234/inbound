package com.workbuddy.inbound.service;

import com.workbuddy.inbound.repository.TradeRepository;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.concurrent.atomic.AtomicLong;

/**
 * 需要查库才能算出的堆积类指标（方案 §10）。抓取时不允许打库，
 * 因此由定时任务周期刷新到 Gauge，Prometheus 只读内存值。
 */
@Component
public class MetricsSnapshotTask {
    private static final Logger log = LoggerFactory.getLogger(MetricsSnapshotTask.class);

    private final TradeRepository repo;
    private final AtomicLong refundBacklog = new AtomicLong();
    private final AtomicLong outboxPending = new AtomicLong();

    public MetricsSnapshotTask(TradeRepository repo, MeterRegistry registry) {
        this.repo = repo;
        Gauge.builder("refund.backlog", refundBacklog, AtomicLong::get)
                .description("退款单处于 PROCESSING 的数量")
                .register(registry);
        Gauge.builder("outbox.pending", outboxPending, AtomicLong::get)
                .description("outbox 未投递事件数")
                .register(registry);
    }

    @Scheduled(initialDelay = 30_000, fixedDelay = 60_000)
    public void refresh() {
        try {
            refundBacklog.set(repo.countRefundByStatus("PROCESSING"));
            outboxPending.set(repo.countPendingOutbox());
        } catch (RuntimeException e) {
            // 指标刷新失败不得影响业务，也不得把旧值改成 0（会把告警打哑）
            log.warn("metrics snapshot failed, keep previous values", e);
        }
    }
}
