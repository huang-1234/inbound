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

    // ---------- hotel detail / album（契约「酒店详情页」§4） ----------

    /**
     * 读取酒店详情页 8 大块。各 JSON 载荷列反序列化为 {@code Map}/{@code List} 原样透传；
     * 无该 hotelId 返回 {@code null}（由 service 转 {@code HOTEL_NOT_FOUND}）。
     */
    public Model.HotelDetail findHotelDetail(String hotelId) {
        List<Model.HotelDetail> rows = jdbc.query(
                "SELECT hotel_id, policy_info_json, description_info_json, image_pop_json, top_image_json, " +
                        "place_info_list_json, low_carbon_info_json, dsa_info_json, gray_hit_version " +
                        "FROM hotel_details WHERE hotel_id=?",
                (rs, n) -> {
                    Model.HotelDetail d = new Model.HotelDetail();
                    d.setHotelId(rs.getString("hotel_id"));
                    d.setPolicyInfo(readJsonMap(rs.getString("policy_info_json")));
                    d.setDescriptionInfo(readJsonMap(rs.getString("description_info_json")));
                    d.setImagePop(readJsonMap(rs.getString("image_pop_json")));
                    d.setTopImage(readJsonMap(rs.getString("top_image_json")));
                    d.setPlaceInfoList(readJsonList(rs.getString("place_info_list_json")));
                    d.setLowCarbonInfo(readJsonMap(rs.getString("low_carbon_info_json")));
                    d.setDsaInfo(readJsonMap(rs.getString("dsa_info_json")));
                    d.setGrayHitVersion(rs.getString("gray_hit_version"));
                    return d;
                }, hotelId);
        return rows.isEmpty() ? null : rows.get(0);
    }

    /**
     * 读取酒店相册分组（按 category_type 拆行）。按 sort_no 排序，保证响应顺序稳定。
     * 无该 hotelId 返回空列表（由 service 转 {@code HOTEL_NOT_FOUND}）。
     */
    public List<Model.HotelAlbum> findHotelAlbums(String hotelId) {
        return jdbc.query(
                "SELECT hotel_id, category_type, category_name, total, img_tab_list_json FROM hotel_albums " +
                        "WHERE hotel_id=? ORDER BY sort_no, category_type",
                (rs, n) -> {
                    Model.HotelAlbum a = new Model.HotelAlbum();
                    a.setHotelId(rs.getString("hotel_id"));
                    a.setCategoryType(rs.getInt("category_type"));
                    a.setCategoryName(rs.getString("category_name"));
                    Number total = (Number) rs.getObject("total");
                    a.setTotal(total == null ? null : total.intValue());
                    a.setImgTabList(readJsonList(rs.getString("img_tab_list_json")));
                    return a;
                }, hotelId);
    }

    /** JSON 字符串反序列化为 {@code Map}；null/空白返回 null（区别于空对象 {} 返回空 Map）。 */
    private Map<String, Object> readJsonMap(String json) {
        if (json == null || json.isBlank()) return null;
        try {
            return mapper.readValue(json, new com.fasterxml.jackson.core.type.TypeReference<Map<String, Object>>() {});
        } catch (JsonProcessingException e) {
            throw new BizException(ErrorCode.INTERNAL_ERROR);
        }
    }

    /** JSON 字符串反序列化为 {@code List<Map>}；null/空白返回 null。 */
    private List<Map<String, Object>> readJsonList(String json) {
        if (json == null || json.isBlank()) return null;
        try {
            return mapper.readValue(json, new com.fasterxml.jackson.core.type.TypeReference<List<Map<String, Object>>>() {});
        } catch (JsonProcessingException e) {
            throw new BizException(ErrorCode.INTERNAL_ERROR);
        }
    }

    /**
     * 列表页候选集：只返回涉外酒店（入境游场景的硬闸门，与询价阶段的 {@code HOTEL_NOT_ELIGIBLE} 判定一致）。
     *
     * <p>筛选、排序与「筛选项计数」都在 {@code HotelQueryService} 内存中完成，原因：
     * 候选集上限 100 条；而 facet 计数需要对每个选项反复过滤<b>排除自身维度后</b>的集合，
     * 若走 SQL 就要按选项数发 N 次查询，反而更慢。超过该量级时再改为 SQL 下推 + 单独 facet 接口。
     */
    public List<Model.HotelInfo> listEligibleHotels() {
        return jdbc.query(
                "SELECT * FROM hotels WHERE accepts_foreign_guest=1 ORDER BY hotel_id ASC LIMIT 100",
                (rs, n) -> mapHotel(rs));
    }

    /** 筛选框定义：分组与选项一次取全，按 sort_no 排序，由 service 组装成树。 */
    public List<Model.HotelFilterGroup> listFilterGroups() {
        return jdbc.query("SELECT * FROM hotel_filter_groups ORDER BY sort_no",
                (rs, n) -> {
                    Model.HotelFilterGroup g = new Model.HotelFilterGroup();
                    g.setGroupCode(rs.getString("group_code"));
                    g.setGroupName(rs.getString("group_name"));
                    g.setGroupNameEn(rs.getString("group_name_en"));
                    g.setFilterType(rs.getString("filter_type"));
                    g.setMultiSelect(rs.getInt("multi_select") == 1);
                    g.setSortNo(rs.getInt("sort_no"));
                    return g;
                });
    }

    public List<Model.HotelFilterOption> listFilterOptions() {
        return jdbc.query("SELECT * FROM hotel_filter_options ORDER BY group_code, sort_no",
                (rs, n) -> {
                    Model.HotelFilterOption o = new Model.HotelFilterOption();
                    o.setGroupCode(rs.getString("group_code"));
                    o.setOptionCode(rs.getString("option_code"));
                    o.setOptionName(rs.getString("option_name"));
                    o.setOptionNameEn(rs.getString("option_name_en"));
                    long min = rs.getLong("min_value");
                    o.setMinValue(rs.wasNull() ? null : min);
                    long max = rs.getLong("max_value");
                    o.setMaxValue(rs.wasNull() ? null : max);
                    o.setSortNo(rs.getInt("sort_no"));
                    return o;
                });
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

        // 列表页展示位：用 getObject 取 Number 再转，避免 (a) getInt 把 NULL 读成 0 造成「0 星级 / 0 分」假数据，
        // (b) TINYINT 在 MySQL 驱动下可能是 Byte、H2 下是 Integer，直接强转 Integer 会 ClassCastException
        Number star = (Number) rs.getObject("star");
        h.setStar(star == null ? null : star.intValue());
        h.setScore(rs.getBigDecimal("score"));
        h.setScoreLabel(rs.getString("score_label"));
        Number reviewCount = (Number) rs.getObject("review_count");
        h.setReviewCount(reviewCount == null ? null : reviewCount.intValue());
        h.setImageUrl(rs.getString("image_url"));
        h.setPositionDesc(rs.getString("position_desc"));
        Number deleteTotal = (Number) rs.getObject("delete_total_minor");
        h.setDeleteTotalMinor(deleteTotal == null ? null : deleteTotal.longValue());
        h.setCityCode(rs.getString("city_code"));
        h.setCityName(rs.getString("city_name"));
        h.setCityNameEn(rs.getString("city_name_en"));
        h.setZoneCode(rs.getString("zone_code"));
        h.setZoneName(rs.getString("zone_name"));
        // 原币溯源列（source_currency / source_nightly_minor）已由 V906 单币种改造删除，不再读取。
        return h;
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
                        "guest_count,total_minor,expire_at,hold_token,policy_id,policy_version,terms_version,created_at) " +
                        "VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                q.getQuoteId(), q.getUserId(), q.getHotelId(), q.getRoomTypeId(), q.getCheckInAt(), q.getCheckOutAt(),
                q.getGuestCount(), q.getTotalMinor(), q.getExpireAt(), q.getHoldToken(), q.getPolicyId(),
                q.getPolicyVersion(), q.getTermsVersion(), q.getCreatedAt());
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
            q.setTotalMinor(rs.getLong("total_minor"));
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
                        "check_in_at,check_out_at,hotel_tz,display_tz,display_lang,total_amount_minor," +
                        "terms_version,accepted_lang,cancel_policy_version,created_at,updated_at) " +
                        "VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                o.getOrderNo(), o.getUserId(), o.getHotelId(), o.getRoomTypeId(), o.getStatus(), o.getVersion(),
                o.getQuoteId(), o.getCheckInAt(), o.getCheckOutAt(), o.getHotelTz(), o.getDisplayTz(), o.getDisplayLang(),
                o.getTotalAmountMinor(), o.getTermsVersion(), o.getAcceptedLang(), o.getCancelPolicyVersion(),
                o.getCreatedAt(), o.getUpdatedAt());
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
        o.setTotalAmountMinor(rs.getLong("total_amount_minor"));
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

    /** 金额明细：只记 CNY 分，不存币种与汇率（本服务单币种）。 */
    public void insertAmount(long orderId, String itemType, long amount, String descCode) {
        jdbc.update("INSERT INTO order_amounts (order_id,item_type,amount_minor,description_code) VALUES (?,?,?,?)",
                orderId, itemType, amount, descCode);
    }

    public List<Map<String, Object>> findAmounts(long orderId) {
        // 只暴露契约 §2.4 定义的四个字段；币种恒为 CNY，不再从列里读（列已随迁移删除）。
        return jdbc.query("SELECT item_type, amount_minor, description_code FROM order_amounts " +
                "WHERE order_id=? ORDER BY id", (rs, n) -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("itemType", rs.getString("item_type"));
            row.put("amount", rs.getLong("amount_minor"));
            row.put("currency", "CNY");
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

    /** 支付留证：本服务单币种（CNY 分），不再落币种列。 */
    public void insertPayment(String payNo, String orderNo, long amount, long paidAt, String rawJson) {
        jdbc.update("INSERT INTO payments (pay_no,order_no,amount_minor,paid_at,raw_callback_json,created_at) VALUES (?,?,?,?,?,?)",
                payNo, orderNo, amount, paidAt, rawJson, System.currentTimeMillis());
    }

    public Map<String, Object> findPayment(String payNo) {
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT * FROM payments WHERE pay_no=?", payNo);
        return rows.isEmpty() ? null : rows.get(0);
    }

    public void insertRefund(Model.Refund r) {
        jdbc.update("INSERT INTO refunds (refund_no,order_id,user_id,status,version,penalty_minor,refund_cny_minor," +
                        "cancel_reason_code,requested_at,updated_at) " +
                        "VALUES (?,?,?,?,?,?,?,?,?,?)",
                r.getRefundNo(), r.getOrderId(), r.getUserId(), r.getStatus(), r.getVersion(), r.getPenaltyMinor(),
                r.getRefundCnyMinor(), r.getCancelReasonCode(), r.getRequestedAt(), r.getUpdatedAt());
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
