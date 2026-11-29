-- 单币种改造（契约 v2.0）：移除全部汇率与多币种存储。
-- 背景：本服务只处理人民币（CNY 分），换汇由上游报价系统与支付网关负责。
-- 旧的「锁定汇率 → 折算展示/支付金额 → 退款三口径」逻辑整体删除。
--
-- 版本号用 906 而不是 3 的原因：Flyway 按版本号顺序执行，种子（V900/V901/V903）里仍有
-- 对 fx_rates 与多币种列的 INSERT；若 DROP 放在 V3（先于种子执行），新库会在 V900 处
-- 因「表/列不存在」而失败。906 > 904 保证「先插入、后删除」，新旧库都能按序通过，
-- 且不触碰任何已执行迁移的 checksum。

DROP TABLE IF EXISTS fx_rates;

-- hotels：原币溯源字段（样本 HKD 报价的原始值），折算后的 CNY 分仍保留在 nightly_minor 等列
ALTER TABLE hotels DROP COLUMN source_currency;
ALTER TABLE hotels DROP COLUMN source_nightly_minor;

-- quotes：展示币种与汇率三件套
ALTER TABLE quotes DROP COLUMN display_currency;
ALTER TABLE quotes DROP COLUMN currency;
ALTER TABLE quotes DROP COLUMN rate_id;
ALTER TABLE quotes DROP COLUMN rate;
ALTER TABLE quotes DROP COLUMN locked_at;

-- orders：展示/支付/对账三套币种与汇率快照
ALTER TABLE orders DROP COLUMN display_currency;
ALTER TABLE orders DROP COLUMN pay_currency;
ALTER TABLE orders DROP COLUMN total_currency;
ALTER TABLE orders DROP COLUMN pay_amount_minor;
ALTER TABLE orders DROP COLUMN fx_rate_id;
ALTER TABLE orders DROP COLUMN fx_rate;
ALTER TABLE orders DROP COLUMN fx_locked_at;

-- order_amounts：币种列恒为 CNY，金额本身在 amount_minor
ALTER TABLE order_amounts DROP COLUMN currency;
ALTER TABLE order_amounts DROP COLUMN fx_rate_id;

-- payments：回调原始币种列删除；PaymentService 校验逻辑改为只接受常量 CNY
ALTER TABLE payments DROP COLUMN currency;

-- refunds：退款三口径收敛为 refund_cny_minor
ALTER TABLE refunds DROP COLUMN refund_display_minor;
ALTER TABLE refunds DROP COLUMN display_currency;
ALTER TABLE refunds DROP COLUMN pay_amount_minor;
ALTER TABLE refunds DROP COLUMN pay_currency;
ALTER TABLE refunds DROP COLUMN fx_rate_id;
ALTER TABLE refunds DROP COLUMN fx_mode;
