package com.workbuddy.inbound;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class HotelListApiTest {
    private static final long CHECK_IN = 1796886048000L;
    private static final long CHECK_OUT = CHECK_IN + 2 * 86_400_000L;

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url",
                () -> "jdbc:h2:mem:hotel_list;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE");
    }

    @Autowired
    private MockMvc mockMvc;

    /** 带上公共头与鉴权的请求构造器，避免每个用例重复 4 行 header。 */
    private MockHttpServletRequestBuilder authed(String url) {
        return get(url)
                .header("Authorization", "Bearer u_1001")
                .header("X-Display-Lang", "zh-CN")
                .header("X-Display-Tz", "Asia/Shanghai")
                .header("X-Client-Version", "h5.3.2.1");
    }

    private String url() {
        return "/api/v1/hotels?checkInAt=" + CHECK_IN + "&checkOutAt=" + CHECK_OUT;
    }

    @Test
    void listReturnsEligibleHotelsWithServerComputedTotalAndDisplayFields() throws Exception {
        mockMvc.perform(authed(url()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("OK"))
                .andExpect(jsonPath("$.data.nights").value(2))
                // 12 家深圳(第一批) + 22 家深圳(第二批) + 1 家北京；内宾专属的 88210032 被过滤
                .andExpect(jsonPath("$.data.totalCount").value(35))
                // 默认推荐序 = 每晚价格升序，最便宜的是 1347929（HKD 202 → CNY 18584 分）
                .andExpect(jsonPath("$.data.items[0].hotelId").value("1347929"))
                .andExpect(jsonPath("$.data.items[0].nightly.amount").value(18584))
                .andExpect(jsonPath("$.data.items[0].total.amount").value((18584 + 1104) * 2))
                .andExpect(jsonPath("$.data.items[0].star").value(3))
                .andExpect(jsonPath("$.data.items[0].zoneCode").value("SZ_LONGGANG"))
                .andExpect(jsonPath("$.data.items[0].zoneName").value("龙岗中心区/大运新城"))
                .andExpect(jsonPath("$.data.items[0].imageUrl").isNotEmpty())
                .andExpect(jsonPath("$.data.items[0].positionDesc").isNotEmpty())
                .andExpect(jsonPath("$.data.items[0].reviewCount").value(3467))
                .andExpect(jsonPath("$.data.items[0].acceptsForeignGuest").value(true));
    }

    /** 筛选框定义必须由服务端下发：4 组、计数基于 facet 口径、选中态可回显。 */
    @Test
    void filtersAreServedWithFacetCounts() throws Exception {
        mockMvc.perform(authed(url()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.filters.length()").value(4))
                .andExpect(jsonPath("$.data.filters[0].groupCode").value("ZONE"))
                .andExpect(jsonPath("$.data.filters[0].filterType").value("ENUM"))
                .andExpect(jsonPath("$.data.filters[0].multiSelect").value(true))
                .andExpect(jsonPath("$.data.filters[0].options.length()").value(17))
                // 罗湖口岸/火车站 6 家（两批数据合计，按酒店数降序排首位）
                .andExpect(jsonPath("$.data.filters[0].options[0].optionCode").value("SZ_LUOHU"))
                .andExpect(jsonPath("$.data.filters[0].options[0].count").value(6))
                // 价格组按 CNY 分档：<300 两家、500–1000 六家（含北京 56800）
                .andExpect(jsonPath("$.data.filters[2].groupCode").value("PRICE"))
                .andExpect(jsonPath("$.data.filters[2].multiSelect").value(false))
                .andExpect(jsonPath("$.data.filters[2].options[0].count").value(7))
                .andExpect(jsonPath("$.data.filters[2].options[2].count").value(14))
                .andExpect(jsonPath("$.data.filters[3].groupCode").value("SCORE"));
    }

    /** 商圈多选：两个商圈各取一次，结果应是并集。 */
    @Test
    void zoneFilterAcceptsMultipleValues() throws Exception {
        mockMvc.perform(authed(url() + "&zone=SZ_LUOHU&zone=SZ_HQB"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalCount").value(9))
                .andExpect(jsonPath("$.data.appliedFilters.zone.length()").value(2))
                .andExpect(jsonPath("$.data.filters[0].options[0].selected").value(true));
    }

    /** 星级筛选：5 星 11 家；无星级数据的北京酒店不应被算进任何星级。 */
    @Test
    void starFilterCountsOnlyKnownStars() throws Exception {
        mockMvc.perform(authed(url() + "&star=5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalCount").value(11))
                .andExpect(jsonPath("$.data.items[*].star").value(org.hamcrest.Matchers.everyItem(
                        org.hamcrest.Matchers.is(5))));
    }

    /** 价格与评分区间：用 option_code 传，阈值由服务端查表，不接受前端自定义 min/max。 */
    @Test
    void priceAndScoreRangesComeFromServerOptions() throws Exception {
        mockMvc.perform(authed(url() + "&price=PRICE_LT300"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalCount").value(7));

        // 9.5 分及以上 21 家；北京那家无评分，不进结果
        mockMvc.perform(authed(url() + "&score=SCORE_GE95"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalCount").value(21));
    }

    /** 排序：价格倒序与评分倒序；评分排序把无评分的排最后。limit=50 拉满一页（默认 10 条/页），才能断言第 35 位。 */
    @Test
    void sortingIsServerSideAndPutsNullScoreLast() throws Exception {
        mockMvc.perform(authed(url() + "&sort=priceDesc&limit=50"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].hotelId").value("114945873"))
                .andExpect(jsonPath("$.data.items[0].nightly.amount").value(236532))
                .andExpect(jsonPath("$.data.hasMore").value(false));

        mockMvc.perform(authed(url() + "&sort=scoreDesc&limit=50"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].hotelId").value("136010605"))
                .andExpect(jsonPath("$.data.items[0].scoreLabel").value("完美"))
                // 35 家，最后一位是 score 为 null 的北京酒店
                .andExpect(jsonPath("$.data.items[34].hotelId").value("88210031"))
                .andExpect(jsonPath("$.data.items[34].score").doesNotExist());
    }

    /**
     * 关键字命中三个来源：商圈名（简体）、酒店原名（供应侧繁体）、英文名。
     *
     * <p>注意酒店名是供应侧原文（繁体），所以简体「希尔顿」搜不到「希爾頓歡朋」——
     * 这是数据现状，简繁归一由前端输入侧处理；商圈名存的是简体，因此「罗湖」可以直接命中。
     */
    @Test
    void keywordMatchesZoneNameOriginalNameAndEnglishName() throws Exception {
        // 商圈名简体命中：罗湖口岸/火车站 6 家（中文走 param 传，MockMvc 不会解码 URL 里的百分号）
        mockMvc.perform(authed("/api/v1/hotels")
                        .param("checkInAt", String.valueOf(CHECK_IN))
                        .param("checkOutAt", String.valueOf(CHECK_OUT))
                        .param("keyword", "罗湖"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalCount").value(6));

        // 酒店原文（繁体）命中：三家「希爾頓歡朋」（东门 / 华强北 / 光明）
        mockMvc.perform(authed("/api/v1/hotels")
                        .param("checkInAt", String.valueOf(CHECK_IN))
                        .param("checkOutAt", String.valueOf(CHECK_OUT))
                        .param("keyword", "希爾頓"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalCount").value(3));

        // 英文名命中
        mockMvc.perform(authed(url() + "&keyword=Peninsula"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalCount").value(1))
                .andExpect(jsonPath("$.data.items[0].hotelId").value("88210031"));
    }

    @Test
    void invalidFilterValuesAreRejected() throws Exception {
        mockMvc.perform(authed(url() + "&star=9"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PARAM"))
                .andExpect(jsonPath("$.params.field").value("star"));

        mockMvc.perform(authed(url() + "&price=PRICE_999"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.params.field").value("price"));

        mockMvc.perform(authed(url() + "&score=SCORE_X"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.params.field").value("score"));

        mockMvc.perform(authed(url() + "&sort=cheapest"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.params.field").value("sort"));
    }

    @Test
    void invertedStayRangeIsRejected() throws Exception {
        mockMvc.perform(authed("/api/v1/hotels?checkInAt=" + CHECK_OUT + "&checkOutAt=" + CHECK_IN))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PARAM"))
                .andExpect(jsonPath("$.params.field").value("checkOutAt"));
    }

    /** 路径不存在必须是 404，不能落成 500：否则「接口没注册」会被误读成「服务挂了」。 */
    @Test
    void unknownPathReturnsRouteNotFound() throws Exception {
        mockMvc.perform(authed("/api/v1/nonexistent"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ROUTE_NOT_FOUND"));
    }

    // ------------------------------------------------------------ 列表分页

    /**
     * 默认每页 10 条：首页只回 10 条，totalCount 仍是全量命中数。
     *
     * <p>totalCount 与 items 长度必须分开看：前者是「一共多少家」，后者是「这一页给了几家」。
     */
    @Test
    void defaultPageSizeIsTenAndTotalCountStaysGlobal() throws Exception {
        mockMvc.perform(authed(url()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalCount").value(35))
                .andExpect(jsonPath("$.data.items.length()").value(10))
                .andExpect(jsonPath("$.data.hasMore").value(true))
                .andExpect(jsonPath("$.data.nextOffset").value(10));
    }

    /** 翻页：offset 接着上一页取，条目不重不漏；nextOffset 指向下一页起点。 */
    @Test
    void offsetPagesThroughResultsWithoutOverlap() throws Exception {
        mockMvc.perform(authed(url() + "&offset=10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalCount").value(35))
                .andExpect(jsonPath("$.data.items.length()").value(10))
                .andExpect(jsonPath("$.data.nextOffset").value(20))
                .andExpect(jsonPath("$.data.hasMore").value(true));

        // 首页第一条是 1347929（最便宜）；第二页首条应当不同，否则 offset 没生效
        mockMvc.perform(authed(url()))
                .andExpect(jsonPath("$.data.items[0].hotelId").value("1347929"));
        mockMvc.perform(authed(url() + "&offset=10"))
                .andExpect(jsonPath("$.data.items[0].hotelId").value(org.hamcrest.Matchers.not("1347929")));
    }

    /** 末页：条目数是余数，hasMore 为 false，nextOffset 为 null。 */
    @Test
    void lastPageReportsNoMore() throws Exception {
        mockMvc.perform(authed(url() + "&offset=30"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()").value(5))
                .andExpect(jsonPath("$.data.hasMore").value(false))
                .andExpect(jsonPath("$.data.nextOffset").value(org.hamcrest.Matchers.nullValue()));
    }

    /** offset 越界不是错误：返回空列表即可，滚动到底不该报 400。 */
    @Test
    void offsetBeyondEndReturnsEmptyList() throws Exception {
        mockMvc.perform(authed(url() + "&offset=999"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()").value(0))
                .andExpect(jsonPath("$.data.hasMore").value(false))
                .andExpect(jsonPath("$.data.totalCount").value(35));
    }

    /** limit 越界必须 400，不静默截断：否则前端会以为还有更多而反复请求。 */
    @Test
    void invalidLimitIsRejected() throws Exception {
        mockMvc.perform(authed(url() + "&limit=0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PARAM"))
                .andExpect(jsonPath("$.params.field").value("limit"));

        mockMvc.perform(authed(url() + "&limit=51"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.params.field").value("limit"));

        mockMvc.perform(authed(url() + "&offset=-1"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.params.field").value("offset"));
    }

    /** 分页不能影响 facet 计数：计数口径是「应用其他维度后还能命中多少」，与当前页无关。 */
    @Test
    void facetCountsIgnorePaging() throws Exception {
        mockMvc.perform(authed(url()))
                .andExpect(jsonPath("$.data.filters[0].options[0].count").value(6));
        mockMvc.perform(authed(url() + "&offset=20"))
                .andExpect(jsonPath("$.data.filters[0].options[0].count").value(6));
    }
}
