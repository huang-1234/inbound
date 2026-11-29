-- 酒店列表页种子：12 家深圳涉外酒店，来源 20261127/interface-contract/hotel-list.json
-- 覆盖字段：列表卡片展示位（图/评分/星级/评价数/商圈/亮点）+ 筛选维度（商圈/星级/价格/评分）。
-- 币种口径：样本为 HKD 报价，nightly_minor 等已折算为 CNY 分；v2.0 起不再保留原币溯源列。
--           nightly_minor / tax_per_night_minor / delete_total_minor 的 CNY 分按 1 HKD = 0.92 CNY 折算（与 fx_hkd 同口径，非实时汇率）。
-- 文字口径：name_original / address_original 为供应侧原文（繁体），不做简繁转换，避免与酒店确认单不一致；
--           score_label 是面向 zh-CN 的展示文案，按源码值逐条映射为简体。
-- 缺失字段：phone_intl 在源码中无值，保持 NULL，不编造。

INSERT INTO fx_rates (rate_id, base_currency, quote_currency, rate, source, locked_at, valid_until)
VALUES ('fx_hkd', 'CNY', 'HKD', 1.086957, 'dev-fixture', 1764000000000, 1999999999999);

INSERT INTO hotels (hotel_id, name_original, address_original, name_en, phone_intl, timezone,
                    accepts_foreign_guest, allowed_doc_types, nightly_minor, tax_per_night_minor,
                    star, score, score_label, review_count, image_url, position_desc,
                    city_code, city_name, city_name_en, zone_code, zone_name,
                    latitude, longitude, delete_total_minor)
VALUES
('123833257', '洲曼酒店（深圳羅湖東門老街店）', '東門商業區', 'Shenzhen Zhouman Hotel', NULL, 'Asia/Shanghai', 1, 'PASSPORT,HKMO_PERMIT,TW_PERMIT', 27324, 1564,
 4, 9.6, '极好', 7850, 'https://ak-d.tripcdn.com/images/1mc2e12000sxk38xo5999_R_300_600_R5_Q50_D.jpg?proc=crop/w_1182,h_1773,x_593,y_0,5EB4', '鄰近深圳羅湖口岸 | 深圳萬象城（羅湖店）',
 'SZ', '深圳', 'Shenzhen', 'SZ_DONGMEN', '东门商业区',
 22.557871, 114.115256, 42228),
('100589920', '深圳福田皇崗城際酒店', '皇崗口岸/福田口岸', 'IntercityHotel Shenzhen Futian Huanggang', NULL, 'Asia/Shanghai', 1, 'PASSPORT,HKMO_PERMIT,TW_PERMIT', 85836, 5060,
 4, 9.7, '极好', 17517, 'https://ak-d.tripcdn.com/images/1mc2y12000atshaf08D16_R_300_600_R5_Q50_D.jpg?proc=crop/w_850,h_1275,x_456,y_5,99E7', '鄰近深圳會展中心 | 福田站',
 'SZ', '深圳', 'Shenzhen', 'SZ_HUANGGANG', '皇岗口岸/福田口岸',
 22.526283, 114.05527, NULL),
('423089', '青木·影音｜AESTHETIC·DESIGNER拾光輕奢逸居（深圳萬象城店）', '萬象城/京基100', 'Aoki · Audiovisual | AESTHETICDESIGNER Light Luxury Residence (Shenzhen MixC Store)', NULL, 'Asia/Shanghai', 1, 'PASSPORT,HKMO_PERMIT,TW_PERMIT', 25392, 1472,
 3, 9.4, '非常好', 21260, 'https://ak-d.tripcdn.com/images/1mc1e12000m78qjhd13DB_R_300_600_R5_Q50_D.jpg?proc=crop/w_1135,h_1702,x_78,y_0,F5BC', '鄰近深圳萬象城（羅湖店） | 東門老街',
 'SZ', '深圳', 'Shenzhen', 'SZ_MIXC', '万象城/京基100',
 22.552299, 114.105945, 27600),
('70797786', '深圳東門希爾頓歡朋酒店', '羅湖口岸/火車站', 'Hampton by Hilton Shenzhen Dongmen', NULL, 'Asia/Shanghai', 1, 'PASSPORT,HKMO_PERMIT,TW_PERMIT', 55384, 3404,
 4, 9.4, '非常好', 10225, 'https://ak-d.tripcdn.com/images/0205o120008clq44e8B8E_R_300_600_R5_Q50_D.jpg?proc=crop/w_4514,h_6771,x_1,y_0,985C', '鄰近深圳羅湖口岸 | 東門步行街',
 'SZ', '深圳', 'Shenzhen', 'SZ_LUOHU', '罗湖口岸/火车站',
 22.545696, 114.118636, 57776),
('133666062', '深圳羅湖東門老街美侖酒店', '萬象城/京基100', 'Shenzhen Luohu Dongmen Old Street Madison Hotel', NULL, 'Asia/Shanghai', 1, 'PASSPORT,HKMO_PERMIT,TW_PERMIT', 33304, 1932,
 4, 9.4, '非常好', 818, 'https://ak-d.tripcdn.com/images/1mc3s12000sapvxsl3BE6_R_300_600_R5_Q50_D.jpg?proc=crop/w_4543,h_6815,x_228,y_0,9CD5', '鄰近深圳萬象城（羅湖店） | 東門老街',
 'SZ', '深圳', 'Shenzhen', 'SZ_MIXC', '万象城/京基100',
 22.547356, 114.105878, 58420),
('114945873', '深圳南山香格里拉酒店', '深圳世界之窗/深圳歡樂谷', 'Shangri-La Nanshan, Shenzhen', NULL, 'Asia/Shanghai', 1, 'PASSPORT,HKMO_PERMIT,TW_PERMIT', 236532, 38916,
 5, 9.5, '非常好', 4367, 'https://ak-d.tripcdn.com/images/1mc6f12000syzmq8z69AC_R_300_600_R5_Q50_D.jpg?proc=crop/w_6336,h_9504,x_0,y_0,F2E3', '鄰近深圳灣萬象城 | 深圳世界之窗',
 'SZ', '深圳', 'Shenzhen', 'SZ_WINDOW_WORLD', '世界之窗/欢乐谷',
 22.52741, 113.965746, NULL),
('114658239', '深圳福田華強北希爾頓歡朋酒店', '華強北商業區', 'Hampton by Hilton Shenzhen Futian Huaqiangbei', NULL, 'Asia/Shanghai', 1, 'PASSPORT,HKMO_PERMIT,TW_PERMIT', 85836, 5152,
 4, 9.7, '极好', 13184, 'https://ak-d.tripcdn.com/images/1mc2h12000cndco9w55DA_R_300_600_R5_Q50_D.jpg?proc=crop/w_3372,h_5058,x_2139,y_0,B11A', '華強北商業區 | 鄰近華強北地鐵站',
 'SZ', '深圳', 'Shenzhen', 'SZ_HQB', '华强北商业区',
 22.547341, 114.086072, 95956),
('425224', '深圳彭年萬麗酒店', '羅湖口岸/火車站', 'Renaissance Shenzhen Luohu Hotel', NULL, 'Asia/Shanghai', 1, 'PASSPORT,HKMO_PERMIT,TW_PERMIT', 68264, 11316,
 5, 9.2, '很好', 8851, 'https://ak-d.tripcdn.com/images/0204l120008lwpixcF78E_R_300_600_R5_Q50_D.jpg?proc=crop/w_2096,h_3145,x_1783,y_0,D1FC', '鄰近深圳羅湖口岸 | 東門老街',
 'SZ', '深圳', 'Shenzhen', 'SZ_LUOHU', '罗湖口岸/火车站',
 22.543678, 114.117564, 128340),
('136010605', '深圳南山大學城CitiGO歡閣酒店', '大學城/西麗動物園', 'CitiGO Hotel Shenzhen Nanshan University Town', NULL, 'Asia/Shanghai', 1, 'PASSPORT,HKMO_PERMIT,TW_PERMIT', 49220, 2944,
 4, 9.8, '完美', 100, 'https://ak-d.tripcdn.com/images/1mc1y12000tyv39ogB77B_R_300_600_R5_Q50_D.jpg?proc=crop/w_1134,h_1701,x_687,y_0,F511', '鄰近大學城地鐵站 | 深圳野生動物園',
 'SZ', '深圳', 'Shenzhen', 'SZ_DXC', '大学城/西丽动物园',
 22.589327, 113.961784, NULL),
('131307689', '五洲體育中心酒店', '華強北商業區', 'Wuzhou Sports Center Hotel', NULL, 'Asia/Shanghai', 1, 'PASSPORT,HKMO_PERMIT,TW_PERMIT', 78108, 4692,
 5, 9.5, '非常好', 2940, 'https://ak-d.tripcdn.com/images/1mc2812000r3rxu145896_R_300_600_R5_Q50_D.jpg?proc=crop/w_1366,h_2049,x_855,y_1,E08C', '鄰近深圳市體育中心-體育館 | 深圳市體育中心體育場',
 'SZ', '深圳', 'Shenzhen', 'SZ_HQB', '华强北商业区',
 22.559927, 114.083203, NULL),
('29972589', '深圳南山博林天瑞喜來登酒店', '大學城/西麗動物園', 'Sheraton Shenzhen Nanshan', NULL, 'Asia/Shanghai', 1, 'PASSPORT,HKMO_PERMIT,TW_PERMIT', 123464, 20424,
 5, 9.5, '非常好', 5265, 'https://ak-d.tripcdn.com/images/1mc4012000t93mawn52D1_R_300_600_R5_Q50_D.jpg?proc=crop/w_2001,h_3002,x_905,y_0,BA94', '鄰近深圳大學城 | 深圳野生動物園',
 'SZ', '深圳', 'Shenzhen', 'SZ_DXC', '大学城/西丽动物园',
 22.585876, 113.96727, 211600),
('34998429', '深圳INNOGO楹諾酒店（羅湖口岸店）', '羅湖口岸/火車站', 'Innogo Hotel Shenzhen (LuoHu Port)', NULL, 'Asia/Shanghai', 1, 'PASSPORT,HKMO_PERMIT,TW_PERMIT', 35328, 2116,
 4, 9.5, '非常好', 9462, 'https://ak-d.tripcdn.com/images/020141200098lw9auB99C_R_300_600_R5_Q50_D.jpg?proc=crop/w_4037,h_6250,x_144,y_64,76D7', '鄰近深圳羅湖口岸 | 金光華廣場',
 'SZ', '深圳', 'Shenzhen', 'SZ_LUOHU', '罗湖口岸/火车站',
 22.536751, 114.112696, 60812);

-- 既有种子补城市/商圈（名称与价格沿用 V900，不覆盖）
UPDATE hotels SET city_code='BJ', city_name='北京', city_name_en='Beijing', zone_code='BJ_WANGFUJING', zone_name='王府井' WHERE hotel_id='88210031';
UPDATE hotels SET city_code='BJ', city_name='北京', city_name_en='Beijing' WHERE hotel_id='88210032';
