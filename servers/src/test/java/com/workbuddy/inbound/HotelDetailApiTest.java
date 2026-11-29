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

/**
 * 酒店详情页两个只读接口（契约「酒店详情页」§4）：
 * {@code GET /api/v1/hotels/{hotelId}/detail} 与 {@code GET /api/v1/hotels/{hotelId}/album}。
 *
 * <p>种子数据：hotel_id=134113418（深圳羅湖戴斯精選溫德姆酒店·筍崗地鐵站店），
 * 来源 {@code V908__hotel_detail_seed.sql}，与供应侧 getHotelDetail.json / getHotelAlbum.json 一致。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class HotelDetailApiTest {
    private static final String HOTEL_ID = "134113418";

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url",
                () -> "jdbc:h2:mem:hotel_detail;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE");
    }

    @Autowired
    private MockMvc mockMvc;

    private MockHttpServletRequestBuilder authed(String url) {
        return get(url)
                .header("Authorization", "Bearer u_1001")
                .header("X-Display-Lang", "zh-CN")
                .header("X-Display-Tz", "Asia/Shanghai")
                .header("X-Client-Version", "h5.3.2.1");
    }

    // ------------------------------------------------------------ 酒店详情

    /** 详情页八大块齐全：政策、描述、图片弹层、顶部图、周边、低碳、DSA、灰度版本都在。 */
    @Test
    void detailReturnsAllEightBlocks() throws Exception {
        mockMvc.perform(authed("/api/v1/hotels/" + HOTEL_ID + "/detail"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("OK"))
                .andExpect(jsonPath("$.data.hotelPolicyInfo").isNotEmpty())
                .andExpect(jsonPath("$.data.hotelDescriptionInfo").isNotEmpty())
                .andExpect(jsonPath("$.data.hotelImagePop").isNotEmpty())
                .andExpect(jsonPath("$.data.hotelTopImage").isNotEmpty())
                .andExpect(jsonPath("$.data.placeInfoList").isArray())
                .andExpect(jsonPath("$.data.lowCarbonInfo").isNotEmpty())
                .andExpect(jsonPath("$.data.dsaInfo").exists())
                .andExpect(jsonPath("$.data.grayHitVersion").value("TARGET"));
    }

    /** 政策信息透传：入住退房标题、内容、推荐展示顺序保留供应侧原文（繁体）。 */
    @Test
    void policyInfoIsPassedThroughVerbatim() throws Exception {
        mockMvc.perform(authed("/api/v1/hotels/" + HOTEL_ID + "/detail"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.hotelPolicyInfo.checkInAndOut.title").value("入住及退房時間"))
                .andExpect(jsonPath("$.data.hotelPolicyInfo.checkInAndOut.content[0].title").value("入住時間："))
                .andExpect(jsonPath("$.data.hotelPolicyInfo.checkInAndOut.content[0].description").value("14:00後"))
                .andExpect(jsonPath("$.data.hotelPolicyInfo.recommendKeys.length()").value(4))
                .andExpect(jsonPath("$.data.hotelPolicyInfo.recommendKeys[0]").value("checkInAndOut"));
    }

    /** 描述与顶部图：标签、顶部图总数、查看全部文案均来自供应侧。 */
    @Test
    void descriptionAndTopImageArePassedThrough() throws Exception {
        mockMvc.perform(authed("/api/v1/hotels/" + HOTEL_ID + "/detail"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.hotelDescriptionInfo.lables[0]").value("開業年份：2026"))
                .andExpect(jsonPath("$.data.hotelDescriptionInfo.lables[1]").value("客房數量：126"))
                .andExpect(jsonPath("$.data.hotelTopImage.total").value(47))
                .andExpect(jsonPath("$.data.hotelTopImage.hotelImageCountTitle").value("查看全部286張相片"));
    }

    /** 周边 POI：首组为交通，首个 POI 为筍崗地铁站。 */
    @Test
    void placeInfoListContainsTransportPois() throws Exception {
        mockMvc.perform(authed("/api/v1/hotels/" + HOTEL_ID + "/detail"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.placeInfoList[0].name").value("交通"))
                .andExpect(jsonPath("$.data.placeInfoList[0].places[0].name").value("筍崗"))
                .andExpect(jsonPath("$.data.placeInfoList[0].places[0].arrivalType").value("WALK"));
    }

    // ------------------------------------------------------------ 酒店相册

    /** 相册两类齐全：酒店上传（categoryType=1）+ 用户上传（categoryType=2），imgTabList 透传。 */
    @Test
    void albumReturnsBothCategories() throws Exception {
        mockMvc.perform(authed("/api/v1/hotels/" + HOTEL_ID + "/album"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("OK"))
                .andExpect(jsonPath("$.data.hotelAlbumList.length()").value(2))
                .andExpect(jsonPath("$.data.hotelAlbumList[0].categoryName").value("酒店上傳"))
                .andExpect(jsonPath("$.data.hotelAlbumList[0].categoryType").value(1))
                .andExpect(jsonPath("$.data.hotelAlbumList[0].total").value(66))
                .andExpect(jsonPath("$.data.hotelAlbumList[0].imgTabList.length()").value(8))
                .andExpect(jsonPath("$.data.hotelAlbumList[1].categoryName").value("用戶上傳"))
                .andExpect(jsonPath("$.data.hotelAlbumList[1].categoryType").value(2))
                .andExpect(jsonPath("$.data.hotelAlbumList[1].total").value(20))
                .andExpect(jsonPath("$.data.hotelAlbumList[1].imgTabList.length()").value(7));
    }

    // ------------------------------------------------------------ 异常分支

    /** 不存在的酒店：404 HOTEL_NOT_FOUND，区别于路由级 ROUTE_NOT_FOUND。 */
    @Test
    void unknownHotelReturnsHotelNotFound() throws Exception {
        mockMvc.perform(authed("/api/v1/hotels/999999999/detail"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("HOTEL_NOT_FOUND"));

        mockMvc.perform(authed("/api/v1/hotels/999999999/album"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("HOTEL_NOT_FOUND"));
    }

    /**
     * 占位复用：供应侧契约样本仅 134113418 一家，其余 33 家列表酒店暂复用其详情/相册内容。
     * 因此任意列表酒店（如 1347929 藍圖雲端酒店）都应能打开详情/相册，而非 404。
     */
    @Test
    void everyListedHotelHasPlaceholderDetailAndAlbum() throws Exception {
        mockMvc.perform(authed("/api/v1/hotels/1347929/detail"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("OK"))
                .andExpect(jsonPath("$.data.grayHitVersion").value("TARGET"))
                .andExpect(jsonPath("$.data.hotelPolicyInfo").isNotEmpty());

        mockMvc.perform(authed("/api/v1/hotels/1347929/album"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("OK"))
                .andExpect(jsonPath("$.data.hotelAlbumList.length()").value(2));
    }
}
