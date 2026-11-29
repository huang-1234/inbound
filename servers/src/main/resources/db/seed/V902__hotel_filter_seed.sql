-- 筛选框定义种子：4 组（商圈 / 星级 / 每晚价格 / 评分）。
-- 口径：
--   ENUM 组用 option_code 直接匹配 hotels 上的业务字段（zone_code / star）。
--   RANGE 组用 [min_value, max_value) 闭开区间，两端可空表示无界；价格单位为 CNY 分，评分为 10 倍整数。

INSERT INTO hotel_filter_groups (group_code, group_name, group_name_en, filter_type, multi_select, sort_no)
VALUES ('ZONE',  '商圈',     'Area',            'ENUM',  1, 10),
       ('STAR',  '酒店星级', 'Hotel star',      'ENUM',  1, 20),
       ('PRICE', '每晚价格', 'Price per night', 'RANGE', 0, 30),
       ('SCORE', '住客评分', 'Guest rating',    'RANGE', 0, 40);

-- 商圈：option_code 与 hotels.zone_code 一一对应（7 个商圈，均来自供应侧 zoneNames）
INSERT INTO hotel_filter_options (group_code, option_code, option_name, option_name_en, min_value, max_value, sort_no)
VALUES ('ZONE', 'SZ_LUOHU',         '罗湖口岸/火车站',        'Luohu Port / Railway Station',       NULL, NULL, 10),
       ('ZONE', 'SZ_DONGMEN',       '东门商业区',             'Dongmen',                            NULL, NULL, 20),
       ('ZONE', 'SZ_HQB',           '华强北商业区',           'Huaqiangbei',                         NULL, NULL, 30),
       ('ZONE', 'SZ_MIXC',          '万象城/京基100',         'MixC / KK100',                        NULL, NULL, 40),
       ('ZONE', 'SZ_HUANGGANG',     '皇岗口岸/福田口岸',      'Huanggang Port / Futian Port',        NULL, NULL, 50),
       ('ZONE', 'SZ_DXC',           '大学城/西丽动物园',      'University Town / Xili Zoo',          NULL, NULL, 60),
       ('ZONE', 'SZ_WINDOW_WORLD',  '世界之窗/欢乐谷',        'Window of the World / Happy Valley',  NULL, NULL, 70);

-- 星级：option_code = 星级数字，与 hotels.star 对应
INSERT INTO hotel_filter_options (group_code, option_code, option_name, option_name_en, min_value, max_value, sort_no)
VALUES ('STAR', '5', '五星/豪华', '5-star / Luxury', NULL, NULL, 10),
       ('STAR', '4', '四星/高档', '4-star / Upscale', NULL, NULL, 20),
       ('STAR', '3', '三星/舒适', '3-star / Comfort', NULL, NULL, 30);

-- 每晚价格（CNY 分）：<300 / 300–500 / 500–1000 / ≥1000
INSERT INTO hotel_filter_options (group_code, option_code, option_name, option_name_en, min_value, max_value, sort_no)
VALUES ('PRICE', 'PRICE_LT300',     '¥300 以下',   'Under ¥300',   NULL,    30000, 10),
       ('PRICE', 'PRICE_300_500',   '¥300–500',    '¥300–500',     30000,   50000, 20),
       ('PRICE', 'PRICE_500_1000',  '¥500–1000',   '¥500–1000',    50000,  100000, 30),
       ('PRICE', 'PRICE_GE1000',    '¥1000 以上',  '¥1000 and up', 100000,  NULL,  40);

-- 住客评分：min_value 为下限（9.5 → 95）
INSERT INTO hotel_filter_options (group_code, option_code, option_name, option_name_en, min_value, max_value, sort_no)
VALUES ('SCORE', 'SCORE_GE95', '9.5 分及以上', '9.5 and above', 95, NULL, 10),
       ('SCORE', 'SCORE_GE90', '9.0 分及以上', '9.0 and above', 90, NULL, 20);
