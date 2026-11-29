package com.workbuddy.inbound.service;

import com.workbuddy.inbound.common.Common.BizException;
import com.workbuddy.inbound.common.Common.ErrorCode;
import com.workbuddy.inbound.domain.Model;
import com.workbuddy.inbound.repository.TradeRepository;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 酒店详情页两个只读接口（契约「酒店详情页」§4）：酒店详情 + 酒店相册。
 *
 * <p>详情页数据是<b>供应侧内容透传</b>——服务端不判库存、不锁房、不算价，只按 {@code hotelId}
 * 读取并原样下发。三条口径：
 * <ol>
 *   <li><b>缺块下发 null</b>：供应侧未提供的块在响应中为 {@code null}（空对象为 {@code {}}），
 *       前端据此局部降级，禁止补 0 / 假文案 / 伪造图；</li>
 *   <li><b>文本不加工</b>：政策、描述、图片标题保留供应侧原文（繁体），不做简繁转换与翻译；</li>
 *   <li><b>相册按 categoryType 拆行</b>：酒店上传（1）/ 用户上传（2）分别透传其 imgTabList。</li>
 * </ol>
 */
@Service
public class HotelDetailService {
    private final TradeRepository repo;

    public HotelDetailService(TradeRepository repo) { this.repo = repo; }

    /**
     * 酒店详情（{@code GET /api/v1/hotels/{hotelId}/detail}）。
     *
     * @param hotelId 酒店 ID；空白直接 {@code INVALID_PARAM}
     * @return 详情页 8 大块，键名与契约 §4.1 一致（hotelPolicyInfo / hotelDescriptionInfo /
     *         hotelImagePop / hotelTopImage / placeInfoList / lowCarbonInfo / dsaInfo / grayHitVersion）
     */
    public Map<String, Object> detail(String hotelId) {
        String id = requireHotelId(hotelId);
        Model.HotelDetail d = repo.findHotelDetail(id);
        if (d == null) throw new BizException(ErrorCode.HOTEL_NOT_FOUND);

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("hotelPolicyInfo", d.getPolicyInfo());
        data.put("hotelDescriptionInfo", d.getDescriptionInfo());
        data.put("hotelImagePop", d.getImagePop());
        data.put("hotelTopImage", d.getTopImage());
        data.put("placeInfoList", d.getPlaceInfoList());
        data.put("lowCarbonInfo", d.getLowCarbonInfo());
        data.put("dsaInfo", d.getDsaInfo());
        data.put("grayHitVersion", d.getGrayHitVersion());
        return data;
    }

    /**
     * 酒店相册（{@code GET /api/v1/hotels/{hotelId}/album}）。
     *
     * @param hotelId 酒店 ID；空白直接 {@code INVALID_PARAM}
     * @return {@code { "hotelAlbumList": [ {categoryName, total, categoryType, imgTabList}, ... ] }}
     */
    public Map<String, Object> album(String hotelId) {
        String id = requireHotelId(hotelId);
        List<Model.HotelAlbum> albums = repo.findHotelAlbums(id);
        if (albums.isEmpty()) throw new BizException(ErrorCode.HOTEL_NOT_FOUND);

        List<Map<String, Object>> list = new ArrayList<>();
        for (Model.HotelAlbum a : albums) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("categoryName", a.getCategoryName());
            item.put("total", a.getTotal());
            item.put("categoryType", a.getCategoryType());
            item.put("imgTabList", a.getImgTabList());
            list.add(item);
        }

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("hotelAlbumList", list);
        return data;
    }

    private String requireHotelId(String hotelId) {
        if (hotelId == null || hotelId.isBlank()) {
            throw BizException.of(ErrorCode.INVALID_PARAM, "field", "hotelId");
        }
        return hotelId.trim();
    }
}
