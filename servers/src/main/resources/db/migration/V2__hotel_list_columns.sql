-- 酒店列表页（契约 §5.10）所需的展示位与筛选维度字段。
-- 说明：
--   1) 全部为 NULLABLE：供应侧不一定提供，缺失时前端按契约「不渲染该区块」降级，禁止补 0 或假文案。
--   2) DDL 必须是 MySQL 8 与 H2(MySQL mode) 的交集：不加 IF NOT EXISTS，不用 MySQL 专有语法。
--   3) 金额口径仍为「CNY 分」；原币种与原值另存 source_* 两列，便于对账与溯源。

-- 展示位
ALTER TABLE hotels ADD COLUMN star TINYINT;
ALTER TABLE hotels ADD COLUMN score DECIMAL(3,1);
ALTER TABLE hotels ADD COLUMN score_label VARCHAR(32);
ALTER TABLE hotels ADD COLUMN review_count INT;
ALTER TABLE hotels ADD COLUMN image_url VARCHAR(512);
ALTER TABLE hotels ADD COLUMN position_desc VARCHAR(256);

-- 筛选维度：城市 / 商圈
ALTER TABLE hotels ADD COLUMN city_code VARCHAR(32);
ALTER TABLE hotels ADD COLUMN city_name VARCHAR(64);
ALTER TABLE hotels ADD COLUMN city_name_en VARCHAR(64);
ALTER TABLE hotels ADD COLUMN zone_code VARCHAR(32);
ALTER TABLE hotels ADD COLUMN zone_name VARCHAR(128);

-- 距离/地图（WGS84，用于后续「距口岸 x 公里」排序）
ALTER TABLE hotels ADD COLUMN latitude DECIMAL(10,6);
ALTER TABLE hotels ADD COLUMN longitude DECIMAL(10,6);

-- 原币种溯源：样本来自供应侧 HKD 报价，nightly_minor 是折算后的 CNY 分
ALTER TABLE hotels ADD COLUMN source_currency CHAR(3);
ALTER TABLE hotels ADD COLUMN source_nightly_minor BIGINT;

-- 划线原价（促销前价格，CNY 分）；无促销时为 NULL，前端不渲染删除线
ALTER TABLE hotels ADD COLUMN delete_total_minor BIGINT;

CREATE INDEX idx_hotels_city ON hotels(city_code);
CREATE INDEX idx_hotels_zone ON hotels(zone_code);
CREATE INDEX idx_hotels_price ON hotels(nightly_minor);

-- 筛选框定义：一组筛选项 + 其取值域，由服务端下发，前端不硬编码。
-- filter_type = ENUM（离散取值，如商圈/星级）| RANGE（区间，如价格/评分）
CREATE TABLE hotel_filter_groups (
  group_code VARCHAR(32) NOT NULL PRIMARY KEY,
  group_name VARCHAR(64) NOT NULL,
  group_name_en VARCHAR(64),
  filter_type VARCHAR(16) NOT NULL,
  multi_select TINYINT NOT NULL DEFAULT 1,
  sort_no INT NOT NULL
);

-- 单个筛选项。ENUM 用 option_code 匹配业务字段；RANGE 用 [min_value, max_value) 闭开区间，
-- 两端可空表示无界。数值统一存「最小单位」：价格用 CNY 分，评分用 10 倍整数（9.5 → 95）。
CREATE TABLE hotel_filter_options (
  group_code VARCHAR(32) NOT NULL,
  option_code VARCHAR(64) NOT NULL,
  option_name VARCHAR(128) NOT NULL,
  option_name_en VARCHAR(128),
  min_value BIGINT,
  max_value BIGINT,
  sort_no INT NOT NULL,
  PRIMARY KEY (group_code, option_code)
);
