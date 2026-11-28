package com.workbuddy.inbound.config;

import com.workbuddy.inbound.common.RateLimiter;
import com.workbuddy.inbound.gateway.Gateways;
import com.workbuddy.inbound.repository.TradeRepository;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class GatewayConfig {

    @Bean
    @ConditionalOnProperty(name = "app.redis-limiter.enabled", havingValue = "false", matchIfMissing = true)
    public RateLimiter memoryRateLimiter() { return new RateLimiter.InMemory(); }

    @Bean
    public Gateways.SupplyGateway supplyGateway(TradeRepository repo) {
        return new Gateways.DbSupplyGateway(repo);
    }

    @Bean
    public Gateways.FxGateway fxGateway(TradeRepository repo) {
        return new Gateways.DbFxGateway(repo);
    }

    @Bean
    public Gateways.InventoryGateway inventoryGateway() {
        return new Gateways.InMemoryInventoryGateway();
    }

    @Bean
    public Gateways.RiskGateway riskGateway() {
        return new Gateways.AllowRiskGateway();
    }

    @Bean
    public Gateways.PaymentGateway paymentGateway() {
        return new Gateways.SimplePaymentGateway();
    }

    @Bean
    public Gateways.RefundGateway refundGateway() {
        return new Gateways.LoggingRefundGateway();
    }

    @Bean
    public Gateways.PoliceRegistrationGateway policeGateway() {
        return new Gateways.LoggingPoliceRegistrationGateway();
    }
}
