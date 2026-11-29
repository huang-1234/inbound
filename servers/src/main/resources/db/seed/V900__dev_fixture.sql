-- Seed data for local development / integration tests.
-- 仅在 flyway.locations 含 classpath:db/seed 时执行（test / dev）；生产不含该目录。
-- 约定：V900 及以上版本号保留给本地种子数据，生产迁移使用 V2–V899。
INSERT INTO hotels (hotel_id, name_original, address_original, name_en, phone_intl, timezone, accepts_foreign_guest, allowed_doc_types, nightly_minor, tax_per_night_minor)
VALUES ('88210031', '北京王府井半岛酒店', '北京市东城区金宝街67号', 'The Peninsula Beijing', '+86-10-65128888', 'Asia/Shanghai', 1, 'PASSPORT,HKMO_PERMIT,TW_PERMIT', 56800, 4928);

-- 仅接待内宾的酒店，用于验证「涉外资质」过滤（§6.1）
INSERT INTO hotels (hotel_id, name_original, address_original, name_en, phone_intl, timezone, accepts_foreign_guest, allowed_doc_types, nightly_minor, tax_per_night_minor)
VALUES ('88210032', '北京内宾招待所', '北京市西城区某街1号', 'Domestic Guest House', '+86-10-65000000', 'Asia/Shanghai', 0, 'ID_CARD', 20000, 1000);

INSERT INTO fx_rates (rate_id, base_currency, quote_currency, rate, source, locked_at, valid_until)
VALUES ('fx_001', 'CNY', 'USD', 7.210000, 'dev-fixture', 1764000000000, 1999999999999);

INSERT INTO cancel_policies (policy_id, version, rules_json, deadline_rule, timezone)
VALUES ('cp_8821', 3, '[{"penaltyType":"FREE","beforeHours":48,"feeMinor":0,"feeCurrency":"CNY"},{"penaltyType":"FIXED","beforeHours":0,"feeMinor":56800,"feeCurrency":"CNY"}]', 'HOTEL_LOCAL_DAY_18:00', 'Asia/Shanghai');

INSERT INTO terms_versions (version, scene, lang, effective_at, approved_by, status)
VALUES ('cn-2026-11-01', 'BOOKING', 'zh-CN', 1761907200000, 'legal-cn-01', 'ACTIVE'),
       ('cn-2026-11-01', 'BOOKING', 'en-US', 1761907200000, 'legal-en-01', 'ACTIVE');

INSERT INTO terms_sections (version, lang, section_code, content)
VALUES ('cn-2026-11-01', 'zh-CN', 'CANCEL_POLICY', '酒店当地时间入住日 18:00 前可免费取消，之后收取首晚房费作为取消费。'),
       ('cn-2026-11-01', 'zh-CN', 'REFUND_RULE', '退款按原支付币种原额原路退回，预计 7~15 个工作日到账。'),
       ('cn-2026-11-01', 'en-US', 'CANCEL_POLICY', 'Free cancellation until 18:00 hotel local time on the check-in day; afterwards one night rate applies.'),
       ('cn-2026-11-01', 'en-US', 'REFUND_RULE', 'Refunds are returned in the original payment currency and may take 7 to 15 business days.');
