package com.workbuddy.inbound.service;

import com.workbuddy.inbound.common.Common.BizException;
import com.workbuddy.inbound.common.Common.ErrorCode;
import com.workbuddy.inbound.common.Common.RequestContext;
import com.workbuddy.inbound.domain.Model;
import com.workbuddy.inbound.domain.OrderStatus;
import com.workbuddy.inbound.repository.TradeRepository;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 当前用户的订单列表（契约 §5.9）。只读，不改状态、不占库存、不发消息。
 * 用户身份只从请求上下文取，绝不信任客户端传 userId。
 */
@Service
public class OrderQueryService {
    static final int DEFAULT_LIMIT = 20;
    static final int MAX_LIMIT = 100;

    private final TradeRepository repo;

    public OrderQueryService(TradeRepository repo) { this.repo = repo; }

    public Map<String, Object> list(String cursor, Integer limit, String status) {
        int size = limit == null ? DEFAULT_LIMIT : limit;
        if (size < 1 || size > MAX_LIMIT) {
            throw BizException.of(ErrorCode.INVALID_PARAM, "field", "limit");
        }
        Long beforeId = decodeCursor(cursor);
        String normalizedStatus = normalizeStatus(status);

        // 多取一条只为判断 hasMore，不返回给前端
        List<Model.Order> rows = repo.findOrdersByUser(
                RequestContext.get().getUserId(), beforeId, size + 1, normalizedStatus);
        boolean hasMore = rows.size() > size;
        if (hasMore) rows = new ArrayList<>(rows.subList(0, size));

        Set<String> hotelIds = new LinkedHashSet<>();
        for (Model.Order o : rows) hotelIds.add(o.getHotelId());
        Map<String, Model.HotelInfo> hotels = repo.findHotelsByIds(hotelIds);

        List<Map<String, Object>> items = new ArrayList<>();
        for (Model.Order o : rows) {
            items.add(summary(o, hotels.get(o.getHotelId())));
        }

        Map<String, Object> data = new HashMap<>();
        data.put("orders", items);
        data.put("nextCursor", hasMore && !rows.isEmpty() ? encodeCursor(rows.get(rows.size() - 1).getId()) : null);
        data.put("hasMore", hasMore);
        data.put("serverTime", System.currentTimeMillis());
        return data;
    }

    private Map<String, Object> summary(Model.Order o, Model.HotelInfo hotel) {
        Map<String, Object> item = new HashMap<>();
        item.put("orderId", String.valueOf(o.getId()));
        item.put("orderNo", o.getOrderNo());
        item.put("orderStatus", o.getStatus());

        Map<String, Object> h = new HashMap<>();
        h.put("hotelId", o.getHotelId());
        // 主档暂缺时字段显式为 null，前端按三态隐藏酒店名，不让整页失败
        h.put("nameOriginal", hotel == null ? null : hotel.getNameOriginal());
        h.put("nameEn", hotel == null ? null : hotel.getNameEn());
        item.put("hotel", h);

        Map<String, Object> stay = new HashMap<>();
        stay.put("checkInAt", o.getCheckInAt());
        stay.put("checkOutAt", o.getCheckOutAt());
        stay.put("hotelTz", o.getHotelTz());
        item.put("stay", stay);

        item.put("total", new Model.MoneyAmount(o.getTotalAmountMinor(), o.getTotalCurrency()));
        Model.MoneyAmount display = new Model.MoneyAmount(o.getPayAmountMinor(), o.getDisplayCurrency());
        display.setFxRateId(o.getFxRateId());
        display.setRate(o.getFxRate());
        display.setLockedAt(o.getFxLockedAt());
        item.put("display", display);

        item.put("createdAt", o.getCreatedAt());
        item.put("updatedAt", o.getUpdatedAt());
        item.put("version", o.getVersion());
        return item;
    }

    private static Long decodeCursor(String cursor) {
        if (cursor == null || cursor.isBlank()) return null;
        if (cursor.length() > 64) throw BizException.of(ErrorCode.INVALID_PARAM, "field", "cursor");
        try {
            byte[] bytes = Base64.getUrlDecoder().decode(cursor);
            String raw = new String(bytes, StandardCharsets.UTF_8);
            long id = Long.parseLong(raw);
            if (id < 1) throw new NumberFormatException();
            return id;
        } catch (RuntimeException e) {
            throw BizException.of(ErrorCode.INVALID_PARAM, "field", "cursor");
        }
    }

    private static String encodeCursor(long id) {
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString(Long.toString(id).getBytes(StandardCharsets.UTF_8));
    }

    private static String normalizeStatus(String status) {
        if (status == null || status.isBlank()) return null;
        try {
            return OrderStatus.valueOf(status.trim().toUpperCase(Locale.ROOT)).name();
        } catch (IllegalArgumentException e) {
            throw BizException.of(ErrorCode.INVALID_PARAM, "field", "status");
        }
    }
}
