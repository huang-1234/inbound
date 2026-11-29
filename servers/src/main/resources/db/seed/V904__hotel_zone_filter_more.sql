-- 商圈筛选项补齐：本批数据引入 9 个新商圈，ZONE 组由 7 项扩到 16 项。
-- sort_no 按「该商圈酒店数」降序全量重排（数量相同按名称），让热门商圈排在前面；已有 7 项的 code 不变。

INSERT INTO hotel_filter_options (group_code, option_code, option_name, option_name_en, min_value, max_value, sort_no)
VALUES
       ('ZONE', 'SZ_CBD', '会展中心/CBD', 'Convention Center / CBD', NULL, NULL, 0),
       ('ZONE', 'SZ_DAMEISHA', '大梅沙海滨公园/小梅沙海滨乐园', 'Dameisha / Xiaomeisha Beach', NULL, NULL, 0),
       ('ZONE', 'SZ_BAOAN_QIANHAI', '宝安中心区/前海', 'Bao''an Center / Qianhai', NULL, NULL, 0),
       ('ZONE', 'SZ_NORTH_STATION', '深圳北站地区', 'Shenzhen North Station', NULL, NULL, 0),
       ('ZONE', 'SZ_SUNGANG', '笋岗/八卦岭', 'Sungang / Bagualing', NULL, NULL, 0),
       ('ZONE', 'SZ_SHAJING', '沙井/松岗', 'Shajing / Songgang', NULL, NULL, 0),
       ('ZONE', 'SZ_CONVENTION', '深圳国际会展中心商圈', 'Shenzhen World Exhibition Center', NULL, NULL, 0),
       ('ZONE', 'SZ_SHEKOU', '深圳湾口岸/蛇口', 'Shenzhen Bay Port / Shekou', NULL, NULL, 0),
       ('ZONE', 'SZ_LONGGANG', '龙岗中心区/大运新城', 'Longgang Center / Universiade', NULL, NULL, 0);

-- 全量重排 sort_no：10,20,30…
UPDATE hotel_filter_options SET sort_no = 10 WHERE group_code='ZONE' AND option_code='SZ_LUOHU';  -- 罗湖口岸/火车站（6 家）
UPDATE hotel_filter_options SET sort_no = 20 WHERE group_code='ZONE' AND option_code='SZ_CBD';  -- 会展中心/CBD（5 家）
UPDATE hotel_filter_options SET sort_no = 30 WHERE group_code='ZONE' AND option_code='SZ_HQB';  -- 华强北商业区（3 家）
UPDATE hotel_filter_options SET sort_no = 40 WHERE group_code='ZONE' AND option_code='SZ_DXC';  -- 大学城/西丽动物园（2 家）
UPDATE hotel_filter_options SET sort_no = 50 WHERE group_code='ZONE' AND option_code='SZ_DAMEISHA';  -- 大梅沙海滨公园/小梅沙海滨乐园（2 家）
UPDATE hotel_filter_options SET sort_no = 60 WHERE group_code='ZONE' AND option_code='SZ_BAOAN_QIANHAI';  -- 宝安中心区/前海（2 家）
UPDATE hotel_filter_options SET sort_no = 70 WHERE group_code='ZONE' AND option_code='SZ_NORTH_STATION';  -- 深圳北站地区（2 家）
UPDATE hotel_filter_options SET sort_no = 80 WHERE group_code='ZONE' AND option_code='SZ_HUANGGANG';  -- 皇岗口岸/福田口岸（2 家）
UPDATE hotel_filter_options SET sort_no = 90 WHERE group_code='ZONE' AND option_code='SZ_SUNGANG';  -- 笋岗/八卦岭（2 家）
UPDATE hotel_filter_options SET sort_no = 100 WHERE group_code='ZONE' AND option_code='SZ_MIXC';  -- 万象城/京基100（2 家）
UPDATE hotel_filter_options SET sort_no = 110 WHERE group_code='ZONE' AND option_code='SZ_DONGMEN';  -- 东门商业区（1 家）
UPDATE hotel_filter_options SET sort_no = 120 WHERE group_code='ZONE' AND option_code='SZ_SHAJING';  -- 沙井/松岗（1 家）
UPDATE hotel_filter_options SET sort_no = 130 WHERE group_code='ZONE' AND option_code='SZ_WINDOW_WORLD';  -- 世界之窗/欢乐谷（1 家）
UPDATE hotel_filter_options SET sort_no = 140 WHERE group_code='ZONE' AND option_code='SZ_CONVENTION';  -- 深圳国际会展中心商圈（1 家）
UPDATE hotel_filter_options SET sort_no = 150 WHERE group_code='ZONE' AND option_code='SZ_SHEKOU';  -- 深圳湾口岸/蛇口（1 家）
UPDATE hotel_filter_options SET sort_no = 160 WHERE group_code='ZONE' AND option_code='SZ_LONGGANG';  -- 龙岗中心区/大运新城（1 家）
