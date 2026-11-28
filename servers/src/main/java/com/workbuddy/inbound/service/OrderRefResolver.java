package com.workbuddy.inbound.service;

import com.workbuddy.inbound.common.Common.BizException;
import com.workbuddy.inbound.common.Common.ErrorCode;
import com.workbuddy.inbound.domain.Model;
import com.workbuddy.inbound.repository.TradeRepository;
import org.springframework.stereotype.Component;

import java.util.Locale;

/**
 * 把路径里的「订单引用」解析成内部主键 id（契约 §5.3）。
 *
 * <p>路径参数一律按 <b>字符串</b> 处理，不做「像不像数字」的格式判定：
 * <ul>
 *   <li>1–19 位纯数字且能装进 {@code long} → 直接当主键；</li>
 *   <li>其余任何值 → 按订单号 {@code order_no} 精确匹配（大小写不敏感）；</li>
 *   <li>两种都没命中 → {@code 404 ORDER_NOT_FOUND}，与传一个不存在的主键同一语义。</li>
 * </ul>
 *
 * <p>因此 {@code abc}、去掉前缀的 20 位数字段、随便一个乱码，都只是"找不到这一单"，
 * 不再报 {@code INVALID_PARAM}。400 只保留给超长入参（长度上限，见 NFR §2.7）。
 *
 * <p>这里只做「定位」，命中后仍交给 {@code findOrderByIdAndUser} 判定存在性与归属，
 * 因此订单号路径同样能返回 404 / 403，不会绕过权限。
 */
@Component
public class OrderRefResolver {
    /** 路径参数总长上限（NFR §2.7 的量级约束，避免超长串进 SQL）。 */
    private static final int MAX_REF_LENGTH = 64;

    private final TradeRepository repo;

    public OrderRefResolver(TradeRepository repo) { this.repo = repo; }

    public long resolve(String ref) {
        String raw = ref == null ? "" : ref.trim();
        if (raw.isEmpty() || raw.length() > MAX_REF_LENGTH) {
            throw BizException.of(ErrorCode.INVALID_PARAM, "field", "orderId");
        }
        long id = asId(raw);
        if (id > 0) return id;
        Model.Order order = repo.findOrderByNo(raw.toUpperCase(Locale.ROOT));
        if (order == null) throw new BizException(ErrorCode.ORDER_NOT_FOUND);
        return order.getId();
    }

    /** 只有「纯数字且能装进 long」才当主键；20 位订单号数字段、溢出值都返回 0 交给订单号匹配。 */
    private static long asId(String raw) {
        if (raw.length() > 19 || !raw.matches("\\d+")) return 0L;
        try {
            return Long.parseLong(raw);
        } catch (NumberFormatException e) {
            return 0L;
        }
    }
}
