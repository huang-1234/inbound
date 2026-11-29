package com.workbuddy.inbound.controller;

import com.workbuddy.inbound.common.Common.ApiResponse;
import com.workbuddy.inbound.service.HotelDetailService;
import com.workbuddy.inbound.service.HotelQueryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 酒店列表（契约 §5.10）与酒店详情页（契约「酒店详情页」§4）。只读接口：不查库存、不锁房、不写库。
 */
@Tag(name = "酒店", description = "酒店列表、详情与相册")
@RestController
@RequestMapping("/api/v1")
public class HotelController {
    private final HotelQueryService hotelQueryService;
    private final HotelDetailService hotelDetailService;

    public HotelController(HotelQueryService hotelQueryService, HotelDetailService hotelDetailService) {
        this.hotelQueryService = hotelQueryService;
        this.hotelDetailService = hotelDetailService;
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

    /**
     * 详情页：政策、描述、相册入口、顶部图、周边 POI、低碳、DSA 八大块，供应侧内容原样透传。
     * 缺块下发 null，前端按契约局部降级，不补默认值。
     */
    @Operation(summary = "酒店详情", description = "返回酒店详情页八大块（政策/描述/图片/周边/低碳/DSA 等），供应侧内容原样透传。")
    @GetMapping("/hotels/{hotelId}/detail")
    public ApiResponse<Map<String, Object>> detail(
            @Parameter(description = "酒店 ID（字符串，非数字主键）", example = "134113418")
            @PathVariable String hotelId) {
        return ApiResponse.ok(hotelDetailService.detail(hotelId));
    }

    /**
     * 相册页：酒店上传（categoryType=1）与用户上传（categoryType=2）两类相册的完整图片分类。
     */
    @Operation(summary = "酒店相册", description = "返回酒店上传/用户上传两类相册的分类 tab 与图片列表，供应侧内容原样透传。")
    @GetMapping("/hotels/{hotelId}/album")
    public ApiResponse<Map<String, Object>> album(
            @Parameter(description = "酒店 ID（字符串，非数字主键）", example = "134113418")
            @PathVariable String hotelId) {
        return ApiResponse.ok(hotelDetailService.album(hotelId));
    }
}
