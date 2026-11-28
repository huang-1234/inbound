-- Inbound hotel trade schema. MySQL 8 / H2(MySQL mode) compatible.
-- Charset/collation: utf8mb4 in MySQL; H2 uses UTF-16 internally.
--
-- 由 Flyway 管理（baseline 迁移）。表结构变更禁止再改本文件，必须新增 V{n}__xxx.sql。
-- 语法必须是 MySQL 8 与 H2(MySQL mode) 的交集：禁止 IF NOT EXISTS（MySQL 8 不支持
-- CREATE INDEX），禁止 MariaDB/H2 专有语法。
-- 存量库（已有表但无 flyway 历史）靠 baseline-on-migrate + baseline-version=1 跳过本迁移，
-- 不靠 IF NOT EXISTS 兜底。

CREATE TABLE hotels (
  hotel_id VARCHAR(32) NOT NULL PRIMARY KEY,
  name_original VARCHAR(256) NOT NULL,
  address_original VARCHAR(512) NOT NULL,
  name_en VARCHAR(256),
  phone_intl VARCHAR(64),
  timezone VARCHAR(48) NOT NULL,
  accepts_foreign_guest TINYINT NOT NULL DEFAULT 1,
  allowed_doc_types VARCHAR(128) NOT NULL,
  nightly_minor BIGINT NOT NULL,
  tax_per_night_minor BIGINT NOT NULL
);

CREATE TABLE fx_rates (
  rate_id VARCHAR(64) NOT NULL PRIMARY KEY,
  base_currency CHAR(3) NOT NULL,
  quote_currency CHAR(3) NOT NULL,
  rate DECIMAL(18,6) NOT NULL,
  source VARCHAR(64) NOT NULL,
  locked_at BIGINT NOT NULL,
  valid_until BIGINT NOT NULL
);

CREATE TABLE cancel_policies (
  policy_id VARCHAR(64) NOT NULL,
  version INT NOT NULL,
  rules_json TEXT NOT NULL,
  deadline_rule VARCHAR(64) NOT NULL,
  timezone VARCHAR(48) NOT NULL,
  PRIMARY KEY (policy_id, version)
);

CREATE TABLE terms_versions (
  version VARCHAR(64) NOT NULL,
  scene VARCHAR(32) NOT NULL,
  lang VARCHAR(16) NOT NULL,
  effective_at BIGINT NOT NULL,
  approved_by VARCHAR(64) NOT NULL,
  status VARCHAR(16) NOT NULL,
  PRIMARY KEY (version, scene, lang)
);

CREATE TABLE terms_sections (
  version VARCHAR(64) NOT NULL,
  lang VARCHAR(16) NOT NULL,
  section_code VARCHAR(64) NOT NULL,
  content TEXT NOT NULL,
  PRIMARY KEY (version, lang, section_code)
);

CREATE TABLE quotes (
  quote_id VARCHAR(64) NOT NULL PRIMARY KEY,
  user_id BIGINT NOT NULL,
  hotel_id VARCHAR(32) NOT NULL,
  room_type_id VARCHAR(32) NOT NULL,
  check_in_at BIGINT NOT NULL,
  check_out_at BIGINT NOT NULL,
  guest_count INT NOT NULL,
  display_currency CHAR(3) NOT NULL,
  total_minor BIGINT NOT NULL,
  currency CHAR(3) NOT NULL,
  rate_id VARCHAR(64) NOT NULL,
  rate DECIMAL(18,6) NOT NULL,
  locked_at BIGINT NOT NULL,
  expire_at BIGINT NOT NULL,
  hold_token VARCHAR(64) NOT NULL,
  policy_id VARCHAR(64) NOT NULL,
  policy_version INT NOT NULL,
  terms_version VARCHAR(64) NOT NULL,
  created_at BIGINT NOT NULL
);

CREATE TABLE orders (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  order_no VARCHAR(64) NOT NULL UNIQUE,
  user_id BIGINT NOT NULL,
  hotel_id VARCHAR(32) NOT NULL,
  room_type_id VARCHAR(32) NOT NULL,
  status VARCHAR(24) NOT NULL,
  version INT NOT NULL DEFAULT 0,
  quote_id VARCHAR(64) NOT NULL,
  check_in_at BIGINT NOT NULL,
  check_out_at BIGINT NOT NULL,
  hotel_tz VARCHAR(48) NOT NULL,
  display_tz VARCHAR(48) NOT NULL,
  display_lang VARCHAR(16) NOT NULL,
  display_currency CHAR(3) NOT NULL,
  pay_currency CHAR(3) NOT NULL,
  total_amount_minor BIGINT NOT NULL,
  total_currency CHAR(3) NOT NULL,
  pay_amount_minor BIGINT NOT NULL,
  fx_rate_id VARCHAR(64) NOT NULL,
  fx_rate DECIMAL(18,6) NOT NULL,
  fx_locked_at BIGINT NOT NULL,
  terms_version VARCHAR(64) NOT NULL,
  accepted_lang VARCHAR(16) NOT NULL,
  cancel_policy_version INT NOT NULL,
  paid_at BIGINT,
  created_at BIGINT NOT NULL,
  updated_at BIGINT NOT NULL
);

CREATE INDEX idx_orders_user_created ON orders(user_id, created_at);
CREATE INDEX idx_orders_status_created ON orders(status, created_at);

CREATE TABLE order_guests (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  order_id BIGINT NOT NULL,
  given_name VARCHAR(128) NOT NULL,
  surname VARCHAR(128) NOT NULL,
  doc_type VARCHAR(24) NOT NULL,
  doc_no_enc VARBINARY(512),
  doc_no_hash VARCHAR(64) NOT NULL,
  doc_no_mask VARCHAR(64) NOT NULL,
  nationality CHAR(2) NOT NULL,
  issuing_country CHAR(2) NOT NULL,
  doc_expire_at BIGINT NOT NULL,
  is_primary TINYINT NOT NULL DEFAULT 0,
  CONSTRAINT uk_order_doc UNIQUE (order_id, doc_type, doc_no_hash)
);

CREATE TABLE order_amounts (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  order_id BIGINT NOT NULL,
  item_type VARCHAR(24) NOT NULL,
  amount_minor BIGINT NOT NULL,
  currency CHAR(3) NOT NULL,
  fx_rate_id VARCHAR(64),
  description_code VARCHAR(64) NOT NULL
);

CREATE TABLE order_snapshots (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  order_id BIGINT NOT NULL,
  snapshot_type VARCHAR(24) NOT NULL,
  payload_json TEXT NOT NULL,
  lang VARCHAR(16) NOT NULL,
  terms_version VARCHAR(64) NOT NULL,
  created_at BIGINT NOT NULL
);

CREATE TABLE order_events (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  order_id BIGINT NOT NULL,
  event_code VARCHAR(64) NOT NULL,
  params_json TEXT NOT NULL,
  at BIGINT NOT NULL
);

CREATE TABLE idempotency_keys (
  idempotency_key VARCHAR(64) NOT NULL,
  user_id BIGINT NOT NULL,
  scope VARCHAR(64) NOT NULL,
  request_hash VARCHAR(128) NOT NULL,
  response_json TEXT,
  status VARCHAR(16) NOT NULL,
  created_at BIGINT NOT NULL,
  expires_at BIGINT NOT NULL,
  CONSTRAINT uk_idem UNIQUE (scope, user_id, idempotency_key)
);

CREATE TABLE payments (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  pay_no VARCHAR(64) NOT NULL UNIQUE,
  order_no VARCHAR(64) NOT NULL,
  amount_minor BIGINT NOT NULL,
  currency CHAR(3) NOT NULL,
  paid_at BIGINT NOT NULL,
  raw_callback_json TEXT NOT NULL,
  created_at BIGINT NOT NULL
);

CREATE TABLE refunds (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  refund_no VARCHAR(64) NOT NULL UNIQUE,
  order_id BIGINT NOT NULL,
  user_id BIGINT NOT NULL,
  status VARCHAR(16) NOT NULL,
  version INT NOT NULL DEFAULT 0,
  penalty_minor BIGINT NOT NULL,
  refund_cny_minor BIGINT NOT NULL,
  refund_display_minor BIGINT NOT NULL,
  display_currency CHAR(3) NOT NULL,
  pay_amount_minor BIGINT NOT NULL,
  pay_currency CHAR(3) NOT NULL,
  fx_rate_id VARCHAR(64) NOT NULL,
  fx_mode VARCHAR(24) NOT NULL,
  cancel_reason_code VARCHAR(32) NOT NULL,
  requested_at BIGINT NOT NULL,
  updated_at BIGINT NOT NULL
);

CREATE TABLE refund_events (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  refund_id BIGINT NOT NULL,
  event_code VARCHAR(64) NOT NULL,
  params_json TEXT NOT NULL,
  at BIGINT NOT NULL
);

CREATE TABLE outbox_events (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  aggregate_type VARCHAR(32) NOT NULL,
  aggregate_id VARCHAR(64) NOT NULL,
  event_type VARCHAR(64) NOT NULL,
  payload_json TEXT NOT NULL,
  status VARCHAR(16) NOT NULL,
  attempts INT NOT NULL DEFAULT 0,
  created_at BIGINT NOT NULL,
  sent_at BIGINT
);
