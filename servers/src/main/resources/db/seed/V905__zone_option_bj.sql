-- 补齐非深圳商圈选项。
-- 背景：V900 种子的 88210031（北京王府井半岛酒店）zone_code = BJ_WANGFUJING，
-- 但 V902/V904 只登记了深圳商圈，导致 ZONE 组选项计数合计 = 34，比 totalCount = 35 少 1
-- （该酒店任何商圈都点不到，一旦按商圈筛选必然消失）。
-- 注意：北京酒店没有 star/score 数据，STAR 组合计仍会少 1，这是数据缺失而非选项缺口，
-- 前端不渲染「未知星级」选项，符合「缺失不补假数据」的约定。

INSERT INTO hotel_filter_options (group_code, option_code, option_name, option_name_en, min_value, max_value, sort_no)
VALUES ('ZONE', 'BJ_WANGFUJING', '王府井', 'Wangfujing', NULL, NULL, 170);
