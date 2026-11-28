package com.workbuddy.inbound.repository;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.workbuddy.inbound.common.Common;
import com.workbuddy.inbound.common.Common.BizException;
import com.workbuddy.inbound.common.Common.ErrorCode;
import com.workbuddy.inbound.domain.Model;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Repository
public class TradeRepository {
    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    public TradeRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    private String json(Object o) {
        try { return mapper.writeValueAsString(o); }
        catch (JsonProcessingException e) { throw new BizException(ErrorCode.INTERNAL_ERROR); }
    }

    // ---------- supply / fx / policy / terms ----------

    public Model.HotelInfo findHotel(String hotelId) {
        List<Model.HotelInfo> rows = jdbc.query(
                "SELECT * FROM hotels WHERE hotel_id=?",
                (rs, n) -> mapHotel(rs), hotelId);
        return rows.isEmpty() ? null : rows.get(0);
    }

    private Model.HotelInfo mapHotel(ResultSet rs) throws SQLException {
        Model.HotelInfo h = new Model.HotelInfo();
        h.setHotelId(rs.getString("hotel_id"));
        h.setNameOriginal(rs.getString("name_original"));
        h.setAddressOriginal(rs.getString("address_original"));
        h.setNameEn(rs.getString("name_en"));
        h.setPhoneIntl(rs.getString("phone_intl"));
        h.setTimezone(rs.getString("timezone"));
        h.setAcceptsForeignGuest(rs.getInt("accepts_foreign_guest") == 1);
        String types = rs.getString("allowed_doc_types");
        h.setAllowedDocTypes(types == null || types.isBlank()
                ? new ArrayList<>() : Arrays.asList(types.split(",")));
        h.setNightlyMinor(rs.getLong("nightly_minor"));
        h.setTaxPerNightMinor(rs.getLong("tax_per_night_minor"));
        return h;
    }

    public Model.FxRate findActiveFxRate(String base, String quote, long now) {
        List<Model.FxRate> rows = jdbc.query(
                "SELECT * FROM fx_rates WHERE base_currency=? AND quote_currency=? AND valid_until>? ORDER BY locked_at DESC LIMIT 1",
                (rs, n) -> {
                    Model.FxRate r = new Model.FxRate();
                    r.setRateId(rs.getString("rate_id"));
                    r.setBase(rs.getString("base_currency"));
                    r.setQuote(rs.getString("quote_currency"));
                    r.setRate(rs.getBigDecimal("rate"));
                    r.setLockedAt(rs.getLong("locked_at"));
                    r.setValidUntil(rs.getLong("valid_until"));
                    return r;
                }, base, quote, now);
        return rows.isEmpty() ? null : rows.get(0);
    }

    public Model.CancelPolicy findPolicy(String policyId, int version) {
        List<Model.CancelPolicy> rows = jdbc.query(
                "SELECT * FROM cancel_policies WHERE policy_id=? AND version=?",
                (rs, n) -> {
                    Model.CancelPolicy p = new Model.CancelPolicy();
                    p.setPolicyId(rs.getString("policy_id"));
                    p.setVersion(rs.getInt("version"));
                    p.setRules(new ArrayList<>());
                    p.setDeadlineRule(rs.getString("deadline_rule"));
                    p.setTimezone(rs.getString("timezone"));
                    return p;
                }, policyId, version);
        if (rows.isEmpty()) return null;
        Model.CancelPolicy p = rows.get(0);
        String rulesJson = jdbc.queryForObject(
                "SELECT rules_json FROM cancel_policies WHERE policy_id=? AND version=?",
                String.class, policyId, version);
        // Engine parses rules; keep raw JSON in deadlineRule temporarily is not acceptable.
        // Store raw JSON in a synthetic field via a dedicated holder instead.
        p.setRulesJson(rulesJson);
        return p;
    }

    public String findActiveTermsVersion(String scene, String lang) {
        List<String> rows = jdbc.query(
                "SELECT version FROM terms_versions WHERE scene=? AND lang=? AND status='ACTIVE' ORDER BY effective_at DESC LIMIT 1",
                (rs, n) -> rs.getString("version"), scene, lang);
        return rows.isEmpty() ? null : rows.get(0);
    }

    /** 手工装配字段名，避免不同数据库对未加引号别名的大小写折叠（H2 会产出 effectiveat）。 */
    public Map<String, Object> findTermsMeta(String scene, String lang) {
        List<Map<String, Object>> rows = jdbc.query(
                "SELECT version, effective_at, approved_by FROM terms_versions " +
                        "WHERE scene=? AND lang=? AND status='ACTIVE' ORDER BY effective_at DESC LIMIT 1",
                (rs, n) -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("version", rs.getString("version"));
                    row.put("effectiveAt", rs.getLong("effective_at"));
                    row.put("approvedBy", rs.getString("approved_by"));
                    return row;
                }, scene, lang);
        return rows.isEmpty() ? null : rows.get(0);
    }

    public List<Map<String, Object>> findTermSections(String version, String lang) {
        return jdbc.query(
                "SELECT section_code, content FROM terms_sections WHERE version=? AND lang=? ORDER BY section_code",
                (rs, n) -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("sectionCode", rs.getString("section_code"));
                    row.put("content", rs.getString("content"));
                    return row;
                }, version, lang);
    }

    // ---------- quotes ----------

    public void insertQuote(Model.Quote q) {
        jdbc.update("INSERT INTO quotes (quote_id,user_id,hotel_id,room_type_id,check_in_at,check_out_at," +
                        "guest_count,display_currency,total_minor,currency,rate_id,rate,locked_at,expire_at," +
                        "hold_token,policy_id,policy_version,terms_version,created_at) " +
                        "VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                q.getQuoteId(), q.getUserId(), q.getHotelId(), q.getRoomTypeId(), q.getCheckInAt(), q.getCheckOutAt(),
                q.getGuestCount(), q.getDisplayCurrency(), q.getTotalMinor(), q.getCurrency(), q.getRateId(),
                q.getRate(), q.getLockedAt(), q.getExpireAt(), q.getHoldToken(), q.getPolicyId(), q.getPolicyVersion(),
                q.getTermsVersion(), q.getCreatedAt());
    }

    public Model.Quote findQuote(String quoteId) {
        List<Model.Quote> rows = jdbc.query("SELECT * FROM quotes WHERE quote_id=?", (rs, n) -> {
            Model.Quote q = new Model.Quote();
            q.setQuoteId(rs.getString("quote_id"));
            q.setUserId(rs.getLong("user_id"));
            q.setHotelId(rs.getString("hotel_id"));
            q.setRoomTypeId(rs.getString("room_type_id"));
            q.setCheckInAt(rs.getLong("check_in_at"));
            q.setCheckOutAt(rs.getLong("check_out_at"));
            q.setGuestCount(rs.getInt("guest_count"));
            q.setDisplayCurrency(rs.getString("display_currency"));
            q.setTotalMinor(rs.getLong("total_minor"));
            q.setCurrency(rs.getString("currency"));
            q.setRateId(rs.getString("rate_id"));
            q.setRate(rs.getBigDecimal("rate"));
            q.setLockedAt(rs.getLong("locked_at"));
            q.setExpireAt(rs.getLong("expire_at"));
            q.setHoldToken(rs.getString("hold_token"));
            q.setPolicyId(rs.getString("policy_id"));
            q.setPolicyVersion(rs.getInt("policy_version"));
            q.setTermsVersion(rs.getString("terms_version"));
            q.setCreatedAt(rs.getLong("created_at"));
            return q;
        }, quoteId);
        return rows.isEmpty() ? null : rows.get(0);
    }

    // ---------- orders ----------

    public void insertOrder(Model.Order o) {
        jdbc.update("INSERT INTO orders (order_no,user_id,hotel_id,room_type_id,status,version,quote_id," +
                        "check_in_at,check_out_at,hotel_tz,display_tz,display_lang,display_currency,pay_currency," +
                        "total_amount_minor,total_currency,pay_amount_minor,fx_rate_id,fx_rate,fx_locked_at," +
                        "terms_version,accepted_lang,cancel_policy_version,created_at,updated_at) " +
                        "VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                o.getOrderNo(), o.getUserId(), o.getHotelId(), o.getRoomTypeId(), o.getStatus(), o.getVersion(),
                o.getQuoteId(), o.getCheckInAt(), o.getCheckOutAt(), o.getHotelTz(), o.getDisplayTz(), o.getDisplayLang(),
                o.getDisplayCurrency(), o.getPayCurrency(), o.getTotalAmountMinor(), o.getTotalCurrency(),
                o.getPayAmountMinor(), o.getFxRateId(), o.getFxRate(), o.getFxLockedAt(), o.getTermsVersion(),
                o.getAcceptedLang(), o.getCancelPolicyVersion(), o.getCreatedAt(), o.getUpdatedAt());
        Long id = jdbc.queryForObject("SELECT id FROM orders WHERE order_no=?", Long.class, o.getOrderNo());
        o.setId(id == null ? 0L : id);
    }

    public Model.Order findOrderById(long orderId) {
        List<Model.Order> rows = jdbc.query("SELECT * FROM orders WHERE id=?", (rs, n) -> mapOrder(rs), orderId);
        return rows.isEmpty() ? null : rows.get(0);
    }

    public Model.Order findOrderByIdAndUser(long orderId, long userId) {
        Model.Order order = findOrderById(orderId);
        if (order == null) throw new BizException(ErrorCode.ORDER_NOT_FOUND);
        if (order.getUserId() != userId) throw new BizException(ErrorCode.FORBIDDEN);
        return order;
    }

    public Model.Order findOrderByNo(String orderNo) {
        List<Model.Order> rows = jdbc.query("SELECT * FROM orders WHERE order_no=?", (rs, n) -> mapOrder(rs), orderNo);
        return rows.isEmpty() ? null : rows.get(0);
    }

    /**
     * 当前用户的订单列表：游标 = 上一页最后一单的内部 id，按 id 倒序 keyset 分页。
     * limit 由调用方校验（1–100），这里传 limit+1 用于判断是否还有下一页。
     */
    public List<Model.Order> findOrdersByUser(long userId, Long beforeId, int limit, String status) {
        StringBuilder sql = new StringBuilder("SELECT * FROM orders WHERE user_id=?");
        List<Object> args = new ArrayList<>();
        args.add(userId);
        if (beforeId != null) {
            sql.append(" AND id<?");
            args.add(beforeId);
        }
        if (status != null) {
            sql.append(" AND status=?");
            args.add(status);
        }
        sql.append(" ORDER BY id DESC LIMIT ?");
        args.add(limit);
        return jdbc.query(sql.toString(), (rs, n) -> mapOrder(rs), args.toArray());
    }

    /** 列表页批量取酒店主档，避免逐单查库（N+1）。ids 来自库内记录，只拼占位符。 */
    public Map<String, Model.HotelInfo> findHotelsByIds(java.util.Collection<String> ids) {
        if (ids.isEmpty()) return new HashMap<>();
        String placeholders = String.join(",", java.util.Collections.nCopies(ids.size(), "?"));
        List<Model.HotelInfo> rows = jdbc.query(
                "SELECT * FROM hotels WHERE hotel_id IN (" + placeholders + ")",
                (rs, n) -> mapHotel(rs), ids.toArray());
        Map<String, Model.HotelInfo> result = new HashMap<>();
        for (Model.HotelInfo h : rows) result.put(h.getHotelId(), h);
        return result;
    }

    private Model.Order mapOrder(ResultSet rs) throws SQLException {
        Model.Order o = new Model.Order();
        o.setId(rs.getLong("id"));
        o.setOrderNo(rs.getString("order_no"));
        o.setUserId(rs.getLong("user_id"));
        o.setHotelId(rs.getString("hotel_id"));
        o.setRoomTypeId(rs.getString("room_type_id"));
        o.setStatus(rs.getString("status"));
        o.setVersion(rs.getInt("version"));
        o.setQuoteId(rs.getString("quote_id"));
        o.setCheckInAt(rs.getLong("check_in_at"));
        o.setCheckOutAt(rs.getLong("check_out_at"));
        o.setHotelTz(rs.getString("hotel_tz"));
        o.setDisplayTz(rs.getString("display_tz"));
        o.setDisplayLang(rs.getString("display_lang"));
        o.setDisplayCurrency(rs.getString("display_currency"));
        o.setPayCurrency(rs.getString("pay_currency"));
        o.setTotalAmountMinor(rs.getLong("total_amount_minor"));
        o.setTotalCurrency(rs.getString("total_currency"));
        o.setPayAmountMinor(rs.getLong("pay_amount_minor"));
        o.setFxRateId(rs.getString("fx_rate_id"));
        o.setFxRate(rs.getBigDecimal("fx_rate"));
        o.setFxLockedAt(rs.getLong("fx_locked_at"));
        o.setTermsVersion(rs.getString("terms_version"));
        o.setAcceptedLang(rs.getString("accepted_lang"));
        o.setCancelPolicyVersion(rs.getInt("cancel_policy_version"));
        long paid = rs.getLong("paid_at");
        o.setPaidAt(rs.wasNull() ? null : paid);
        o.setCreatedAt(rs.getLong("created_at"));
        o.setUpdatedAt(rs.getLong("updated_at"));
        return o;
    }

    public int casOrderStatus(long orderId, String fromStatus, int fromVersion, String toStatus, long at) {
        return jdbc.update("UPDATE orders SET status=?, version=version+1, updated_at=? " +
                        "WHERE id=? AND status=? AND version=?",
                toStatus, at, orderId, fromStatus, fromVersion);
    }

    public int casOrderPaid(long orderId, int fromVersion, long paidAt) {
        return jdbc.update("UPDATE orders SET status='PAID', version=version+1, paid_at=?, updated_at=? " +
                        "WHERE id=? AND status='PENDING_PAY' AND version=?",
                paidAt, paidAt, orderId, fromVersion);
    }

    public void markConfirmed(long orderId, long at) {
        jdbc.update("UPDATE orders SET status='CONFIRMED', version=version+1, updated_at=? WHERE id=? AND status='PAID'", at, orderId);
    }

    public int closeExpiredOrders(long before) {
        return jdbc.update("UPDATE orders SET status='CLOSED', version=version+1, updated_at=? " +
                        "WHERE status='PENDING_PAY' AND created_at<?",
                System.currentTimeMillis(), before);
    }

    // ---------- guests / amounts / snapshots / events ----------

    public void insertGuest(long orderId, Model.Guest g, byte[] docNoEnc) {
        jdbc.update("INSERT INTO order_guests (order_id,given_name,surname,doc_type,doc_no_enc,doc_no_hash,doc_no_mask," +
                        "nationality,issuing_country,doc_expire_at,is_primary) VALUES (?,?,?,?,?,?,?,?,?,?,?)",
                orderId, g.getGivenName(), g.getSurname(), g.getDocType(), docNoEnc, g.getDocNoHash(),
                g.getDocNoMask(), g.getNationality(), g.getIssuingCountry(), g.getDocExpireAt(), g.isPrimary() ? 1 : 0);
    }

    public List<Model.Guest> findGuests(long orderId) {
        return jdbc.query("SELECT * FROM order_guests WHERE order_id=?", (rs, n) -> {
            Model.Guest g = new Model.Guest();
            g.setGivenName(rs.getString("given_name"));
            g.setSurname(rs.getString("surname"));
            g.setDocType(rs.getString("doc_type"));
            g.setDocNoMask(rs.getString("doc_no_mask"));
            g.setNationality(rs.getString("nationality"));
            g.setIssuingCountry(rs.getString("issuing_country"));
            g.setDocExpireAt(rs.getLong("doc_expire_at"));
            g.setPrimary(rs.getInt("is_primary") == 1);
            return g;
        }, orderId);
    }

    public void insertAmount(long orderId, String itemType, long amount, String currency, String rateId, String descCode) {
        jdbc.update("INSERT INTO order_amounts (order_id,item_type,amount_minor,currency,fx_rate_id,description_code) VALUES (?,?,?,?,?,?)",
                orderId, itemType, amount, currency, rateId, descCode);
    }

    public List<Map<String, Object>> findAmounts(long orderId) {
        // 只暴露契约 §2.4 定义的四个字段，汇率信息由 amounts.display 承载；字段名手工装配防大小写折叠。
        return jdbc.query("SELECT item_type, amount_minor, currency, description_code FROM order_amounts " +
                "WHERE order_id=? ORDER BY id", (rs, n) -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("itemType", rs.getString("item_type"));
            row.put("amount", rs.getLong("amount_minor"));
            row.put("currency", rs.getString("currency"));
            row.put("descriptionCode", rs.getString("description_code"));
            return row;
        }, orderId);
    }

    public void insertSnapshot(long orderId, String type, Object payload, String lang, String termsVersion, long at) {
        jdbc.update("INSERT INTO order_snapshots (order_id,snapshot_type,payload_json,lang,terms_version,created_at) VALUES (?,?,?,?,?,?)",
                orderId, type, json(payload), lang, termsVersion, at);
    }

    public void insertOrderEvent(long orderId, String code, long at) {
        jdbc.update("INSERT INTO order_events (order_id,event_code,params_json,at) VALUES (?,?,?,?)", orderId, code, "{}", at);
    }

    public List<Model.TimelineEvent> findOrderEvents(long orderId) {
        return jdbc.query("SELECT event_code,at,params_json FROM order_events WHERE order_id=? ORDER BY at,id", (rs, n) -> {
            Model.TimelineEvent e = new Model.TimelineEvent(rs.getString("event_code"), rs.getLong("at"));
            e.setParams(new HashMap<>());
            return e;
        }, orderId);
    }

    // ---------- idempotency ----------

    public Map<String, Object> findIdem(String scope, long userId, String key) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT idempotency_key,scope,request_hash,response_json,status,created_at FROM idempotency_keys WHERE scope=? AND user_id=? AND idempotency_key=?",
                scope, userId, key);
        return rows.isEmpty() ? null : rows.get(0);
    }

    public void insertIdem(String scope, long userId, String key, String hash, long now, long expiresAt) {
        jdbc.update("INSERT INTO idempotency_keys (idempotency_key,user_id,scope,request_hash,response_json,status,created_at,expires_at) VALUES (?,?,?,?,?,?,?,?)",
                key, userId, scope, hash, null, "PROCESSING", now, expiresAt);
    }

    public void finishIdem(String scope, long userId, String key, String responseJson) {
        jdbc.update("UPDATE idempotency_keys SET response_json=?,status='DONE' WHERE scope=? AND user_id=? AND idempotency_key=?",
                responseJson, scope, userId, key);
    }

    public void failIdem(String scope, long userId, String key) {
        jdbc.update("UPDATE idempotency_keys SET status='FAILED' WHERE scope=? AND user_id=? AND idempotency_key=?", scope, userId, key);
    }

    public List<Map<String, Object>> findStaleProcessing(long before) {
        return jdbc.queryForList("SELECT scope,user_id,idempotency_key FROM idempotency_keys WHERE status='PROCESSING' AND created_at<?", before);
    }

    // ---------- payments / refunds / outbox ----------

    public void insertPayment(String payNo, String orderNo, long amount, String currency, long paidAt, String rawJson) {
        jdbc.update("INSERT INTO payments (pay_no,order_no,amount_minor,currency,paid_at,raw_callback_json,created_at) VALUES (?,?,?,?,?,?,?)",
                payNo, orderNo, amount, currency, paidAt, rawJson, System.currentTimeMillis());
    }

    public Map<String, Object> findPayment(String payNo) {
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT * FROM payments WHERE pay_no=?", payNo);
        return rows.isEmpty() ? null : rows.get(0);
    }

    public void insertRefund(Model.Refund r) {
        jdbc.update("INSERT INTO refunds (refund_no,order_id,user_id,status,version,penalty_minor,refund_cny_minor," +
                        "refund_display_minor,display_currency,pay_amount_minor,pay_currency,fx_rate_id,fx_mode," +
                        "cancel_reason_code,requested_at,updated_at) " +
                        "VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                r.getRefundNo(), r.getOrderId(), r.getUserId(), r.getStatus(), r.getVersion(), r.getPenaltyMinor(),
                r.getRefundCnyMinor(), r.getRefundDisplayMinor(), r.getDisplayCurrency(), r.getPayAmountMinor(),
                r.getPayCurrency(), r.getFxRateId(), r.getFxMode(), r.getCancelReasonCode(), r.getRequestedAt(),
                r.getUpdatedAt());
        Long id = jdbc.queryForObject("SELECT id FROM refunds WHERE refund_no=?", Long.class, r.getRefundNo());
        r.setId(id == null ? 0L : id);
    }

    public Model.Refund findRefundByIdAndUser(long refundId, long userId) {
        Model.Refund refund = findRefundById(refundId);
        if (refund == null) throw new BizException(ErrorCode.ORDER_NOT_FOUND);
        if (refund.getUserId() != userId) throw new BizException(ErrorCode.FORBIDDEN);
        return refund;
    }

    public Model.Refund findRefundById(long refundId) {
        List<Model.Refund> rows = jdbc.query("SELECT * FROM refunds WHERE id=?", (rs, n) -> mapRefund(rs), refundId);
        return rows.isEmpty() ? null : rows.get(0);
    }

    public Model.Refund findRefundByOrder(long orderId) {
        List<Model.Refund> rows = jdbc.query("SELECT * FROM refunds WHERE order_id=? ORDER BY id DESC LIMIT 1", (rs, n) -> mapRefund(rs), orderId);
        return rows.isEmpty() ? null : rows.get(0);
    }

    /** 指标用：退款单按状态计数（方案 §10 refund_backlog）。 */
    public long countRefundByStatus(String status) {
        Long n = jdbc.queryForObject("SELECT COUNT(*) FROM refunds WHERE status=?", Long.class, status);
        return n == null ? 0L : n;
    }

    /** 指标用：outbox 未投递数（方案 §10 outbox_pending_count）。 */
    public long countPendingOutbox() {
        Long n = jdbc.queryForObject("SELECT COUNT(*) FROM outbox_events WHERE status='PENDING'", Long.class);
        return n == null ? 0L : n;
    }

    private Model.Refund mapRefund(ResultSet rs) throws SQLException {
        Model.Refund r = new Model.Refund();
        r.setId(rs.getLong("id"));
        r.setRefundNo(rs.getString("refund_no"));
        r.setOrderId(rs.getLong("order_id"));
        r.setUserId(rs.getLong("user_id"));
        r.setStatus(rs.getString("status"));
        r.setVersion(rs.getInt("version"));
        r.setPenaltyMinor(rs.getLong("penalty_minor"));
        r.setRefundCnyMinor(rs.getLong("refund_cny_minor"));
        r.setRefundDisplayMinor(rs.getLong("refund_display_minor"));
        r.setDisplayCurrency(rs.getString("display_currency"));
        r.setPayAmountMinor(rs.getLong("pay_amount_minor"));
        r.setPayCurrency(rs.getString("pay_currency"));
        r.setFxRateId(rs.getString("fx_rate_id"));
        r.setFxMode(rs.getString("fx_mode"));
        r.setCancelReasonCode(rs.getString("cancel_reason_code"));
        r.setRequestedAt(rs.getLong("requested_at"));
        r.setUpdatedAt(rs.getLong("updated_at"));
        return r;
    }

    public int casRefundStatus(long refundId, String from, int fromVersion, String to, long at) {
        return jdbc.update("UPDATE refunds SET status=?, version=version+1, updated_at=? WHERE id=? AND status=? AND version=?",
                to, at, refundId, from, fromVersion);
    }

    public void updateRefundStatus(long refundId, String to, long at) {
        jdbc.update("UPDATE refunds SET status=?, version=version+1, updated_at=? WHERE id=?", to, at, refundId);
    }

    public void insertRefundEvent(long refundId, String code, long at) {
        jdbc.update("INSERT INTO refund_events (refund_id,event_code,params_json,at) VALUES (?,?,?,?)", refundId, code, "{}", at);
    }

    public List<Model.TimelineEvent> findRefundEvents(long refundId) {
        return jdbc.query("SELECT event_code,at FROM refund_events WHERE refund_id=? ORDER BY at,id", (rs, n) -> {
            Model.TimelineEvent e = new Model.TimelineEvent(rs.getString("event_code"), rs.getLong("at"));
            e.setParams(new HashMap<>());
            return e;
        }, refundId);
    }

    public void insertOutbox(String aggregateType, String aggregateId, String eventType, Object payload, long at) {
        jdbc.update("INSERT INTO outbox_events (aggregate_type,aggregate_id,event_type,payload_json,status,attempts,created_at) VALUES (?,?,?,?,?,?,?)",
                aggregateType, aggregateId, eventType, json(payload), "PENDING", 0, at);
    }

    public List<Map<String, Object>> findPendingOutbox(int limit) {
        return jdbc.queryForList("SELECT id,aggregate_type,aggregate_id,event_type,payload_json,attempts FROM outbox_events WHERE status='PENDING' ORDER BY id LIMIT ?", limit);
    }

    public void markOutboxSent(long id, long at) {
        jdbc.update("UPDATE outbox_events SET status='SENT', sent_at=? WHERE id=?", at, id);
    }

    public void bumpOutboxAttempt(long id) {
        jdbc.update("UPDATE outbox_events SET attempts=attempts+1 WHERE id=?", id);
    }

    public void markOutboxDead(long id) {
        jdbc.update("UPDATE outbox_events SET status='DEAD' WHERE id=?", id);
    }
}
