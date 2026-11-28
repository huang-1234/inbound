package com.workbuddy.inbound.gateway;

import com.workbuddy.inbound.common.Common.BizException;
import com.workbuddy.inbound.common.Common.ErrorCode;
import com.workbuddy.inbound.common.Common.Ids;
import com.workbuddy.inbound.domain.Model;
import com.workbuddy.inbound.repository.TradeRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public final class Gateways {
    private Gateways() {}

    public interface SupplyGateway {
        Model.HotelInfo findHotel(String hotelId);
    }

    public static class DbSupplyGateway implements SupplyGateway {
        private final TradeRepository repo;
        public DbSupplyGateway(TradeRepository repo) { this.repo = repo; }
        @Override public Model.HotelInfo findHotel(String hotelId) {
            Model.HotelInfo hotel = repo.findHotel(hotelId);
            if (hotel == null) throw new BizException(ErrorCode.DOWNSTREAM_UNAVAILABLE);
            return hotel;
        }
    }

    public interface FxGateway {
        Model.FxRate getRate(String quoteCurrency, long now);
    }

    public static class DbFxGateway implements FxGateway {
        private final TradeRepository repo;
        public DbFxGateway(TradeRepository repo) { this.repo = repo; }
        @Override public Model.FxRate getRate(String quoteCurrency, long now) {
            Model.FxRate rate = repo.findActiveFxRate("CNY", quoteCurrency, now);
            if (rate == null) throw new BizException(ErrorCode.FX_RATE_UNAVAILABLE);
            return rate;
        }
    }

    public interface InventoryGateway {
        String hold(String hotelId, String roomTypeId, int qty, long expireAt);
        boolean isValid(String token, long now);
        void release(String token);
        void releasePrevious(String userScope, String token);
    }

    public static class InMemoryInventoryGateway implements InventoryGateway {
        private final Map<String, Long> expires = new ConcurrentHashMap<>();
        private final Map<String, String> previous = new ConcurrentHashMap<>();

        @Override public String hold(String hotelId, String roomTypeId, int qty, long expireAt) {
            String token = Ids.uuid("hold");
            expires.put(token, expireAt);
            return token;
        }
        @Override public boolean isValid(String token, long now) {
            Long exp = expires.get(token);
            return exp != null && exp > now;
        }
        @Override public void release(String token) { if (token != null) expires.remove(token); }
        @Override public void releasePrevious(String userScope, String token) {
            String old = previous.put(userScope, token);
            if (old != null && !old.equals(token)) release(old);
        }
    }

    public interface RiskGateway {
        void check(String userId, String orderNo, java.util.List<Model.Guest> guests);
    }

    public static class AllowRiskGateway implements RiskGateway {
        @Override public void check(String userId, String orderNo, java.util.List<Model.Guest> guests) {
            if (guests == null || guests.isEmpty()) throw new BizException(ErrorCode.RISK_REJECTED);
        }
    }

    public interface PaymentGateway {
        Map<String, Object> prepare(String orderNo);
        boolean verifySign(String rawBody, String sign, String secret);
    }

    public static class SimplePaymentGateway implements PaymentGateway {
        @Override public Map<String, Object> prepare(String orderNo) {
            Map<String, Object> m = new HashMap<>();
            m.put("channelCode", "CARD_3DS");
            m.put("token", "pay_tok_" + orderNo);
            return m;
        }

        /** 验签规则见 {@link com.workbuddy.inbound.common.PaySignature}：对除 sign 外字段排序后取 HMAC-SHA256。 */
        @Override public boolean verifySign(String rawBody, String sign, String secret) {
            return com.workbuddy.inbound.common.PaySignature.verify(rawBody, sign, secret);
        }
    }

    public interface RefundGateway {
        boolean request(String refundNo, long amountMinor, String currency);
    }

    public static class LoggingRefundGateway implements RefundGateway {
        private static final Logger log = LoggerFactory.getLogger(LoggingRefundGateway.class);
        @Override public boolean request(String refundNo, long amountMinor, String currency) {
            log.info("refund requested refundNo={} amount={} currency={}", refundNo, amountMinor, currency);
            return true;
        }
    }

    public interface PoliceRegistrationGateway {
        void register(Model.Order order, java.util.List<Model.Guest> guests);
    }

    public static class LoggingPoliceRegistrationGateway implements PoliceRegistrationGateway {
        private static final Logger log = LoggerFactory.getLogger(LoggingPoliceRegistrationGateway.class);
        @Override public void register(Model.Order order, java.util.List<Model.Guest> guests) {
            log.info("police registration queued orderNo={} guests={}", order.getOrderNo(), guests.size());
        }
    }
}
