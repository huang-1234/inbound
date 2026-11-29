-- 酒店详情页两接口（getHotelDetail / getHotelAlbum，契约 §6 酒店详情）的存储结构。
--
-- 定位：详情页数据是「供应侧内容透传」——结构高度嵌套、字段随携程/Trip.com 供应侧迭代变化，
--       服务端不做业务裁决，只负责按 hotel_id 原样下发。因此：
--       1) 政策/描述/图片弹层等大块用 JSON 载荷列（TEXT）存储，避免为几十个嵌套字段建几十张表；
--       2) 相册按「酒店上传 / 用户上传」分类拆行，便于按类刷新与计数；
--       3) 只读数据，无乐观锁、无状态机。
--
-- DDL 必须是 MySQL 8 与 H2(MySQL mode) 的交集：不加 IF NOT EXISTS，不用 MySQL 专有语法。
-- JSON 载荷用 MEDIUMTEXT 存：供应侧详情单块 JSON 实测可超过 64KB（TEXT 上限），
-- 种子（V908）里 image_pop_json 单值 >64KB，TEXT 会报 Data too long。
-- MEDIUMTEXT 上限 16MB；H2 2.x 在 MySQL 兼容模式下同样支持 MEDIUMTEXT（映射为 CLOB）。

-- 酒店详情页主表：hotelPolicyInfo / hotelDescriptionInfo / hotelImagePop / hotelTopImage /
--   placeInfoList / lowCarbonInfo / dsaInfo / grayHitVersion 八大块。
-- 各 JSON 载荷列与原响应 data.<块名> 一一对应，缺省为 NULL 表示供应侧未提供该块。
CREATE TABLE hotel_details (
  hotel_id VARCHAR(32) NOT NULL PRIMARY KEY,
  -- 政策信息（checkInAndOut/guestLimit/childPolicy/cribAndExtraBed/breakfast/deposit/pet/
  --   serviceAnimal/ageLimit/credit/recommendKeys/japanSpaHotelPolicyInfo 共 12 个子块），JSON
  policy_info_json MEDIUMTEXT,
  -- 酒店描述（sectionList/needTranslate/videoUrl/image/description/lables/propertyHostInfo），JSON
  description_info_json MEDIUMTEXT,
  -- 图片弹层（hotelProvide/userProvide/hotelExtraInfo），JSON
  image_pop_json MEDIUMTEXT,
  -- 顶部图（total/imgUrlList/hotelImageCountTitle），JSON
  top_image_json MEDIUMTEXT,
  -- 周边交通/景点 POI 列表（placeInfoList），JSON
  place_info_list_json MEDIUMTEXT,
  -- 低碳信息（lowCarbonInfo，descLists 可为 null），JSON
  low_carbon_info_json MEDIUMTEXT,
  -- DSA 合规信息（dsaInfo，通常为 {}），JSON
  dsa_info_json MEDIUMTEXT,
  -- 灰度命中版本（如 TARGET），标量冗余便于灰度判断与排障
  gray_hit_version VARCHAR(32),
  created_at BIGINT NOT NULL,
  updated_at BIGINT NOT NULL
);

-- 酒店相册表：getHotelAlbum 返回 hotelAlbumList，按「酒店上传(1)/用户上传(2)」拆行。
-- img_tab_list_json 存该分类下的 imgTabList 数组（含分类 tab 与图片列表）。
CREATE TABLE hotel_albums (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  hotel_id VARCHAR(32) NOT NULL,
  -- 1 = 酒店上传，2 = 用户上传（对应 hotelAlbumList[].categoryType）
  category_type INT NOT NULL,
  -- 分类展示名（供应侧原文：酒店上傳 / 用戶上傳）
  category_name VARCHAR(64),
  -- 该分类图片总数（供应侧口径）
  total INT,
  -- 该分类下的 imgTabList 数组，JSON
  img_tab_list_json MEDIUMTEXT NOT NULL,
  sort_no INT NOT NULL DEFAULT 0,
  created_at BIGINT NOT NULL,
  updated_at BIGINT NOT NULL,
  CONSTRAINT uk_hotel_album UNIQUE (hotel_id, category_type)
);

CREATE INDEX idx_hotel_albums_hotel ON hotel_albums(hotel_id);
