package com.workbuddy.inbound.service;

import com.workbuddy.inbound.common.Common.BizException;
import com.workbuddy.inbound.common.Common.ErrorCode;
import com.workbuddy.inbound.domain.Model;
import com.workbuddy.inbound.repository.TradeRepository;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;

/**
 * 酒店列表查询：展示聚合 + 筛选，不做库存/价格裁决。
 *
 * <p>三条口径：
 * <ol>
 *   <li><b>总价由服务端算</b>：{@code (房费 + 税) × 晚数}，前端只展示，不自行乘算或换汇；</li>
 *   <li><b>筛选项与阈值同源</b>：选项文案和 {@code [min,max)} 都来自 {@code hotel_filter_options}，
 *       前端只传 {@code option_code}，不能自定义区间，避免两端阈值漂移；</li>
 *   <li><b>计数口径是 facet</b>：每个选项显示的数量 = 「应用了其他维度筛选、但不含本维度」时的命中数，
 *       也就是用户点下去会看到多少家，而不是全量里的静态分布。</li>
 * </ol>
 */
@Service
public class HotelQueryService {
    private static final String CURRENCY = "CNY";
    /** 供应侧暂未提供房型清单，先给固定占位；接入 room_types 后改为返回首个可售房型。 */
    private static final String DEFAULT_ROOM_TYPE = "STANDARD";
    private static final long MAX_NIGHTS = 30;
    private static final int MAX_KEYWORD_LEN = 64;
    /** 排序白名单，与前端 SORTS 一一对应；不在白名单内的值一律 400，不静默回落。 */
    private static final Set<String> SORTS = Set.of("recommended", "priceAsc", "priceDesc", "scoreDesc");
    /** 分页默认页大小：与前端列表页首屏 10 条对齐。 */
    private static final int DEFAULT_LIMIT = 10;
    /** 单页上限，防止一次拉爆响应体。 */
    private static final int MAX_LIMIT = 50;

    private final TradeRepository repo;

    public HotelQueryService(TradeRepository repo) { this.repo = repo; }

    /**
     * 列表查询。
     *
     * @param zones     商圈短码多选，空表示不限
     * @param stars     星级多选，空表示不限
     * @param priceCode 价格区间选项码（如 {@code PRICE_500_1000}），{@code null} 表示不限
     * @param scoreCode 评分区间选项码（如 {@code SCORE_GE95}），{@code null} 表示不限
     * @param keyword   关键字，匹配中英文名与商圈名
     * @param sort      {@code recommended} / {@code priceAsc} / {@code priceDesc} / {@code scoreDesc}
     * @param offset    跳过的条数，{@code null} 或 0 表示从头开始
     * @param limit     本页条数，{@code null} 表示用默认页大小
     */
    public Map<String, Object> list(Long checkInAt, Long checkOutAt,
                                    List<String> zones, List<Integer> stars,
                                    String priceCode, String scoreCode,
                                    String keyword, String sort,
                                    Integer offset, Integer limit) {
        long nights = nights(checkInAt, checkOutAt);

        int pageSize = limit == null ? DEFAULT_LIMIT : limit;
        if (pageSize < 1 || pageSize > MAX_LIMIT) {
            throw BizException.of(ErrorCode.INVALID_PARAM, "field", "limit");
        }
        int skip = offset == null ? 0 : offset;
        if (skip < 0) {
            throw BizException.of(ErrorCode.INVALID_PARAM, "field", "offset");
        }

        List<Model.HotelInfo> all = repo.listEligibleHotels();
        List<Model.HotelFilterGroup> groups = repo.listFilterGroups();
        List<Model.HotelFilterOption> options = repo.listFilterOptions();

        // 1) 归一化入参：去空、去重、保序，便于回显「已选」状态
        Set<String> zoneSel = new LinkedHashSet<>();
        if (zones != null) {
            zones.stream().filter(s -> s != null && !s.isBlank()).map(String::trim).forEach(zoneSel::add);
        }
        Set<Integer> starSel = new LinkedHashSet<>();
        if (stars != null) stars.stream().filter(Objects::nonNull).forEach(starSel::add);

        // 星级只能是筛选项里定义过的值，避免 star=9 这类无意义条件静默返回空列表
        Set<String> allowedStars = new LinkedHashSet<>();
        for (Model.HotelFilterOption o : options) {
            if ("STAR".equals(o.getGroupCode())) allowedStars.add(o.getOptionCode());
        }
        for (Integer s : starSel) {
            if (!allowedStars.contains(String.valueOf(s))) throw invalid("star");
        }

        Model.HotelFilterOption priceOpt = optionOf(options, "PRICE", priceCode);
        Model.HotelFilterOption scoreOpt = optionOf(options, "SCORE", scoreCode);
        if (priceCode != null && !priceCode.isBlank() && priceOpt == null) throw invalid("price");
        if (scoreCode != null && !scoreCode.isBlank() && scoreOpt == null) throw invalid("score");

        String kw = normalizeKeyword(keyword);
        String sortKey = normalizeSort(sort);

        // 2) 各维度谓词：null/空集合一律视为「该维度不过滤」
        Map<String, Predicate<Model.HotelInfo>> dims = new LinkedHashMap<>();
        dims.put("ZONE", h -> zoneSel.isEmpty() || zoneSel.contains(h.getZoneCode()));
        dims.put("STAR", h -> starSel.isEmpty() || (h.getStar() != null && starSel.contains(h.getStar())));
        dims.put("PRICE", h -> inPrice(h.getNightlyMinor(), priceOpt));
        dims.put("SCORE", h -> inScore(h.getScore(), scoreOpt));
        Predicate<Model.HotelInfo> keywordPred = h -> kw == null || matchesKeyword(h, kw);

        Predicate<Model.HotelInfo> allPred = keywordPred;
        for (Predicate<Model.HotelInfo> p : dims.values()) allPred = allPred.and(p);

        List<Model.HotelInfo> filtered = new ArrayList<>();
        for (Model.HotelInfo h : all) {
            if (allPred.test(h)) filtered.add(h);
        }

        // 3) facet 计数：某选项的 count = 应用「其他维度 + 关键字」后该选项还能命中多少
        List<Map<String, Object>> filterViews = new ArrayList<>();
        for (Model.HotelFilterGroup g : groups) {
            Predicate<Model.HotelInfo> withoutSelf = keywordPred;
            for (Map.Entry<String, Predicate<Model.HotelInfo>> e : dims.entrySet()) {
                if (!e.getKey().equals(g.getGroupCode())) withoutSelf = withoutSelf.and(e.getValue());
            }
            List<Model.HotelInfo> base = new ArrayList<>();
            for (Model.HotelInfo h : all) {
                if (withoutSelf.test(h)) base.add(h);
            }

            List<Map<String, Object>> optionViews = new ArrayList<>();
            for (Model.HotelFilterOption o : options) {
                if (!o.getGroupCode().equals(g.getGroupCode())) continue;
                int count = 0;
                for (Model.HotelInfo h : base) {
                    if (optionMatches(g.getGroupCode(), o, h)) count++;
                }
                boolean selected = isSelected(g.getGroupCode(), o, zoneSel, starSel, priceCode, scoreCode);
                optionViews.add(optionView(o, count, selected));
            }
            filterViews.add(groupView(g, optionViews));
        }

        // 4) 排序：与前端 SORTS 同序；评分排序把无评分的排最后
        filtered.sort(comparator(sortKey));

        // 5) 切页：facet 计数与 totalCount 都按全量命中算，只有 items 走分页。
        //    多取一条判断 hasMore，不额外返回（与订单列表同一口径）。
        int totalCount = filtered.size();
        int end = Math.min(skip + pageSize + 1, totalCount);
        List<Model.HotelInfo> page = skip >= totalCount
                ? List.of()
                : new ArrayList<>(filtered.subList(skip, end));
        boolean hasMore = page.size() > pageSize;
        if (hasMore) page = new ArrayList<>(page.subList(0, pageSize));

        // 6) 组装响应
        List<Map<String, Object>> items = new ArrayList<>();
        for (Model.HotelInfo hotel : page) items.add(item(hotel, nights));

        Map<String, Object> applied = new LinkedHashMap<>();
        applied.put("zone", new ArrayList<>(zoneSel));
        applied.put("star", new ArrayList<>(starSel));
        applied.put("price", priceCode == null || priceCode.isBlank() ? null : priceCode);
        applied.put("score", scoreCode == null || scoreCode.isBlank() ? null : scoreCode);
        applied.put("keyword", kw);
        applied.put("sort", sortKey);

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("currency", CURRENCY);
        data.put("nights", nights);
        data.put("totalCount", totalCount);
        data.put("hasMore", hasMore);
        // 下一页的起始条数由服务端给出，前端不自行推算，避免与服务端口径不一致。
        data.put("nextOffset", hasMore ? skip + pageSize : null);
        data.put("items", items);
        data.put("filters", filterViews);
        data.put("appliedFilters", applied);
        data.put("serverTime", System.currentTimeMillis());
        return data;
    }

    // ---------------------------------------------------------------- 组装

    private Map<String, Object> item(Model.HotelInfo hotel, long nights) {
        long nightly = hotel.getNightlyMinor();
        long tax = hotel.getTaxPerNightMinor();
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("hotelId", hotel.getHotelId());
        item.put("nameOriginal", hotel.getNameOriginal());
        item.put("nameEn", hotel.getNameEn());
        item.put("addressOriginal", hotel.getAddressOriginal());
        item.put("phoneIntl", hotel.getPhoneIntl());
        item.put("timezone", hotel.getTimezone());
        item.put("acceptsForeignGuest", hotel.isAcceptsForeignGuest());
        item.put("allowedDocTypes", hotel.getAllowedDocTypes());
        item.put("nightly", money(nightly));
        item.put("taxPerNight", money(tax));
        item.put("total", money((nightly + tax) * nights));
        item.put("defaultRoomTypeId", DEFAULT_ROOM_TYPE);
        // 展示位：null 也显式下发，让前端只需判一个 null，无需区分「缺键」与「空值」
        item.put("positionDesc", hotel.getPositionDesc());
        item.put("star", hotel.getStar());
        item.put("score", hotel.getScore());
        item.put("scoreLabel", hotel.getScoreLabel());
        item.put("reviewCount", hotel.getReviewCount());
        item.put("imageUrl", hotel.getImageUrl());
        item.put("deleteTotal", hotel.getDeleteTotalMinor() == null ? null : money(hotel.getDeleteTotalMinor()));
        item.put("cityCode", hotel.getCityCode());
        item.put("cityName", hotel.getCityName());
        item.put("cityNameEn", hotel.getCityNameEn());
        item.put("zoneCode", hotel.getZoneCode());
        item.put("zoneName", hotel.getZoneName());
        return item;
    }

    private Map<String, Object> groupView(Model.HotelFilterGroup g, List<Map<String, Object>> options) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("groupCode", g.getGroupCode());
        view.put("groupName", g.getGroupName());
        view.put("groupNameEn", g.getGroupNameEn());
        view.put("filterType", g.getFilterType());
        view.put("multiSelect", g.isMultiSelect());
        view.put("options", options);
        return view;
    }

    private Map<String, Object> optionView(Model.HotelFilterOption o, int count, boolean selected) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("optionCode", o.getOptionCode());
        view.put("optionName", o.getOptionName());
        view.put("optionNameEn", o.getOptionNameEn());
        view.put("count", count);
        view.put("selected", selected);
        return view;
    }

    private Map<String, Object> money(long minor) {
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("amount", minor);
        value.put("currency", CURRENCY);
        return value;
    }

    // ---------------------------------------------------------------- 条件求值

    private static boolean inPrice(long nightlyMinor, Model.HotelFilterOption opt) {
        if (opt == null) return true;
        if (opt.getMinValue() != null && nightlyMinor < opt.getMinValue()) return false;
        return opt.getMaxValue() == null || nightlyMinor < opt.getMaxValue();
    }

    /** 评分区间：选项里存的是 10 倍整数（9.5 → 95），比较前还原成小数。 */
    private static boolean inScore(BigDecimal score, Model.HotelFilterOption opt) {
        if (opt == null) return true;
        if (score == null) return false;
        BigDecimal min = opt.getMinValue() == null ? null : BigDecimal.valueOf(opt.getMinValue()).movePointLeft(1);
        BigDecimal max = opt.getMaxValue() == null ? null : BigDecimal.valueOf(opt.getMaxValue()).movePointLeft(1);
        if (min != null && score.compareTo(min) < 0) return false;
        return max == null || score.compareTo(max) < 0;
    }

    private static boolean matchesKeyword(Model.HotelInfo h, String kw) {
        return contains(h.getNameOriginal(), kw) || contains(h.getNameEn(), kw) || contains(h.getZoneName(), kw);
    }

    private static boolean contains(String text, String kw) {
        return text != null && text.toLowerCase(Locale.ROOT).contains(kw.toLowerCase(Locale.ROOT));
    }

    /** 单个选项对单家酒店是否命中：ENUM 比对字段值，RANGE 比对数值。 */
    private static boolean optionMatches(String groupCode, Model.HotelFilterOption o, Model.HotelInfo h) {
        switch (groupCode) {
            case "ZONE": return o.getOptionCode().equals(h.getZoneCode());
            case "STAR": return h.getStar() != null && o.getOptionCode().equals(String.valueOf(h.getStar()));
            case "PRICE": return inPrice(h.getNightlyMinor(), o);
            case "SCORE": return inScore(h.getScore(), o);
            default: return false;
        }
    }

    private static boolean isSelected(String groupCode, Model.HotelFilterOption o,
                                      Set<String> zoneSel, Set<Integer> starSel,
                                      String priceCode, String scoreCode) {
        switch (groupCode) {
            case "ZONE": return zoneSel.contains(o.getOptionCode());
            case "STAR": return starSel.contains(Integer.valueOf(o.getOptionCode()));
            case "PRICE": return o.getOptionCode().equals(priceCode);
            case "SCORE": return o.getOptionCode().equals(scoreCode);
            default: return false;
        }
    }

    private static Comparator<Model.HotelInfo> comparator(String sortKey) {
        Comparator<Model.HotelInfo> byPriceAsc =
                Comparator.comparingLong(Model.HotelInfo::getNightlyMinor).thenComparing(Model.HotelInfo::getHotelId);
        switch (sortKey) {
            case "priceDesc":
                return Comparator.comparingLong(Model.HotelInfo::getNightlyMinor).reversed()
                        .thenComparing(Model.HotelInfo::getHotelId);
            case "scoreDesc":
                // 无评分的排最后；同分按价格升序，避免同分时顺序不稳定
                return (a, b) -> {
                    BigDecimal sa = a.getScore();
                    BigDecimal sb = b.getScore();
                    if (sa == null && sb == null) return byPriceAsc.compare(a, b);
                    if (sa == null) return 1;
                    if (sb == null) return -1;
                    int cmp = sb.compareTo(sa);
                    return cmp != 0 ? cmp : byPriceAsc.compare(a, b);
                };
            default:
                return byPriceAsc;
        }
    }

    private static Model.HotelFilterOption optionOf(List<Model.HotelFilterOption> options, String group, String code) {
        if (code == null || code.isBlank()) return null;
        for (Model.HotelFilterOption o : options) {
            if (o.getGroupCode().equals(group) && o.getOptionCode().equals(code.trim())) return o;
        }
        return null;
    }

    // ---------------------------------------------------------------- 入参校验

    private static String normalizeKeyword(String keyword) {
        if (keyword == null) return null;
        String trimmed = keyword.trim();
        if (trimmed.isEmpty()) return null;
        if (trimmed.length() > MAX_KEYWORD_LEN) throw invalid("keyword");
        return trimmed;
    }

    private static String normalizeSort(String sort) {
        if (sort == null || sort.isBlank()) return "recommended";
        String trimmed = sort.trim();
        if (!SORTS.contains(trimmed)) throw invalid("sort");
        return trimmed;
    }

    private static BizException invalid(String field) {
        return BizException.of(ErrorCode.INVALID_PARAM, "field", field);
    }

    /** 晚数：缺任一端按 1 晚；离店不晚于入住 → 400；上限 30 晚，超出按 30 计而不是报错。 */
    private long nights(Long checkInAt, Long checkOutAt) {
        if (checkInAt == null || checkOutAt == null) return 1;
        if (checkOutAt <= checkInAt) throw BizException.of(ErrorCode.INVALID_PARAM, "field", "checkOutAt");
        long days = (checkOutAt - checkInAt) / 86_400_000L;
        return Math.max(1, Math.min(days, MAX_NIGHTS));
    }
}
