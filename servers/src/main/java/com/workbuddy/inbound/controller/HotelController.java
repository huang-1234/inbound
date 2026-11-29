package com.workbuddy.inbound.controller;

import com.workbuddy.inbound.common.Common.ApiResponse;
import com.workbuddy.inbound.service.HotelQueryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 酒店列表（契约 §5.10）。只读接口：不查库存、不锁房、不写库。
 */
@Tag(name = "酒店", description = "酒店列表与筛选")
@RestController
@RequestMapping("/api/v1")
public class HotelController {
    private final HotelQueryService hotelQueryService;

    public HotelController(HotelQueryService hotelQueryService) {
        this.hotelQueryService = hotelQueryService;
    }

    /**
     * 列表页：只返回涉外酒店；晚数由入离日期推导，缺省按 1 晚。
     *
     * <p>筛选项定义与阈值由服务端从 {@code hotel_filter_options} 下发（响应里的 {@code filters}），
     * 前端只回传 {@code option_code}，不自行定义价格/评分区间。
     */
    @Operation(summary = "酒店列表", description = "返回涉外酒店列表与筛选框定义；筛选、排序、facet 计数均由服务端完成。")
    @GetMapping("/hotels")
    public ApiResponse<Map<String, Object>> list(
            @Parameter(description = "入住时间点（epoch 毫秒）；与 checkOutAt 同时传才推导晚数", example = "1796886048000")
            @RequestParam(required = false) Long checkInAt,
            @Parameter(description = "离店时间点（epoch 毫秒）；必须大于 checkInAt", example = "1797058848000")
            @RequestParam(required = false) Long checkOutAt,
            @Parameter(description = "商圈短码，可重复传多个（如 SZ_LUOHU）；不传表示不限")
            @RequestParam(name = "zone", required = false) List<String> zone,
            @Parameter(description = "星级，可重复传多个（如 4）；不传表示不限")
            @RequestParam(name = "star", required = false) List<Integer> star,
            @Parameter(description = "价格区间选项码（如 PRICE_500_1000），取值见响应 filters 中 PRICE 组")
            @RequestParam(name = "price", required = false) String price,
            @Parameter(description = "评分区间选项码（如 SCORE_GE95），取值见响应 filters 中 SCORE 组")
            @RequestParam(name = "score", required = false) String score,
            @Parameter(description = "关键字，匹配酒店中英文名与商圈名，最长 64 字符")
            @RequestParam(name = "keyword", required = false) String keyword,
            @Parameter(description = "排序：recommended（默认）/ priceAsc / priceDesc / scoreDesc")
            @RequestParam(name = "sort", required = false) String sort,
            @Parameter(description = "跳过的条数；不传或 0 表示从头开始。筛选或排序变化后必须归零", example = "0")
            @RequestParam(name = "offset", required = false) Integer offset,
            @Parameter(description = "本页条数；默认 10，上限 50，超出即 400", example = "10")
            @RequestParam(name = "limit", required = false) Integer limit) {
        return ApiResponse.ok(hotelQueryService.list(checkInAt, checkOutAt, zone, star, price, score,
                keyword, sort, offset, limit));
    }
}
