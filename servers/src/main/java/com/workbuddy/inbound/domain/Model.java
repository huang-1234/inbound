package com.workbuddy.inbound.domain;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 领域模型集合：一组<b>无行为</b>的数据载体（贫血模型），只负责在
 * 「MySQL 行 ↔ 网关响应 ↔ 服务内部传递」之间搬运字段。
 * 业务规则一律不写在这里，而放在 {@code service/} 与
 * {@link OrderStateMachine}（状态迁移）、{@link CancelPolicyEngine}（罚金计算）中。
 *
 * <p><b>全文件字段口径约定</b>（跨层换算出错基本都源于破坏这几条）：
 * <ul>
 *   <li><b>金额</b>：一律 {@code long}，单位是<b>最小货币单位</b>（CNY 为“分”），禁止 {@code double}
 *       参与金额运算；字段名带 {@code Minor} 后缀即表示该口径。</li>
 *   <li><b>时间</b>：一律 {@code long}，单位是 <b>epoch 毫秒</b>；字段名带 {@code At} 后缀。
 *       时间点本身不带时区，时区语义靠配套的 {@code tz} 字段表达。</li>
 *   <li><b>币种</b>：一律 ISO-4217 三位大写（{@code CNY} / {@code USD}），不含符号、不做本地化格式化。</li>
 *   <li><b>ID</b>：内部主键是 {@code long id}；对外 ID（{@code orderNo} / {@code quoteId} /
 *       {@code refundNo} / {@code rateId}）一律 {@code String}，转换发生在 DTO 层（契约 §2.4）。</li>
 *   <li><b>version</b>：乐观锁版本号，每次写库 +1，作为 CAS 更新的 {@code WHERE} 条件（见并发章节）。</li>
 * </ul>
 *
 * <p><b>关于注释</b>：每个模型的 getter/setter 都是纯样板访问器（单行 {@code return} / 赋值，无逻辑），
 * 按项目约定不逐条注释；要看字段含义请读字段声明上的注释，那里写了单位、枚举取值与使用约束。
 */
public final class Model {
    private Model() {}

    /**
     * 酒店静态信息，对应 {@code hotels} 表，经 {@code gateway/SupplyGateway}
     * （当前实现 {@code DbSupplyGateway}）读取。
     *
     * <p>用途有三：询价前的准入判定、下单时的价格复核与证件类型校验、详情页的酒店快照。
     */
    public static class HotelInfo {
        /** 供应侧酒店 ID（字符串，跨系统不保证为数字，禁止当主键运算）。 */
        private String hotelId;
        /** 当地语言原始名称（酒店本国语言）；与 {@link #nameEn} 一起下发，由前端按语言切换，不用于搜索匹配。 */
        private String nameOriginal;
        /** 当地语言原始地址；用于酒店确认单与警务登记（境外住宿登记要求原文地址）。 */
        private String addressOriginal;
        /** 英文名称，{@code en-US} 场景的展示值与英文确认单用名。 */
        private String nameEn;
        /** 国际格式电话（带 {@code +} 国家码），客服外呼与紧急联系使用。 */
        private String phoneIntl;
        /** 酒店所在时区（IANA，如 {@code America/New_York}）；取消截止时间按此时区计算，不按用户时区。 */
        private String timezone;
        /** 是否接受外籍客人；{@code false} 时询价阶段即拒绝（{@code HOTEL_NOT_ELIGIBLE}），入境游场景的关键闸门。 */
        private boolean acceptsForeignGuest;
        /** 该酒店接受的证件类型白名单（{@code PASSPORT} / 港澳台居民来往内地通行证等，见契约 §3.4）；下单校验客人证件时必须命中。 */
        private List<String> allowedDocTypes = new ArrayList<>();
        /** 每晚房价，最小货币单位（CNY 分）。 */
        private long nightlyMinor;
        /** 每晚税费，最小货币单位（CNY 分）；与房价分开存是为了对账口径与供应商账单一致。 */
        private long taxPerNightMinor;

        public String getHotelId() { return hotelId; }
        public void setHotelId(String hotelId) { this.hotelId = hotelId; }
        public String getNameOriginal() { return nameOriginal; }
        public void setNameOriginal(String nameOriginal) { this.nameOriginal = nameOriginal; }
        public String getAddressOriginal() { return addressOriginal; }
        public void setAddressOriginal(String addressOriginal) { this.addressOriginal = addressOriginal; }
        public String getNameEn() { return nameEn; }
        public void setNameEn(String nameEn) { this.nameEn = nameEn; }
        public String getPhoneIntl() { return phoneIntl; }
        public void setPhoneIntl(String phoneIntl) { this.phoneIntl = phoneIntl; }
        public String getTimezone() { return timezone; }
        public void setTimezone(String timezone) { this.timezone = timezone; }
        public boolean isAcceptsForeignGuest() { return acceptsForeignGuest; }
        public void setAcceptsForeignGuest(boolean acceptsForeignGuest) { this.acceptsForeignGuest = acceptsForeignGuest; }
        public List<String> getAllowedDocTypes() { return allowedDocTypes; }
        public void setAllowedDocTypes(List<String> allowedDocTypes) { this.allowedDocTypes = allowedDocTypes; }
        public long getNightlyMinor() { return nightlyMinor; }
        public void setNightlyMinor(long nightlyMinor) { this.nightlyMinor = nightlyMinor; }
        public long getTaxPerNightMinor() { return taxPerNightMinor; }
        public void setTaxPerNightMinor(long taxPerNightMinor) { this.taxPerNightMinor = taxPerNightMinor; }
    }

    /**
     * 汇率记录，对应 {@code fx_rates} 表，经 {@code gateway/FxGateway}（{@code DbFxGateway}）读取，
     * 且只取 {@code valid_until > now} 的最新一条。
     *
     * <p><b>方向极易搞反</b>：本系统的 {@code rate} 语义是「<b>1 单位 quote 币种 = 多少 CNY</b>」，
     * 查询恒为 {@code base=CNY, quote=展示币种}。例如 {@code CNY/USD = 7.21} 表示 1 USD 折 7.21 CNY，
     * 因此 CNY 金额换展示币种是<b>除以</b> rate（见 {@code Money.exchange}）。
     */
    public static class FxRate {
        /** 汇率记录 ID，下单时写入订单，用于事后追溯“当时用的是哪一条汇率”。 */
        private String rateId;
        /** 基准币种，当前实现恒为 {@code CNY}（供应商报价基准）。 */
        private String base;
        /** 报价币种，即展示/支付币种。 */
        private String quote;
        /** 汇率值：1 quote 币种 = rate 个 base 币种；DECIMAL(18,6)，避免浮点误差。 */
        private BigDecimal rate;
        private long lockedAt;
        /** 该汇率的失效时点（epoch 毫秒）；查询时作为 {@code valid_until > now} 的过滤条件。 */
        private long validUntil;

        public String getRateId() { return rateId; }
        public void setRateId(String rateId) { this.rateId = rateId; }
        public String getBase() { return base; }
        public void setBase(String base) { this.base = base; }
        public String getQuote() { return quote; }
        public void setQuote(String quote) { this.quote = quote; }
        public BigDecimal getRate() { return rate; }
        public void setRate(BigDecimal rate) { this.rate = rate; }
        public long getLockedAt() { return lockedAt; }
        public void setLockedAt(long lockedAt) { this.lockedAt = lockedAt; }
        public long getValidUntil() { return validUntil; }
        public void setValidUntil(long validUntil) { this.validUntil = validUntil; }
    }

    /**
     * 报价单，对应 {@code quotes} 表。生命周期很短：询价时生成，下单时消费，
     * 过期（{@link #expireAt}）或已下单即作废。
     *
     * <p>它是<b>价格与规则快照的载体</b>——房价、汇率、取消政策版本、条款版本全部钉在这一行上，
     * 这样下单复核时可以判断“期间是否变价/变更规则”，而不必回查易变的主数据。
     */
    public static class Quote {
        /** 报价单 ID（对外字符串 ID），下单请求凭它找回本行。 */
        private String quoteId;
        /** 归属用户；下单时校验 {@code quote.userId == 当前用户}，防止拿别人的报价下单。 */
        private long userId;
        private String hotelId;
        private String roomTypeId;
        /** 入住时间点（epoch 毫秒），按酒店时区解释“哪一天”。 */
        private long checkInAt;
        /** 离店时间点（epoch 毫秒）；间夜数由 {@code (checkOutAt - checkInAt) / 86400000} 得出。 */
        private long checkOutAt;
        /** 入住人数，用于可住人数校验与房量计算。 */
        private int guestCount;
        /** 用户选择的展示币种（{@code X-Display-*} 上下文的产物），也是后续支付币种。 */
        private String displayCurrency;
        /** 报价总价，CNY 分（供应商报价基准币种）。 */
        private long totalMinor;
        /** 总价币种，恒为 {@code CNY}；与 {@link #displayCurrency} 区分开，避免“展示价”与“基准价”混为一谈。 */
        private String currency;
        /** 本次报价锁定的汇率记录 ID。 */
        private String rateId;
        /** 锁定的汇率值（1 displayCurrency = rate CNY）。 */
        private BigDecimal rate;
        private long lockedAt;
        /** 报价失效时点（epoch 毫秒）；下单时 {@code expireAt <= now} 即 {@code QUOTE_EXPIRED}。 */
        private long expireAt;
        /** 库存预占令牌，由 {@code InventoryGateway} 签发；下单成功后立即释放（防止一价多单）。 */
        private String holdToken;
        private String policyId;
        /** 取消政策版本；下单时复制进订单，保证事后按“当时那版政策”算罚金。 */
        private int policyVersion;
        /** 条款版本号；下单请求里的 {@code termsAccepted.version} 必须与此一致，否则 {@code TERMS_VERSION_EXPIRED}。 */
        private String termsVersion;
        private long createdAt;

        public String getQuoteId() { return quoteId; }
        public void setQuoteId(String quoteId) { this.quoteId = quoteId; }
        public long getUserId() { return userId; }
        public void setUserId(long userId) { this.userId = userId; }
        public String getHotelId() { return hotelId; }
        public void setHotelId(String hotelId) { this.hotelId = hotelId; }
        public String getRoomTypeId() { return roomTypeId; }
        public void setRoomTypeId(String roomTypeId) { this.roomTypeId = roomTypeId; }
        public long getCheckInAt() { return checkInAt; }
        public void setCheckInAt(long checkInAt) { this.checkInAt = checkInAt; }
        public long getCheckOutAt() { return checkOutAt; }
        public void setCheckOutAt(long checkOutAt) { this.checkOutAt = checkOutAt; }
        public int getGuestCount() { return guestCount; }
        public void setGuestCount(int guestCount) { this.guestCount = guestCount; }
        public String getDisplayCurrency() { return displayCurrency; }
        public void setDisplayCurrency(String displayCurrency) { this.displayCurrency = displayCurrency; }
        public long getTotalMinor() { return totalMinor; }
        public void setTotalMinor(long totalMinor) { this.totalMinor = totalMinor; }
        public String getCurrency() { return currency; }
        public void setCurrency(String currency) { this.currency = currency; }
        public String getRateId() { return rateId; }
        public void setRateId(String rateId) { this.rateId = rateId; }
        public BigDecimal getRate() { return rate; }
        public void setRate(BigDecimal rate) { this.rate = rate; }
        public long getLockedAt() { return lockedAt; }
        public void setLockedAt(long lockedAt) { this.lockedAt = lockedAt; }
        public long getExpireAt() { return expireAt; }
        public void setExpireAt(long expireAt) { this.expireAt = expireAt; }
        public String getHoldToken() { return holdToken; }
        public void setHoldToken(String holdToken) { this.holdToken = holdToken; }
        public String getPolicyId() { return policyId; }
        public void setPolicyId(String policyId) { this.policyId = policyId; }
        public int getPolicyVersion() { return policyVersion; }
        public void setPolicyVersion(int policyVersion) { this.policyVersion = policyVersion; }
        public String getTermsVersion() { return termsVersion; }
        public void setTermsVersion(String termsVersion) { this.termsVersion = termsVersion; }
        public long getCreatedAt() { return createdAt; }
        public void setCreatedAt(long createdAt) { this.createdAt = createdAt; }
    }

    /**
     * 金额载体，用于响应体（如 {@code total} / {@code display} / 错误码 params 里的 {@code newAmount}）。
     *
     * <p>契约 §2.4：plain 金额只有 {@code amount/currency}；display 金额才带汇率三件套
     * （{@code fxRateId}/{@code rate}/{@code lockedAt}）。靠 {@code NON_NULL} 让这两形态共用一个类，
     * 序列化时未赋值的汇率字段直接不出现，前端无需判空。
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class MoneyAmount {
        /** 金额，最小货币单位（分）。 */
        private long amount;
        private String currency;
        /** 汇率记录 ID；仅 display 金额有。 */
        private String fxRateId;
        /** 汇率值（1 currency = rate CNY）；仅 display 金额有。 */
        private BigDecimal rate;
        /** 汇率锁定时点（epoch 毫秒）；仅 display 金额有。用包装类型是为了能区分“未设置”与 0。 */
        private Long lockedAt;

        public MoneyAmount() {}
        public MoneyAmount(long amount, String currency) {
            this.amount = amount;
            this.currency = currency;
        }
        public long getAmount() { return amount; }
        public void setAmount(long amount) { this.amount = amount; }
        public String getCurrency() { return currency; }
        public void setCurrency(String currency) { this.currency = currency; }
        public String getFxRateId() { return fxRateId; }
        public void setFxRateId(String fxRateId) { this.fxRateId = fxRateId; }
        public BigDecimal getRate() { return rate; }
        public void setRate(BigDecimal rate) { this.rate = rate; }
        public Long getLockedAt() { return lockedAt; }
        public void setLockedAt(Long lockedAt) { this.lockedAt = lockedAt; }
    }

    /**
     * 取消政策中的单条罚金规则，由 {@code cancel_policies.rules_json} 反序列化而来。
     *
     * <p>组合语义：入住在 {@code checkInAt - beforeHours} 之前取消 → 适用该条规则。
     * {@code FREE} 表示免费取消（{@code feeMinor=0}），其余 {@code FIXED/PERCENT} 均为收费规则。
     */
    public static class PolicyRule {
        /** 罚金类型（契约 §3.3 三个取值）：{@code FREE} 免费 / {@code FIXED} 固定金额 / {@code FIRST_NIGHT} 首晚房费。 */
        private String penaltyType;
        /** 提前小时数：在入住前多少小时之外取消适用本规则；{@code 0} 表示“已进入收费区”。 */
        private int beforeHours;
        /** 罚金金额，最小货币单位（{@code feeCurrency} 的分）。 */
        private long feeMinor;
        /** 罚金币种，通常为 {@code CNY}（与订单基准币种一致）。 */
        private String feeCurrency;

        public String getPenaltyType() { return penaltyType; }
        public void setPenaltyType(String penaltyType) { this.penaltyType = penaltyType; }
        public int getBeforeHours() { return beforeHours; }
        public void setBeforeHours(int beforeHours) { this.beforeHours = beforeHours; }
        public long getFeeMinor() { return feeMinor; }
        public void setFeeMinor(long feeMinor) { this.feeMinor = feeMinor; }
        public String getFeeCurrency() { return feeCurrency; }
        public void setFeeCurrency(String feeCurrency) { this.feeCurrency = feeCurrency; }
    }

    /**
     * 取消政策，对应 {@code cancel_policies} 表（按 {@code policy_id + version} 唯一定位）。
     *
     * <p>两个来源字段并存是刻意的：{@link #deadlineRule} 是<b>结构化截止时间</b>
     * （如 {@code HOTEL_LOCAL_DAY_18:00}），优先级高于 {@link #rules} 里的 {@code beforeHours}；
     * {@link #rulesJson} 保留原始 JSON 便于排障与审计。
     */
    public static class CancelPolicy {
        private String policyId;
        /** 政策版本；变更规则必须发新版本，不得原地改，否则历史订单罚金会被改写。 */
        private int version;
        /** 解析后的规则列表；解析失败时为空列表（引擎会退化到“最严格口径”，不静默放行）。 */
        private List<PolicyRule> rules = new ArrayList<>();
        /** 规则原始 JSON，仅用于日志与审计，业务逻辑只读 {@link #rules}。 */
        private String rulesJson;
        /** 截止时间规则，如 {@code HOTEL_LOCAL_DAY_18:00}（入住当天的酒店当地时间 18:00 前免费取消）。 */
        private String deadlineRule;
        /** 计算截止时间所用的时区（IANA）；为空时引擎兜底 {@code Asia/Shanghai}。 */
        private String timezone;

        public String getPolicyId() { return policyId; }
        public void setPolicyId(String policyId) { this.policyId = policyId; }
        public int getVersion() { return version; }
        public void setVersion(int version) { this.version = version; }
        public List<PolicyRule> getRules() { return rules; }
        public void setRules(List<PolicyRule> rules) { this.rules = rules; }
        public String getRulesJson() { return rulesJson; }
        public void setRulesJson(String rulesJson) { this.rulesJson = rulesJson; }
        public String getDeadlineRule() { return deadlineRule; }
        public void setDeadlineRule(String deadlineRule) { this.deadlineRule = deadlineRule; }
        public String getTimezone() { return timezone; }
        public void setTimezone(String timezone) { this.timezone = timezone; }
    }

    /**
     * 入住人，对应 {@code order_guests} 表。
     *
     * <p><b>证件号三态并存，用途严格区分</b>：
     * {@link #docNo} 是明文，只在“加密写入瞬间”存在于内存；
     * {@link #docNoHash} 是 HMAC 摘要，用于唯一约束查重（同一证件不能重复出现在不同订单里）；
     * {@link #docNoMask} 是脱敏串，用于详情页与客服展示。
     * 落库只有后两者 + 密文，响应体永远不返回明文。
     */
    public static class Guest {
        /** 名（护照/证件上的 given name，按原文录入，不做大小写或空格规整）。 */
        private String givenName;
        private String surname;
        /** 证件类型，必须在酒店 {@code allowedDocTypes} 白名单内。 */
        private String docType;
        /** 证件号<b>明文</b>；仅在下单事务内传给 {@code DocCipher} 加密，禁止落库、禁止进日志。 */
        private String docNo;
        /** 证件号脱敏串（如 {@code E12****78}），用于展示。 */
        private String docNoMask;
        /** 证件号 HMAC 摘要，用于 {@code UK(order_id, doc_type, doc_no_hash)} 查重；不可逆。 */
        private String docNoHash;
        /** 国籍（ISO-3166 alpha-2），警务登记与酒店政策判定用。 */
        private String nationality;
        /** 证件签发国（ISO-3166 alpha-2）；与国籍可能不同（如在第三国签发）。 */
        private String issuingCountry;
        /** 证件到期时间点（epoch 毫秒）；需晚于离店时间，避免入住时已过期。 */
        private long docExpireAt;
        /** 是否主入住人；每单必须且只能有一人，警务登记与酒店联系以它为准。 */
        private boolean primary;

        public String getGivenName() { return givenName; }
        public void setGivenName(String givenName) { this.givenName = givenName; }
        public String getSurname() { return surname; }
        public void setSurname(String surname) { this.surname = surname; }
        public String getDocType() { return docType; }
        public void setDocType(String docType) { this.docType = docType; }
        public String getDocNo() { return docNo; }
        public void setDocNo(String docNo) { this.docNo = docNo; }
        public String getDocNoMask() { return docNoMask; }
        public void setDocNoMask(String docNoMask) { this.docNoMask = docNoMask; }
        public String getDocNoHash() { return docNoHash; }
        public void setDocNoHash(String docNoHash) { this.docNoHash = docNoHash; }
        public String getNationality() { return nationality; }
        public void setNationality(String nationality) { this.nationality = nationality; }
        public String getIssuingCountry() { return issuingCountry; }
        public void setIssuingCountry(String issuingCountry) { this.issuingCountry = issuingCountry; }
        public long getDocExpireAt() { return docExpireAt; }
        public void setDocExpireAt(long docExpireAt) { this.docExpireAt = docExpireAt; }
        public boolean isPrimary() { return primary; }
        public void setPrimary(boolean primary) { this.primary = primary; }
    }

    /**
     * 订单主表，对应 {@code orders} 表——整个交易链路的聚合根。
     *
     * <p>三组金额字段不要混：{@link #totalAmountMinor}（CNY 基准总价）、
     * {@link #payAmountMinor}（折算后实付）、{@link #fxRate}（折算所用汇率）。
     * 三者在下单时<b>一次性锁定</b>，之后不再随汇率变动，退款按锁定值反算。
     */
    public static class Order {
        /** 内部主键（BIGINT AUTO_INCREMENT）；只在服务端与 DB 之间流转，对外一律转成字符串（契约 §2.4）。 */
        private long id;
        /** 对外订单号（{@code INB} + 时间戳 + 序列），唯一；客服、对账、警务均以它为准，也可直接作 {@code {orderId}} 路径参数。 */
        private String orderNo;
        /** 下单用户 ID，越权校验的基准（{@code findOrderByIdAndUser} 的第二条件）。 */
        private long userId;
        private String hotelId;
        private String roomTypeId;
        /** 订单状态，取值为 {@link OrderStatus} 的枚举名（字符串落库，便于排障时直接读表）。 */
        private String status;
        /** 乐观锁版本号；每次状态迁移 +1，CAS 更新时作为 {@code WHERE} 条件，冲突即 {@code ORDER_STATUS_CONFLICT}。 */
        private int version;
        /** 来源报价单 ID，保证一价一单，可回溯“这单是按哪次报价成交的”。 */
        private String quoteId;
        /** 入住时间点（epoch 毫秒）；“哪一天”按 {@link #hotelTz} 解释。 */
        private long checkInAt;
        private long checkOutAt;
        /** 酒店时区快照；取消截止时间与警务登记时间都按它换算。 */
        private String hotelTz;
        /** 用户请求头 {@code X-Display-Tz} 的快照，用于还原“用户当时所在时区”。 */
        private String displayTz;
        /** 用户请求头 {@code X-Display-Lang} 的快照，用于还原条款接受语言与展示语言。 */
        private String displayLang;
        /** 展示币种（用户看到的价格币种）。 */
        private String displayCurrency;
        /** 支付币种（实际扣款币种）；v1 与展示币种相同，分开存是为将来“展示 USD、支付 CNY”留位。 */
        private String payCurrency;
        /** 总价，CNY 分（供应商基准价，含房费与税费）。 */
        private long totalAmountMinor;
        /** 总价币种，恒为 {@code CNY}；与 {@code payCurrency} 分开，避免退款时口径混淆。 */
        private String totalCurrency;
        /** 实付金额，{@link #payCurrency} 的最小单位；由 {@code Money.exchange(totalAmountMinor, fxRate)} 折算。 */
        private long payAmountMinor;
        private String fxRateId;
        /** 锁定的汇率值（1 payCurrency = fxRate CNY）；退款按此值反算，不取实时汇率。 */
        private BigDecimal fxRate;
        private long fxLockedAt;
        /** 下单时接受的条款版本；售后争议时用它定位“用户同意的是哪一版”。 */
        private String termsVersion;
        /** 接受条款时的语言（条款正文是多语言的，版本 + 语言才唯一定位一份文本）。 */
        private String acceptedLang;
        /** 下单时锁定的取消政策版本；与 {@code policyId} 一起（在报价/政策表）确定罚金规则。 */
        private int cancelPolicyVersion;
        /** 支付成功时间点（epoch 毫秒）；{@code null} 表示尚未收到支付回调，是“是否已支付”的唯一判据。 */
        private Long paidAt;
        private long createdAt;
        /** 最后更新时间点（epoch 毫秒）；每次状态迁移都会刷新，用于超时关单与排障。 */
        private long updatedAt;

        public long getId() { return id; }
        public void setId(long id) { this.id = id; }
        public String getOrderNo() { return orderNo; }
        public void setOrderNo(String orderNo) { this.orderNo = orderNo; }
        public long getUserId() { return userId; }
        public void setUserId(long userId) { this.userId = userId; }
        public String getHotelId() { return hotelId; }
        public void setHotelId(String hotelId) { this.hotelId = hotelId; }
        public String getRoomTypeId() { return roomTypeId; }
        public void setRoomTypeId(String roomTypeId) { this.roomTypeId = roomTypeId; }
        public String getStatus() { return status; }
        public void setStatus(String status) { this.status = status; }
        public int getVersion() { return version; }
        public void setVersion(int version) { this.version = version; }
        public String getQuoteId() { return quoteId; }
        public void setQuoteId(String quoteId) { this.quoteId = quoteId; }
        public long getCheckInAt() { return checkInAt; }
        public void setCheckInAt(long checkInAt) { this.checkInAt = checkInAt; }
        public long getCheckOutAt() { return checkOutAt; }
        public void setCheckOutAt(long checkOutAt) { this.checkOutAt = checkOutAt; }
        public String getHotelTz() { return hotelTz; }
        public void setHotelTz(String hotelTz) { this.hotelTz = hotelTz; }
        public String getDisplayTz() { return displayTz; }
        public void setDisplayTz(String displayTz) { this.displayTz = displayTz; }
        public String getDisplayLang() { return displayLang; }
        public void setDisplayLang(String displayLang) { this.displayLang = displayLang; }
        public String getDisplayCurrency() { return displayCurrency; }
        public void setDisplayCurrency(String displayCurrency) { this.displayCurrency = displayCurrency; }
        public String getPayCurrency() { return payCurrency; }
        public void setPayCurrency(String payCurrency) { this.payCurrency = payCurrency; }
        public long getTotalAmountMinor() { return totalAmountMinor; }
        public void setTotalAmountMinor(long totalAmountMinor) { this.totalAmountMinor = totalAmountMinor; }
        public String getTotalCurrency() { return totalCurrency; }
        public void setTotalCurrency(String totalCurrency) { this.totalCurrency = totalCurrency; }
        public long getPayAmountMinor() { return payAmountMinor; }
        public void setPayAmountMinor(long payAmountMinor) { this.payAmountMinor = payAmountMinor; }
        public String getFxRateId() { return fxRateId; }
        public void setFxRateId(String fxRateId) { this.fxRateId = fxRateId; }
        public BigDecimal getFxRate() { return fxRate; }
        public void setFxRate(BigDecimal fxRate) { this.fxRate = fxRate; }
        public long getFxLockedAt() { return fxLockedAt; }
        public void setFxLockedAt(long fxLockedAt) { this.fxLockedAt = fxLockedAt; }
        public String getTermsVersion() { return termsVersion; }
        public void setTermsVersion(String termsVersion) { this.termsVersion = termsVersion; }
        public String getAcceptedLang() { return acceptedLang; }
        public void setAcceptedLang(String acceptedLang) { this.acceptedLang = acceptedLang; }
        public int getCancelPolicyVersion() { return cancelPolicyVersion; }
        public void setCancelPolicyVersion(int cancelPolicyVersion) { this.cancelPolicyVersion = cancelPolicyVersion; }
        public Long getPaidAt() { return paidAt; }
        public void setPaidAt(Long paidAt) { this.paidAt = paidAt; }
        public long getCreatedAt() { return createdAt; }
        public void setCreatedAt(long createdAt) { this.createdAt = createdAt; }
        public long getUpdatedAt() { return updatedAt; }
        public void setUpdatedAt(long updatedAt) { this.updatedAt = updatedAt; }
    }

    /**
     * 退款单，对应 {@code refunds} 表。业务上一笔订单只发起一次退款（DB 无唯一约束兜底，
     * 防重靠订单状态机：只有 PAID/CONFIRMED 能进 CANCELLING，重复取消会被 {@code REFUND_IN_PROGRESS} 挡住）。
     *
     * <p><b>三个退款口径必须同时记录</b>，因为三者是不同币种/不同舍入路径的结果，
     * 财务对账时任意一个对不上都要能解释：{@link #refundCnyMinor}（CNY 口径）、
     * {@link #refundPayMinor} / {@link #payAmountMinor}（支付币种口径）、
     * {@link #refundDisplayMinor}（展示币种口径）。
     */
    public static class Refund {
        private long id;
        /** 对外退款单号（{@code RF} + 时间戳 + 序列），唯一；对账与客服均以此为准。 */
        private String refundNo;
        /** 关联订单内部主键。 */
        private long orderId;
        /** 归属用户，越权校验用。 */
        private long userId;
        /** 退款状态，取值为 {@link RefundStatus} 的枚举名。 */
        private String status;
        /** 乐观锁版本号，CAS 更新条件。 */
        private int version;
        /** 罚金金额，CNY 分；= 0 表示免费取消。 */
        private long penaltyMinor;
        /** 退款额（CNY 分）= 订单总价 − 罚金；不低于 0。 */
        private long refundCnyMinor;
        /** 退款额（展示币种最小单位）；用于给用户看“退了多少”。 */
        private long refundDisplayMinor;
        private String displayCurrency;
        /** 退款额（支付币种最小单位），即真正回到用户账户的金额；见 {@code Money.refundInPayCurrency} 的舍入口径。 */
        private long payAmountMinor;
        private String payCurrency;
        /** 使用的汇率记录 ID（下单时锁定那条，不是退款时实时汇率）。 */
        private String fxRateId;
        /** 退款汇率模式：{@code ORIGINAL_AMOUNT}（原币原额退回，v1 默认）/ {@code RATE_AT_REFUND}（按退款时汇率重算，未启用）。 */
        private String fxMode;
        /** 取消原因码（{@code PLAN_CHANGED} 等 5 个枚举之一），用于运营归因统计。 */
        private String cancelReasonCode;
        private long requestedAt;
        private long updatedAt;

        public long getId() { return id; }
        public void setId(long id) { this.id = id; }
        public String getRefundNo() { return refundNo; }
        public void setRefundNo(String refundNo) { this.refundNo = refundNo; }
        public long getOrderId() { return orderId; }
        public void setOrderId(long orderId) { this.orderId = orderId; }
        public long getUserId() { return userId; }
        public void setUserId(long userId) { this.userId = userId; }
        public String getStatus() { return status; }
        public void setStatus(String status) { this.status = status; }
        public int getVersion() { return version; }
        public void setVersion(int version) { this.version = version; }
        public long getPenaltyMinor() { return penaltyMinor; }
        public void setPenaltyMinor(long penaltyMinor) { this.penaltyMinor = penaltyMinor; }
        public long getRefundCnyMinor() { return refundCnyMinor; }
        public void setRefundCnyMinor(long refundCnyMinor) { this.refundCnyMinor = refundCnyMinor; }
        public long getRefundDisplayMinor() { return refundDisplayMinor; }
        public void setRefundDisplayMinor(long refundDisplayMinor) { this.refundDisplayMinor = refundDisplayMinor; }
        public String getDisplayCurrency() { return displayCurrency; }
        public void setDisplayCurrency(String displayCurrency) { this.displayCurrency = displayCurrency; }
        public long getPayAmountMinor() { return payAmountMinor; }
        public void setPayAmountMinor(long payAmountMinor) { this.payAmountMinor = payAmountMinor; }
        public String getPayCurrency() { return payCurrency; }
        public void setPayCurrency(String payCurrency) { this.payCurrency = payCurrency; }
        public String getFxRateId() { return fxRateId; }
        public void setFxRateId(String fxRateId) { this.fxRateId = fxRateId; }
        public String getFxMode() { return fxMode; }
        public void setFxMode(String fxMode) { this.fxMode = fxMode; }
        public String getCancelReasonCode() { return cancelReasonCode; }
        public void setCancelReasonCode(String cancelReasonCode) { this.cancelReasonCode = cancelReasonCode; }
        public long getRequestedAt() { return requestedAt; }
        public void setRequestedAt(long requestedAt) { this.requestedAt = requestedAt; }
        public long getUpdatedAt() { return updatedAt; }
        public void setUpdatedAt(long updatedAt) { this.updatedAt = updatedAt; }
    }

    /**
     * 订单时间线事件，对应 {@code order_events} 表（来源 {@code event_code} + {@code at}）。
     *
     * <p>既是前端详情页“订单进度”的数据源，也是排障时的第一现场：
     * 想看某单为什么卡住，先看事件序列是否缺环、时间间隔是否异常。
     */
    public static class TimelineEvent {
        /** 事件码，如 {@code ORDER_CREATED} / {@code PAY_SUCCEEDED} / {@code HOTEL_CONFIRMED} / {@code ORDER_CANCELLED}。 */
        private String eventCode;
        private long at;
        /** 事件附加参数（如退款单号、失败原因）；空 Map 表示无附加信息，序列化时输出 {@code {}} 而非 {@code null}。 */
        private Map<String, Object> params = new HashMap<>();
        public TimelineEvent() {}
        public TimelineEvent(String eventCode, long at) { this.eventCode = eventCode; this.at = at; }
        public String getEventCode() { return eventCode; }
        public void setEventCode(String eventCode) { this.eventCode = eventCode; }
        public long getAt() { return at; }
        public void setAt(long at) { this.at = at; }
        public Map<String, Object> getParams() { return params; }
        public void setParams(Map<String, Object> params) { this.params = params; }
    }

    /**
     * 取消试算结果（{@code GET /orders/{orderId}/cancel-preview} 的 data），<b>不落库</b>，
     * 由 {@link CancelPolicyEngine#preview} 现算现返。
     *
     * <p>它的价值是“把取消代价提前讲清楚”：前端据此渲染“免费取消还剩多久”“取消将扣多少”；
     * 用户点确认时提交 {@code expectedPenalty}，服务端重算比对，不一致则 {@code PENALTY_CHANGED}
     * 强制用户回试算页重新确认。
     */
    public static class CancelPreview {
        /** 试算计算时点（epoch 毫秒）；前端用它做倒计时基准，避免用本机时间。 */
        private long calculatedAt;
        /** 免费取消截止时间点（epoch 毫秒）；此时间之后取消开始收费。 */
        private long freeCancelDeadlineAt;
        /** 当前是否仍处于免费取消窗口；{@code true} 时 {@link #penaltyType} 为 {@code FREE}、罚金为 0。 */
        private boolean freeCancel;
        /** 罚金类型（{@code FREE} / {@code FIXED} / {@code FIRST_NIGHT}，见契约 §3.3）。 */
        private String penaltyType;
        /** 罚金金额，CNY 分。 */
        private long penaltyMinor;
        /** 扣罚金后退款额（CNY 分）。 */
        private long refundCnyMinor;
        /** 扣罚金后退款额（展示币种最小单位）。 */
        private long refundDisplayMinor;
        /** 扣罚金后退款额（支付币种最小单位）；真正原路退回的金额。 */
        private long refundPayMinor;
        private String payCurrency;
        private String fxRateId;
        /** 汇率值（1 payCurrency = rate CNY）。 */
        private BigDecimal rate;
        /** 汇率模式，当前恒为 {@code ORIGINAL_AMOUNT}（原币原额退回）。 */
        private String fxMode;
        /** 试算所依据的取消政策版本；下单后政策可能已升级，故要与订单上的版本对齐看。 */
        private int policyVersion;
        /** 试算所依据的截止规则原文（如 {@code HOTEL_LOCAL_DAY_18:00}），前端可据此解释“为什么这个时间点”。 */
        private String deadlineRule;

        public long getCalculatedAt() { return calculatedAt; }
        public void setCalculatedAt(long calculatedAt) { this.calculatedAt = calculatedAt; }
        public long getFreeCancelDeadlineAt() { return freeCancelDeadlineAt; }
        public void setFreeCancelDeadlineAt(long freeCancelDeadlineAt) { this.freeCancelDeadlineAt = freeCancelDeadlineAt; }
        public boolean isFreeCancel() { return freeCancel; }
        public void setFreeCancel(boolean freeCancel) { this.freeCancel = freeCancel; }
        public String getPenaltyType() { return penaltyType; }
        public void setPenaltyType(String penaltyType) { this.penaltyType = penaltyType; }
        public long getPenaltyMinor() { return penaltyMinor; }
        public void setPenaltyMinor(long penaltyMinor) { this.penaltyMinor = penaltyMinor; }
        public long getRefundCnyMinor() { return refundCnyMinor; }
        public void setRefundCnyMinor(long refundCnyMinor) { this.refundCnyMinor = refundCnyMinor; }
        public long getRefundDisplayMinor() { return refundDisplayMinor; }
        public void setRefundDisplayMinor(long refundDisplayMinor) { this.refundDisplayMinor = refundDisplayMinor; }
        public long getRefundPayMinor() { return refundPayMinor; }
        public void setRefundPayMinor(long refundPayMinor) { this.refundPayMinor = refundPayMinor; }
        public String getPayCurrency() { return payCurrency; }
        public void setPayCurrency(String payCurrency) { this.payCurrency = payCurrency; }
        public String getFxRateId() { return fxRateId; }
        public void setFxRateId(String fxRateId) { this.fxRateId = fxRateId; }
        public BigDecimal getRate() { return rate; }
        public void setRate(BigDecimal rate) { this.rate = rate; }
        public String getFxMode() { return fxMode; }
        public void setFxMode(String fxMode) { this.fxMode = fxMode; }
        public int getPolicyVersion() { return policyVersion; }
        public void setPolicyVersion(int policyVersion) { this.policyVersion = policyVersion; }
        public String getDeadlineRule() { return deadlineRule; }
        public void setDeadlineRule(String deadlineRule) { this.deadlineRule = deadlineRule; }
    }
}
