# 入境游酒店交易链路 接口契约文档

> 版本：**v2.0（单币种）**　日期：2026-11-29　状态：随代码落地持续修订
> v2.0 变更：**移除全部汇率与多币种逻辑**。本服务只处理人民币（CNY 分），换汇由上游报价系统与支付网关负责。
> 删除 `displayCurrency` 入参、`amounts.display` / `refundDisplay` / `fxMode` / 汇率快照字段与 `FX_RATE_UNAVAILABLE` 错误码；
> 数据库删除 `fx_rates` 表与全部多币种列（见 §8.9）。历史版本（v1.x 多币种设计）见 git 历史。
> 服务：order-trade-service（提单 / 详情 / 取消）
> 配套文档：`./inbound-hotel-booking-backend-design.md`、`../frontend/inbound-hotel-booking-frontend-design.md`、`./inbound-hotel-booking-server-architecture.md`（代码落地现状）、`./inbound-hotel-booking-server-key-points.md`（技术要点与踩坑索引）

---

## 1. 契约总原则

1. **服务端不下发任何中文展示文案**（唯一例外：`GET /api/v1/terms` 下发法务定稿文本）。
2. 所有业务状态、原因、枚举一律用稳定 `code` 表达；需要用户可读时用 `code + params`，前端映射到预设中文模板后再交给本地 SDK 翻译。
3. `params` 里只允许数字、时间戳、货币代码、枚举 code，**禁止中文字符串**。
4. 金额用最小货币单位整数，禁止浮点。
5. 时间用 epoch millis（UTC），字段名后缀 `At`；带时区的展示信息通过 `displayTz` / `hotelTz` 字段传递，前端负责转换。
6. 任何写接口都必须带 `X-Idempotency-Key`；服务端返回首次结果，不重复执行。

---

## 2. 通用约定

### 2.1 传输

| 项 | 值 |
|---|---|
| 协议 | HTTPS，TLS 1.2+ |
| 编码 | UTF-8 |
| 格式 | `application/json` |
| 超时建议（端上） | 读 3s，写 5s；写操作超时后**不自动重试**，复用同一 `X-Idempotency-Key` 由用户主动重试 |

### 2.2 公共请求头

| Header | 必填 | 示例 | 说明 |
|---|---|---|---|
| `Authorization` | 是 | `Bearer eyJ...` | 用户态接口必填；内部回调走签名 |
| `Content-Type` | 是 | `application/json` | — |
| `X-Display-Lang` | 是 | `en-US` | BCP47 语言标签，仅用于快照举证；前端翻译由 SDK 处理 |
| `X-Display-Tz` | 是 | `America/New_York` | IANA 时区名，用户显式选择，不信任浏览器自动时区 |
| `X-Client-Version` | 是 | `h5.3.2.1` | 灰度与兼容判断 |
| `X-Trace-Id` | 否 | `trace-...` | 网关未注入时由客户端生成，便于链路追踪 |
| `X-Idempotency-Key` | 写接口必填 | UUID v4 | 同一业务动作全程复用，不随重试变化 |

### 2.3 统一响应包

```json
{
  "code": "OK",
  "requestId": "req_01J9Z...",
  "data": { },
  "params": { }
}
```

失败时：

```json
{
  "code": "ORDER_STATUS_CONFLICT",
  "requestId": "req_01J9Z...",
  "params": { "currentStatus": "CONFIRMED" }
}
```

- **没有 `message` / `msg` 字段**。前端按 `code` 查本地中文模板，用 `params` 插值，再交给 SDK 翻译。
- `requestId` 用于客服定位，前端可在错误页展示。

### 2.4 通用数据类型

**金额对象**

```json
{ "amount": 123456, "currency": "CNY" }
```

- `amount`：最小货币单位整数（CNY 为分）。
- `currency`：ISO 4217 三位代码。
- 前端禁止 `toLocaleString`、禁止算乘法，展示金额直接取该对象。

**精度与舍入**：所有金额以 CNY 分为整数，不产生小数；本服务不做任何币种换算，前端展示人民币即可。

### 2.5 HTTP 状态码约定

| HTTP | 语义 | code 示例 |
|---|---|---|
| 200 | 成功 | `OK` |
| 400 | 参数错误 / 业务规则拒绝 | `INVALID_PARAM`, `TERMS_VERSION_EXPIRED` |
| 401 / 403 | 未登录 / 越权 | `UNAUTHORIZED`, `FORBIDDEN` |
| 409 | 状态冲突 / 幂等冲突 | `ORDER_STATUS_CONFLICT`, `IDEMPOTENCY_CONFLICT` |
| 429 | 限流 | `RATE_LIMITED` |
| 503 | 下游不可用 | `DOWNSTREAM_UNAVAILABLE` |
| 413 | 请求体 / header 超限 | `PAYLOAD_TOO_LARGE` |
| 504 | 网关超时 | `REQUEST_TIMEOUT` |

### 2.6 字段三态与默认值

每个字段必须区分「未传 / 传空 / 传 0」：

| 情形 | 处理 |
|---|---|
| 必填字段未传 | `INVALID_PARAM`，`params.field` 指明字段 |
| 必填字段传空字符串 | 同未传，不按默认值处理 |
| 可选字段未传 | 服务端给默认值，并在响应中显式返回；前端不自行补默认 |
| 可选字段传 `null` | 表示「清空」，与未传不同；不支持清空的字段返回 `INVALID_PARAM` |
| 数值字段传 0 | 合法值（如 `fee.amount = 0` 表示免费），不按空处理 |

- 默认值只在服务端定义一处；前端用 `??` 兜底，禁止用 `||`（0 / false 会被误判为空）。
- 可选字段缺失时前端局部降级（隐藏该区块），不整块不渲染、不整页失败。

### 2.7 大小上限

| 项 | 上限 | 超限处理 |
|---|---|---|
| 请求 body | 64 KB | 413 `PAYLOAD_TOO_LARGE` |
| 请求 header | 8 KB | 413 `PAYLOAD_TOO_LARGE` |
| 单次入住人数组 | 20 条 | 400 `INVALID_PARAM` |
| URL 总长 | 2 KB | 414，不返回敏感参数 |

- 凭证只走 `Authorization` header，**禁止进 URL 与 body**；`userId` 由 token 推导，前端不传。
- `traceId` / `requestId` 跨端透传：客户端可生成 `X-Trace-Id`，服务端在响应回显 `requestId`；两端埋点以此字段对齐口径。

---

## 3. 枚举定义

> 以下中文说明仅供开发者阅读，接口响应中只出现 code。

### 3.1 订单状态 `orderStatus`

| code | 中文含义（文档说明） |
|---|---|
| `CREATED` | 已创建 |
| `PENDING_PAY` | 待支付 |
| `PAID` | 已支付 |
| `CONFIRMED` | 已确认 |
| `CANCELLING` | 取消中 |
| `CANCELLED` | 已取消 |
| `REFUND_FAILED` | 退款失败 |
| `CLOSED` | 已关闭 |

### 3.2 退款状态 `refundStatus`

`INIT` / `PROCESSING` / `SUCCESS` / `FAILED`

### 3.3 罚金类型 `penaltyType`

| code | 说明 |
|---|---|
| `FREE` | 免费取消 |
| `FIXED` | 固定金额罚金 |
| `FIRST_NIGHT` | 首晚房费罚金 |

### 3.4 证件类型 `docType`

| code | 说明 |
|---|---|
| `PASSPORT` | 护照 |
| `HKMO_PERMIT` | 中国香港、中国澳门居民来往内地通行证 |
| `TW_PERMIT` | 中国台湾地区居民来往内地通行证 |

### 3.5 金额明细类型 `amountItemType`

`ROOM` / `TAX` / `FEE` / `DISCOUNT` / `PENALTY` / `REFUND`

`descriptionCode` 为前端文案映射用的 code，不是展示文案。已观测值：`ROOM_2_NIGHTS` / `ROOM_NIGHTS` / `CITY_TAX`。其中 `ROOM_NIGHTS` 来自 2026-11-28 联调响应（订单 `INB20261128220153513027`，`requestId=req_3ff3e449117c44e69852`），此前文档未列出；未知 code 由前端降级为通用费用文案，不影响交易。该新增值建议由契约方确认后纳入正式枚举。

### 3.7 取消原因 `cancelReasonCode`

前端预设枚举：`PLAN_CHANGED` / `FLIGHT_CHANGED` / `BOOKED_ELSEWHERE` / `PRICE_ISSUE` / `OTHER`。**不接受后端中文原因串，也不接受自由文本翻译后的结果**；`OTHER` 允许附带用户自填文本，该文本不翻译。

---

## 4. 错误码表

| code | HTTP | params | 说明（文档） | 前端处理 |
|---|---|---|---|---|
| `INVALID_PARAM` | 400 | `field` | 参数校验失败 | 定位到具体表单项 |
| `UNAUTHORIZED` | 401 | — | 未登录 | 跳登录 |
| `FORBIDDEN` | 403 | — | 越权访问他人订单 | 不重试，告警 |
| `QUOTE_EXPIRED` | 400 | — | 报价已过期 | 重新询价 |
| `PRICE_CHANGED` | 400 | `newAmount` | 价格变化 | 展示新价格并让用户确认 |
| `ROOM_UNAVAILABLE` | 400 | — | 房量不足 | 返回改期/换房 |
| `HOTEL_NOT_ELIGIBLE` | 400 | `reasonCode` | 酒店不接待该证件/外宾 | 引导换酒店 |
| `GUEST_DOC_INVALID` | 400 | `field`, `guestIndex`, `reasonCode` | 证件校验失败 | 表单错误提示 |
| `TERMS_VERSION_EXPIRED` | 400 | `currentVersion` | 条款版本已更新 | 重新拉取条款并勾选 |
| `TERMS_LANG_UNAVAILABLE` | 400 | — | 该语言无定稿版本 | 回退到有定稿的语言并提示 |
| `ORDER_NOT_FOUND` | 404 | — | 订单/退款单不存在 | 不重试，回列表 |
| `ROUTE_NOT_FOUND` | 404 | — | 请求路径没有对应端点（路径拼错、接口未注册、前端与服务端版本不一致） | 前端代码/部署缺陷，不重试，按提示上报 |
| `RISK_REJECTED` | 400 | `reasonCode` | 风控未通过 | 提示未通过校验，不改证件重试 |
| `AMOUNT_MISMATCH` | 409 | — | 回调金额与订单不符 | 不展示给用户，告警 |
| `IDEMPOTENCY_CONFLICT` | 409 | — | 同 key 不同参数 | 前端代码缺陷，告警 |
| `IDEMPOTENCY_PROCESSING` | 409 | — | 同 key 首次处理中 | 保持按钮禁用，等待或按 key 查询结果 |
| `IDEMPOTENCY_PROCESSING_FAILED` | 409 | — | 同 key 首次处理已失败 | 必须换新 key 重试，禁止复用 |
| `PAYMENT_FAILED` | 400 | `reasonCode` | 支付失败 | 允许重试 |
| `ORDER_STATUS_CONFLICT` | 409 | `currentStatus` | 状态已变更 | 刷新详情 |
| `PENALTY_CHANGED` | 409 | `newPenalty` | 试算后罚金变化 | **回到试算页重新确认** |
| `REFUND_IN_PROGRESS` | 409 | `refundId` | 退款处理中 | 展示进度 |
| `DOWNSTREAM_UNAVAILABLE` | 503 | `downstream` | 下游不可用 | 重试按钮，不自动重试 |
| `RATE_LIMITED` | 429 | `retryAfterMs` | 限流 | 按钮倒计时 |
| `PAYLOAD_TOO_LARGE` | 413 | `limit` | 请求超限 | 不自动重试，提示缩短输入 |
| `URI_TOO_LONG` | 414 | — | URL 超过 2 KB | 不自动重试，检查拼参 |
| `REQUEST_TIMEOUT` | 504 | — | 网关超时 | 写操作复用同一幂等 key 查询/重试 |
| `INTERNAL_ERROR` | 500 | — | 内部错误 | 通用错误页，展示 requestId |

> **v1.3 收敛**：`CANCEL_DEADLINE_PASSED` 已从错误码表移除。免费取消截止已过的唯一表达是试算响应里的 `isFreeCancel=false` + 非零 `penalty`（试算必须返回 200 与完整金额，无法同时返回 400）。前端可继续保留同名本地文案 key，但不得期待服务端返回该 code。

---

## 5. 接口明细

### 5.1 询价锁价

`POST /api/v1/orders/quotes`

**请求**

```json
{
  "hotelId": "88210031",
  "roomTypeId": "55201",
  "checkInAt": 1764480000000,
  "checkOutAt": 1764566400000,
  "guestCount": 2,
}
```

**响应 200**

```json
{
  "code": "OK",
  "requestId": "req_q_001",
  "data": {
    "quoteId": "q_01J9ZQ8K3M",
    "quoteExpireAt": 1764173700000,
    "hotel": {
      "hotelId": "88210031",
      "nameOriginal": "北京王府井半岛酒店",
      "addressOriginal": "北京市东城区金宝街67号",
      "nameEn": "The Peninsula Beijing",
      "timezone": "Asia/Shanghai",
      "acceptsForeignGuest": true,
      "allowedDocTypes": ["PASSPORT", "HKMO_PERMIT", "TW_PERMIT"],
      "phoneIntl": "+86-10-65128888"
    },
    "amounts": {
      "total": { "amount": 123456, "currency": "CNY" },
      "items": [
        { "itemType": "ROOM", "amount": 113600, "currency": "CNY", "descriptionCode": "ROOM_2_NIGHTS" },
        { "itemType": "TAX", "amount": 9856, "currency": "CNY", "descriptionCode": "CITY_TAX" }
      ]
    },
    "cancelPolicy": {
      "policyId": "cp_8821",
      "version": 3,
      "rules": [
        { "penaltyType": "FREE", "beforeHours": 48, "fee": { "amount": 0, "currency": "CNY" } },
        { "penaltyType": "FIXED", "beforeHours": 0, "fee": { "amount": 56800, "currency": "CNY" } }
      ],
      "freeCancelDeadlineAt": 1764307200000,
      "deadlineRuleCode": "HOTEL_LOCAL_DAY_18:00"
    },
    "terms": { "scene": "BOOKING", "version": "cn-2026-11-01", "recommendedLang": "en-US" },
    "holdToken": "hold_9f2b...",
    "holdExpireAt": 1764173700000
  }
}
```

**副作用**：库存预占 15 分钟。询价可重复调用，每次生成新 `quoteId`。

**错误**：`HOTEL_NOT_ELIGIBLE`, `ROOM_UNAVAILABLE`, `DOWNSTREAM_UNAVAILABLE`。

---

### 5.2 创建订单

`POST /api/v1/orders`　必带 `X-Idempotency-Key`

**请求**

```json
{
  "quoteId": "q_01J9ZQ8K3M",
  "guests": [
    {
      "givenName": "John",
      "surname": "Smith",
      "docType": "PASSPORT",
      "docNo": "E12345678",
      "nationality": "US",
      "issuingCountry": "US",
      "docExpireAt": 1827936000000,
      "isPrimary": true
    }
  ],
  "contact": { "email": "john@example.com", "phoneIntl": "+12125550123" },
  "termsAccepted": {
    "version": "cn-2026-11-01",
    "lang": "en-US"
  }
}
```

**响应 200**

```json
{
  "code": "OK",
  "requestId": "req_o_001",
  "data": {
    "orderId": "900000123",
    "orderNo": "INB202611270000123",
    "orderStatus": "PENDING_PAY",
    "payParams": { "channelCode": "CARD_3DS", "token": "pay_tok_..." },
    "total": { "amount": 123456, "currency": "CNY" },
    "createdAt": 1764172800000
  }
}
```

**幂等语义**：
- 同 key + 同参数 → 返回首次响应（含 `orderId`），HTTP 200。
- 同 key + 不同参数 → `IDEMPOTENCY_CONFLICT`。
- 首次处理中 → HTTP 409 `ORDER_STATUS_CONFLICT` 的变体由网关返回 `PROCESSING`，前端保持按钮禁用。

**错误**：`QUOTE_EXPIRED`, `PRICE_CHANGED`, `ROOM_UNAVAILABLE`, `GUEST_DOC_INVALID`, `HOTEL_NOT_ELIGIBLE`, `TERMS_VERSION_EXPIRED`, `RISK_REJECTED`, `IDEMPOTENCY_CONFLICT`。

**注意**：`docNo` 只在此接口明文传输（HTTPS），响应中永不返回明文。

---

### 5.3 订单详情

`GET /api/v1/orders/{orderId}`

**路径参数 `orderId`**（§5.3.1 / §5.4 / §5.5 的 `{orderId}` 同样适用）

`orderId` **按字符串接收**，服务端不做「像不像数字」的格式判定，只做两件事：先当主键试，再当订单号查。

| 入参形态 | 示例 | 解析 |
|---|---|---|
| 1–19 位纯数字且能装进 `long` | `6` | 直接按 `orders.id` 查询 |
| 其余任何字符串 | `INB20261128161742862084`、`inb2026…` | 按 `orders.order_no` 精确匹配（大小写不敏感） |

- 两种写法结果**完全等价**：响应体、`ETag` 一致；`POST /cancel` 的幂等指纹按解析后的主键计算，`INB…` 与 `6` 视为同一请求，同一 `X-Idempotency-Key` 可互换重放。
- 解析只做「定位」，存在性与归属仍按主键判定：他人订单号 → `403 FORBIDDEN`。
- **两种都没命中 → `404 ORDER_NOT_FOUND`**，与传一个不存在的主键同一语义。`abc`、去掉 `INB` 前缀的 20 位数字段 `20261128161742862084`（超出 `long` 上限，当不了主键）、纯乱码，都只是"没有这一单"，**不再返回 `400 INVALID_PARAM`**。
- `400 INVALID_PARAM`（`params.field = "orderId"`）只剩一种情形：入参长度超过 64 字符（NFR §2.7 的长度上限）。
- **前端仍应使用主键**：响应中所有 `orderId` 字段始终是主键字符串，拼详情页链接时用列表/下单返回的 `orderId`；`orderNo` 只用于展示、客服与对账。订单号写法是为人工调试（Swagger、curl）与后台运营提供的便利。

**响应 200**（支持 ETag，未变更返回 304）

```json
{
  "code": "OK",
  "requestId": "req_d_001",
  "data": {
    "orderId": "900000123",
    "orderNo": "INB202611270000123",
    "orderStatus": "CONFIRMED",
    "updatedAt": 1764176400000,
    "version": 7,
    "hotel": {
      "hotelId": "88210031",
      "nameOriginal": "北京王府井半岛酒店",
      "addressOriginal": "北京市东城区金宝街67号",
      "nameEn": "The Peninsula Beijing",
      "phoneIntl": "+86-10-65128888",
      "timezone": "Asia/Shanghai"
    },
    "stay": {
      "checkInAt": 1764480000000,
      "checkOutAt": 1764566400000,
      "hotelTimezone": "Asia/Shanghai",
      "displayTimezone": "America/New_York"
    },
    "guests": [
      {
        "givenName": "John",
        "surname": "Smith",
        "docType": "PASSPORT",
        "docNoMask": "E123****78",
        "nationality": "US"
      }
    ],
    "amounts": {
      "total": { "amount": 123456, "currency": "CNY" },
      "items": [
        { "itemType": "ROOM", "amount": 113600, "currency": "CNY", "descriptionCode": "ROOM_2_NIGHTS" }
      ]
    },
    "cancelPolicy": {
      "policyId": "cp_8821",
      "version": 3,
      "freeCancelDeadlineAt": 1764307200000,
      "rules": [
        { "penaltyType": "FREE", "fee": { "amount": 0, "currency": "CNY" } },
        { "penaltyType": "FIXED", "fee": { "amount": 56800, "currency": "CNY" } }
      ],
      "termsVersion": "cn-2026-11-01"
    },
    "timeline": [
      { "eventCode": "ORDER_CREATED", "at": 1764172800000, "params": {} },
      { "eventCode": "PAY_SUCCEEDED", "at": 1764173100000, "params": {} },
      { "eventCode": "HOTEL_CONFIRMED", "at": 1764176400000, "params": {} }
    ],
    "refund": null,
    "refundUnavailable": false,
    "serviceLanguage": { "languages": ["zh-CN", "en-US"], "hoursCode": "SERVICE_HOURS_0900_2100" },
    "termsSnapshot": { "version": "cn-2026-11-01", "acceptedLang": "en-US" }
  }
}
```

**契约要点**：
- `nameOriginal` / `addressOriginal` 是中文原文，**保留供 SDK 翻译与到店出示**，前端必须同时提供复制中文原文的入口。
- `timeline[].eventCode` 映射到前端预设中文模板，不直接展示 code。
- `refundUnavailable = true` 表示退款子服务降级，页面展示降级态而非整页失败。
- 响应不含任何中文展示文案（原文名称除外，那是数据不是文案）。

**错误**：`INVALID_PARAM`（仅 `orderId` 超 64 字符，见 §5.3 路径参数）, `FORBIDDEN`, `ORDER_NOT_FOUND`, `DOWNSTREAM_UNAVAILABLE`。

---

### 5.3.1 支付结果查询（超时确认路径）

`GET /api/v1/orders/{orderId}/pay-result`

端上写操作超时后用它确认支付是否落库，**不直接提示失败**（见后端方案 §5.1）。同一 `X-Idempotency-Key` 也可作为查询键。

**响应 200**

```json
{
  "code": "OK",
  "requestId": "req_pr_001",
  "data": {
    "orderId": "900000123",
    "orderStatus": "PAID",
    "paidAt": 1764173100000,
    "serverTime": 1764173120000
  }
}
```

- `orderStatus` 为 `PENDING_PAY` 时表示支付结果尚未落地，端上展示「支付处理中」，按 2s 间隔最多轮询 5 次。
- `paidAt` 为 `null` 表示未支付成功。

**错误**：`INVALID_PARAM`（仅 `orderId` 超 64 字符）, `FORBIDDEN`, `ORDER_NOT_FOUND`。

---

### 5.4 取消试算

`GET /api/v1/orders/{orderId}/cancel-preview`

**响应 200**

```json
{
  "code": "OK",
  "requestId": "req_cp_001",
  "data": {
    "orderId": "900000123",
    "calculatedAt": 1764177000000,
    "freeCancelDeadlineAt": 1764307200000,
    "isFreeCancel": false,
    "penalty": { "amount": 56800, "currency": "CNY", "penaltyType": "FIXED" },
    "refundCny": { "amount": 66656, "currency": "CNY" },
    "refundDisplay": { "amount": 9242, "currency": "USD", "fxRateId": "fx_001" },
    "refundEtaWorkdays": "7_15",
    "termsVersion": "cn-2026-11-01",
    "policyVersion": 3
  }
}
```

- `refundEtaWorkdays` 是 code（`"7_15"`），前端映射到预设中文模板，不返回「7~15 个工作日」句子。
- 试算不写库、不占库存、不发消息，可安全轮询。
- 使用订单快照中的 `policyVersion`，不使用当前最新政策。

**错误**：`INVALID_PARAM`（仅 `orderId` 超 64 字符）, `FORBIDDEN`, `ORDER_NOT_FOUND`, `ORDER_STATUS_CONFLICT`。

> 免费取消截止已过**不是错误**：仍返回 200 试算结果，只是 `isFreeCancel=false` 且 `penalty` 非零（前端据此切换文案与二次确认）。

---

### 5.5 执行取消

`POST /api/v1/orders/{orderId}/cancel`　必带 `X-Idempotency-Key`

**请求**

```json
{
  "cancelReasonCode": "FLIGHT_CHANGED",
  "expectedPenalty": { "amount": 56800, "currency": "CNY" },
  "termsAccepted": { "version": "cn-2026-11-01", "lang": "en-US" }
}
```

**响应 200**

```json
{
  "code": "OK",
  "requestId": "req_c_001",
  "data": {
    "orderId": "900000123",
    "orderStatus": "CANCELLING",
    "refundId": "70000088",
    "refundNo": "RF202611270000088",
    "refundStatus": "INIT",
    "penalty": { "amount": 56800, "currency": "CNY" },
    "refundCny": { "amount": 66656, "currency": "CNY" },
    "refundDisplay": { "amount": 9242, "currency": "USD", "fxRateId": "fx_001" },
    "refundEtaWorkdays": "7_15",
    "requestedAt": 1764177000000
  }
}
```

**服务端动作**：重新试算 → 与 `expectedPenalty` 比对 → CAS 状态到 `CANCELLING` → 写退款单与快照 → Outbox 发退款与库存释放事件。

**错误**：`INVALID_PARAM`（仅 `orderId` 超 64 字符）, `IDEMPOTENCY_CONFLICT`, `ORDER_STATUS_CONFLICT`, `PENALTY_CHANGED`（params 带 `newPenalty`，前端必须回到试算页重新确认）, `REFUND_IN_PROGRESS`, `TERMS_VERSION_EXPIRED`。

**重要**：`PENALTY_CHANGED` 不是可忽略的提示，是必须中断流程的冲突。前端不得自动重试提交。

---

### 5.6 退款进度

`GET /api/v1/refunds/{refundId}`

**响应 200**

```json
{
  "code": "OK",
  "requestId": "req_r_001",
  "data": {
    "refundId": "70000088",
    "refundNo": "RF202611270000088",
    "orderId": "900000123",
    "refundStatus": "PROCESSING",
    "refundCny": { "amount": 66656, "currency": "CNY" },
    "refundDisplay": { "amount": 9242, "currency": "USD" },
    "refundEtaWorkdays": "7_15",
    "events": [
      { "eventCode": "REFUND_REQUESTED", "at": 1764177000000, "params": {} },
      { "eventCode": "REFUND_ACCEPTED", "at": 1764177120000, "params": {} }
    ]
  }
}
```

支持 ETag。前端轮询间隔 5s，最多 10 分钟后改为「进度页手动刷新」。

---

### 5.7 条款查询（唯一返回定稿文本的接口）

`GET /api/v1/terms?scene=BOOKING&lang=en-US`

**响应 200**

```json
{
  "code": "OK",
  "requestId": "req_t_001",
  "data": {
    "scene": "BOOKING",
    "lang": "en-US",
    "version": "cn-2026-11-01",
    "effectiveAt": 1761907200000,
    "approvedBy": "legal-en-01",
    "sections": [
      { "sectionCode": "CANCEL_POLICY", "content": "Free cancellation until 18:00 hotel local time..." },
      { "sectionCode": "REFUND_RULE", "content": "Refunds are returned in the original payment currency..." }
    ]
  }
}
```

- `content` 是法务审核定稿，**不是机器翻译结果**，且不参与前端 SDK 翻译（标记 `notranslate`）。
- `lang` 无定稿版本时返回 `TERMS_LANG_UNAVAILABLE`，前端回退到有定稿的语言并提示。
- 前端展示时应同时提供中文原文入口，但以用户选定语言的定稿为确认对象。

---

### 5.8 支付回调（内部）

`POST /api/v1/internal/payments/callback`

请求头带支付网关签名；body 含 `payNo`, `orderNo`, `payAmount`, `currency`, `paidAt`, `sign`。

**签名口径**：`sign = HMAC-SHA256(secret, canonical(body))`，`canonical` 为 body 中**去掉 `sign` 字段后按字段名排序**的 JSON。双方必须用同一规则，避免字段顺序影响验签。

响应固定 `{"code":"OK"}`，即使重复回调也返回成功，避免支付网关无限重试。金额不符时返回 `AMOUNT_MISMATCH` 并触发电话告警，不写库。

---

### 5.9 当前用户订单列表

`GET /api/v1/orders`

| query | 必填 | 默认 | 约束 |
|---|---|---|---|
| `cursor` | 否 | — | 上一页返回的 `nextCursor`，不透明字符串；服务端解码为内部订单 id，非法值 400；**禁止客户端传 userId** |
| `limit` | 否 | `20` | 1–100（`params.field=limit`），超出即 400，不静默截断 |
| `status` | 否 | — | `orderStatus` 枚举之一，大小写不敏感；非法值 400（`params.field=status`） |

- 用户身份**只从 `Authorization` 推导**，不带 userId 参数；结果只包含当前用户的订单，跨用户数据任何情况下都不返回。
- 按订单内部 id 倒序（最新在前）做 keyset 分页；服务端多取 1 条判断 `hasMore`，不额外返回。
- `nextCursor` 为 `null` 表示没有下一页；`orders` 为空数组表示无订单，不是错误。
- **`status=PAID` 过滤通常为空**：`PAID` 在状态机里是秒级瞬态——支付回调写入后，outbox 处理器（1s 轮询）立刻把酒店确认推进为 `CONFIRMED`，实测 `PAY_SUCCEEDED → HOTEL_CONFIRMED` 间隔约 0.7s。前端「已支付 / 待入住」请按 `CONFIRMED` 查，「待支付」按 `PENDING_PAY` 查；下文示例 JSON 里的 `PAID` 只表示枚举取值，不代表该状态会长期驻留。
- 只读接口：不写库、不占库存、不发消息；不返回入住人证件、条款快照或退款详情（这些走详情接口）。

```json
{
  "code": "OK",
  "requestId": "req_01J9Z...",
  "data": {
    "orders": [{
      "orderId": "12",
      "orderNo": "INB20261127...",
      "orderStatus": "PAID",
      "hotel": { "hotelId": "88210031", "nameOriginal": "北京王府井半岛酒店", "nameEn": "The Peninsula Beijing" },
      "stay": { "checkInAt": 1764172800000, "checkOutAt": 1764345600000, "hotelTz": "Asia/Shanghai" },
      "total": { "amount": 123456, "currency": "CNY" },
      "createdAt": 1764000000000,
      "updatedAt": 1764000000000,
      "version": 2
    }],
    "nextCursor": "MTI=",
    "hasMore": false,
    "serverTime": 1764000000000
  }
}
```

字段说明：

| 字段 | 类型 | 说明 |
|---|---|---|
| `orders` | array | 当前用户订单摘要，按 id 倒序 |
| `nextCursor` | string / null | 下一页游标；`null` = 已到末页 |
| `hasMore` | boolean | 是否还有下一页；与 `nextCursor` 一致 |
| `serverTime` | number | epoch millis，校时基准 |
| `orders[].orderId` / `orderNo` / `orderStatus` | string | 对外 ID 一律字符串；状态见 §3.1 |
| `orders[].hotel` | object | `hotelId` / `nameOriginal` / `nameEn`；主档暂缺时名称字段显式为 `null`，前端按三态隐藏，不让整页失败 |
| `orders[].stay` | object | `checkInAt` / `checkOutAt`（绝对时间戳）+ `hotelTz`（IANA）；**不下发展示时区**，详情接口才有 |
| `orders[].total` | object | CNY 对账金额 |
| `orders[].createdAt` / `updatedAt` / `version` | number | 列表排序与详情页 ETag 对齐用 |

**错误**：`UNAUTHORIZED`、`INVALID_PARAM`（`limit` / `cursor` / `status`）；不产生 `FORBIDDEN` / `ORDER_NOT_FOUND`（用户维度天然隔离，空列表不是错误）。

---

### 5.10 酒店列表（列表页）

`GET /api/v1/hotels`

| query | 必填 | 默认 | 约束 |
|---|---|---|---|
| `checkInAt` | 否 | — | epoch millis；与 `checkOutAt` 同时传才推导晚数，否则按 1 晚 |
| `checkOutAt` | 否 | — | 必须 > `checkInAt`，否则 400（`params.field=checkOutAt`）；晚数上限 30 |
| `zone` | 否 | 不限 | 商圈短码，可多值（重复 `zone=` 或逗号分隔）；取值见响应 `filters` 中 `ZONE` 组的 `optionCode` |
| `star` | 否 | 不限 | 星级，可多值；只接受 `STAR` 组里定义过的值，`star=9` → 400 |
| `price` | 否 | 不限 | 每晚价格区间的 `optionCode`（如 `PRICE_500_1000`）；**区间阈值由服务端定义**，前端不得自定义 min/max |
| `score` | 否 | 不限 | 评分区间的 `optionCode`（如 `SCORE_GE95`）；同上，不接受自定义阈值 |
| `keyword` | 否 | 不限 | 匹配酒店原名、英文名、商圈名；≤64 字符，超出 400 |
| `sort` | 否 | `recommended` | `recommended`（价格升序）/ `priceAsc` / `priceDesc` / `scoreDesc`；其他值 400 |
| `offset` | 否 | `0` | 跳过的条数；不传或 0 表示从头开始。筛选或排序变化后前端必须归零 |
| `limit` | 否 | `10` | 本页条数；1–50，超出即 400（`params.field=limit`），不静默截断 |

**筛选与计数口径**（v1.10）

- **筛选项由服务端下发**（响应 `filters`），前端只回传 `optionCode`。价格与评分的 `[min,max)` 存在 `hotel_filter_options`，
  两端共用同一份数据，避免「文案改了阈值没改」的漂移。
- **计数是 facet 口径**：某选项的 `count` = 应用「其他维度 + 关键字」但**不含本维度**时的命中数，
  即用户点下去会看到多少家，不是全量里的静态分布。
- **排序在服务端**：前端不得对返回数组二次排序，否则与 facet 计数、分页语义会不一致。
- **多选语义**：`ZONE` / `STAR` 为多选（组内 OR）；`PRICE` / `SCORE` 为单选（互斥）。
  `count=0` 且未选中的选项前端应置灰不可点。
- 筛选为**纯内存过滤**（候选集上限 100 条）：facet 计数需要对每个选项反复过滤「排除自身维度」的集合，
  走 SQL 会变成按选项数次查询，反而更慢。超过该量级时再改为 SQL 下推 + 独立 facet 接口。
  分页只在过滤与排序**之后**切结果集，facet 计数与 totalCount 不受分页影响。

**错误**：`UNAUTHORIZED`；`INVALID_PARAM`（`checkOutAt` / `star` / `price` / `score` / `sort` / `keyword` / `limit` / `offset`）。

- 只返回 `accepts_foreign_guest=1` 的酒店（入境游硬闸门，与询价阶段 `HOTEL_NOT_ELIGIBLE` 判定同源）；不返回内宾专属酒店。
- 排序：`nightly_minor` 升序，同价按 `hotel_id` 升序。
- **分页**：offset 分页，默认每页 10 条、上限 50。服务端多取 1 条判断 `hasMore`，多取的那条不返回；
  `nextOffset` 由服务端给出（下一页起点，无下一页时为 `null`），前端**不自行推算** offset。
  `totalCount` 与 facet 计数都按**全量命中**算，不随分页变化；只有 `items` 是当前页。
  候选集仍是内存过滤（上限 100 条），分页只切结果集，不改筛选语义。
- **总价由服务端计算**：`(nightly + taxPerNight) × nights`，前端**禁止**自行乘算或做展示币种换算。
- `defaultRoomTypeId` 为**供应侧占位值**（当前固定 `STANDARD`）：供应系统尚未提供房型清单，接入 `room_types` 后改为返回该酒店首个可售房型。**待契约方确认**。
- 只读接口：不查库存、不锁房、不写库。

```json
{
  "code": "OK",
  "requestId": "req_4f05...",
  "data": {
    "currency": "CNY",
    "nights": 2,
    "totalCount": 1,
    "items": [{
      "hotelId": "88210031",
      "nameOriginal": "北京王府井半岛酒店",
      "nameEn": "The Peninsula Beijing",
      "addressOriginal": "北京市东城区金宝街67号",
      "phoneIntl": "+86-10-65128888",
      "timezone": "Asia/Shanghai",
      "acceptsForeignGuest": true,
      "allowedDocTypes": ["PASSPORT", "HKMO_PERMIT", "TW_PERMIT"],
      "nightly": { "amount": 56800, "currency": "CNY" },
      "taxPerNight": { "amount": 4928, "currency": "CNY" },
      "total": { "amount": 123456, "currency": "CNY" },
      "defaultRoomTypeId": "STANDARD",
      "positionDesc": "鄰近王府井步行街 | 故宮（東門）",
      "star": 5,
      "score": 9.6,
      "scoreLabel": "极好",
      "reviewCount": 7850,
      "imageUrl": "https://ak-d.tripcdn.com/images/...jpg",
      "deleteTotal": { "amount": 69000, "currency": "CNY" },
      "cityCode": "BJ", "cityName": "北京", "cityNameEn": "Beijing",
      "zoneCode": "BJ_WANGFUJING", "zoneName": "王府井"
    }],
    "filters": [
      {
        "groupCode": "ZONE", "groupName": "商圈", "groupNameEn": "Area",
        "filterType": "ENUM", "multiSelect": true,
        "options": [
          { "optionCode": "SZ_LUOHU", "optionName": "罗湖口岸/火车站", "optionNameEn": "Luohu Port / Railway Station", "count": 3, "selected": false },
          { "optionCode": "SZ_HQB", "optionName": "华强北商业区", "optionNameEn": "Huaqiangbei", "count": 2, "selected": false }
        ]
      },
      {
        "groupCode": "PRICE", "groupName": "每晚价格", "groupNameEn": "Price per night",
        "filterType": "RANGE", "multiSelect": false,
        "options": [
          { "optionCode": "PRICE_LT300", "optionName": "¥300 以下", "optionNameEn": "Under ¥300", "count": 2, "selected": false },
          { "optionCode": "PRICE_500_1000", "optionName": "¥500–1000", "optionNameEn": "¥500–1000", "count": 6, "selected": true }
        ]
      }
    ],
    "appliedFilters": {
      "zone": [], "star": [], "price": "PRICE_500_1000", "score": null,
      "keyword": null, "sort": "recommended"
    },
    "serverTime": 1795886946839
  }
}
```

字段说明：

| 字段 | 类型 | 说明 |
|---|---|---|
| `currency` | string | 金额币种，当前固定 `CNY` |
| `nights` | number | 服务端推导的晚数（1–30），前端展示以此为准 |
| `totalCount` | number | 当前条件下酒店总数（全量命中数，不随分页变化） |
| `items[].nightly` / `taxPerNight` / `total` | object | 均为整数最小单位（分）；`total` 为整段入住总价 |
| `items[].acceptsForeignGuest` | boolean | 当前恒为 `true`（已过滤）；保留字段供未来放开内宾场景 |
| `items[].allowedDocTypes` | string[] | 该酒店接受的证件类型，枚举见 §3.4 |
| `items[].timezone` | string | IANA 时区，列表卡片展示酒店当地时间用 |
| `defaultRoomTypeId` | string | 跳转询价时的房型入参占位值，见上「待确认」 |
| `items[].positionDesc` | string? | 位置亮点文案，比完整地址更适合卡片；为 `null` 时前端回落 `addressOriginal` |
| `items[].star` | number? | 星级 3/4/5；`null` 表示供应侧未标注，前端不渲染星级块（**不得显示 0 星级**） |
| `items[].score` / `scoreLabel` | number? / string? | 住客评分 0–10 与档位文案；两者同源供应侧，不按分数本地推导档位 |
| `items[].reviewCount` | number? | 评价条数；与 `score` 配套展示 |
| `items[].imageUrl` | string? | 首图；`null` 时前端用文字占位，**禁止伪造图片** |
| `items[].deleteTotal` | object? | 划线原价（促销前总价，CNY 分）；`null` 表示无促销，前端不渲染删除线 |
| `items[].cityCode` / `cityName` / `cityNameEn` | string? | 城市标识与中英文名 |
| `items[].zoneCode` / `zoneName` | string? | 商圈短码与简体名；`zoneCode` 与筛选选项 `optionCode` 对应 |
| `filters[]` | array | 筛选框定义，见上「筛选与计数口径」；为**服务端唯一事实源**，前端不得硬编码 |
| `filters[].filterType` | string | `ENUM`（离散值，比对字段）或 `RANGE`（区间，比对数值） |
| `filters[].multiSelect` | boolean | 是否多选：`ZONE` / `STAR` 为 `true`，`PRICE` / `SCORE` 为 `false` |
| `filters[].options[].count` | number | facet 计数（选中其他维度后本项还能命中多少），见口径说明 |
| `filters[].options[].selected` | boolean | 回显当前选中态，便于前端直接渲染而不必自行比对 |
| `appliedFilters` | object | 回显本次生效的条件，用于「已选条件」栏与分享链接还原 |

> **数据来源与币种**：本地种子分两批共 **34 家深圳酒店** —— `V901`（`hotel-list.json` 12 家）+ `V903`（`hotel-list-2.json` 9 家、`hotel-list-3.json` 13 家），
> 另有 `V900` 的 1 家北京酒店（无星级/评分，用于验证缺失降级）。所有样本均为 HKD 报价。
> 该样本为 HKD 报价，`nightly_minor` / `tax_per_night_minor` / `delete_total_minor` 按 1 HKD = 0.92 CNY 折算为 CNY 分（种子占位汇率，
> 与 `fx_rates` 的 `fx_hkd` 同口径），原值另存 `source_currency` / `source_nightly_minor` 便于溯源。
> 酒店名与地址保留供应侧原文（繁体），不做简繁转换，避免与酒店确认单不一致；因此**简体关键字搜不到繁体店名**，
> 而 `zoneName` 存的是简体，简体商圈名可以直接命中。

**与携程列表契约（`20261127/interface-contract/hotel-list.json`）的字段映射**

列表页设计按携程酒店列表实现，展示位字段按下列对应关系落地；本项目供应侧暂缺的字段为**可选**，缺失时前端隐藏该区块，**禁止**补 0、补假文案或占位图以外的伪造数据。

| 本项目字段 | 携程契约来源 | 当前供应侧 |
|---|---|---|
| `nameOriginal` | `hotelInfo.nameInfo.name` | 有 |
| `nameEn` | `hotelInfo.nameInfo.enName` | 有 |
| `positionDesc` | `hotelInfo.positionInfo.positionDesc` | 无（前端回退展示 `addressOriginal`） |
| `star` | `hotelInfo.hotelStar.star` | 无 |
| `score` / `scoreLabel` | `commentInfo.commentScore` / `commentDescription` | 无 |
| `reviewCount` | `commentInfo.commenterNumber`（去千分位转 number） | 无 |
| `imageUrl` | `hotelInfo.hotelImages.url` | 无（前端渲染字母渐变占位） |
| `nightly` | `roomInfo[0].priceInfo.price` | 有 |
| `total` | `priceInfo.priceExplanation` 中的「总额（连税及附加费）」 | 有（服务端算） |
| `deleteTotal` | `priceInfo.deletePrice`（划线原价） | 无 |

- **金额口径差异**：携程契约 `price` 为「元」，本项目一律用整数**分**（§3.5），字段名与结构不照搬，语义对应。
- **排序**：服务端按每晚价升序返回；前端「综合 / 价格低到高 / 价格高到低」只做展示排序，不回源。
- **不做的部分**：筛选、位置、钻级、优惠标签、图片懒加载 CDN 等依赖供应侧数据，当前不实现，避免出现点击无效的假控件。

**错误**：`UNAUTHORIZED`、`INVALID_PARAM`（`checkOutAt`）；空列表返回 `items: []`，不是错误。

---

## 6. 前端文案映射约定（契约的一部分）

前端维护一张 `code → 中文模板` 表，模板使用命名参数插值，禁止字符串拼接：

```ts
// zh-CN.ts
export const zh = {
  ORDER_STATUS_CONFIRMED: '酒店已确认',
  EVENT_HOTEL_CONFIRMED: '酒店已确认订单',
  CANCEL_FEE_FIXED: '取消费 {amount} {currency}',
  CANCEL_FREE_DEADLINE: '{date} {time}（酒店当地时间）前可免费取消',
  REFUND_ETA: '预计 {days} 个工作日到账',
  ERROR_PENALTY_CHANGED: '罚金已变化，请重新确认',
} as const;
```

- `amount` / `currency` / `date` / `time` 由 `params` 或前端格式化后的数值填入。
- 句子顺序在翻译后会变化，所以必须整句插值，不能拆成多个文本节点拼接。
- 文案变更只改前端文案表，不改接口。

---

## 7. 版本与兼容

- 接口版本走 URL 前缀 `/api/v1/`。新增字段不破坏旧客户端；删除字段需等 `X-Client-Version` 低版本占比 < 1%。
- 枚举新增值对旧客户端按「未知状态」处理，展示降级文案，不崩溃。
- 错误码新增不影响旧客户端：未知 code 统一落到通用错误页。
- 条款版本与取消策略版本独立演进，均通过订单快照固化，不随服务端升级改变历史订单口径。
- **最低支持版本**：`h5.3.0.0`。低于此版本的客户端缺少条款勾选字段，创建订单走降级路径（拒绝并引导升级）。
- **存量接口加新校验**：先告警 7 天 → 灰度拒绝 1% → 10% → 全量拒绝；不允许一次上线直接强校验。
- **回滚兼容**：回滚后新字段仍留在库中且可空，旧版本忽略即可；双写过渡期以订单快照为权威源。

---

## 8. 服务端实现同步记录（v1.1）

> 对应后端技术方案 §16.4 的同步待办，落地于 `servers/`。以下为**实现新增的契约细节**，接口字段本身未变更。

| 项 | 落地方式 |
|---|---|
| `IDEMPOTENCY_PROCESSING` / `IDEMPOTENCY_PROCESSING_FAILED` | 已补入 §4 错误码表；首次处理失败落 `FAILED`，同 key 再请求返回后者 |
| 支付结果查询 | 已新增 §5.3.1 `GET /orders/{orderId}/pay-result` |
| `X-Server-Time` | 详情、退款的 200 与 304 响应均下发；304 无 body 时以该头校时 |
| 询价限频 | 用户维度 1 分钟 20 次（v1.11 由 3 次上调，3 次不足以支撑提单页改日期/人数/刷新等正常操作），超限 `RATE_LIMITED` + `retryAfterMs`；**参数校验在限流之前**，日期倒置/人数越界不计入配额 |
| 414 超长 URL | 新增 `URI_TOO_LONG`；body 64 KB / header 8 KB 超限仍为 `PAYLOAD_TOO_LARGE` |
| 最低客户端版本 | `X-Client-Version` 必填且不得低于 `h5.3.0.0`，否则 `INVALID_PARAM`（`field=X-Client-Version`） |
| 支付回调签名 | 见 §5.8：去 `sign` 字段后按字段名排序再取 HMAC-SHA256 |
| 退款金额口径 | 退款单同时存 `payAmount`（支付币种退款额）与 `refundCny`（对账口径）；折算顺序见后端方案 §7.3 |
| 证件唯一性 | `order_guests` 以 `doc_no_hash`（证件号 SHA-256）建唯一索引，密文列不参与唯一键 |

### 8.1 接口自测对齐（v1.2）

| 项 | 落地方式 |
|---|---|
| null 语义 | 全局序列化改为输出 null：`pay-result.paidAt=null` 表示未支付、`detail.refund=null` 表示无退款，前端以「字段存在且为 null」判断，不用 `undefined` |
| 金额对象字段集 | v2.0 起金额只含 `amount/currency`（恒为 CNY），不存在 display / refundDisplay / fxMode 等汇率字段 |
| 取消响应字段集 | 严格按 §5.5：`calculatedAt/isFreeCancel/freeCancelDeadlineAt/policyVersion` 只在试算返回 |
| 入住人校验 | 统一返回 `GUEST_DOC_INVALID`，`params` 含 `guestIndex/reasonCode/field`，不由 Bean Validation 抢先报 `INVALID_PARAM` |
| 一价多单 | 下单成功即消费库存预占，同一 `quoteId` 再次下单返回 `ROOM_UNAVAILABLE` |
| 缺参与类型错误 | 缺 query 参数、路径参数类型不匹配一律 400 + `params.field`，不落 500 |
| 支付回调入参 | 缺 `payNo/orderNo/payAmount/currency/paidAt/sign` 任一字段返回 400 + `params.field` |

全量用例与未覆盖分支见同目录 `api-self-test-report.md`。

### 8.2 未覆盖分支补齐（v1.3）

| 项 | 落地方式 |
|---|---|
| `CANCEL_DEADLINE_PASSED` 收敛 | 从 §4 错误码表与 §5.4 错误列表移除。免费取消截止已过统一由试算 200 + `isFreeCancel=false` + 非零 `penalty` 表达；服务端不再产出该 code，前端如需提示沿用本地文案 key |
| `PRICE_CHANGED` | 下单前按订单快照重算供给价，与报价总额不一致即 400 + `params.newAmount`，不落任何订单；首单失败后同 key 重放返回 `IDEMPOTENCY_PROCESSING_FAILED` |
| `QUOTE_EXPIRED`（超时） | 报价快照 `expireAt` 已过与「非本人报价」返回同一 code（400），换 key 也不能复活同一快照 |
| `IDEMPOTENCY_PROCESSING` | 同 key 首单在途时第二个请求返回 409；首单 DONE 后重放返回同一 `orderId`，全程只落一单 |
| `refundUnavailable` 降级 | 退款子查询抛异常时详情页仍返回 200，`refund=null` + `refundUnavailable=true`，金额/行程/时间线/入住人区块照常 |
| 覆盖用例 | `servers/src/test/java/com/workbuddy/inbound/UncoveredBranchTest.java`（5 个用例） |


### 8.3 订单列表接口落地（v1.7）

| 项 | 落地方式 |
|---|---|
| 接口 | `GET /api/v1/orders`，见 §5.9；用户身份取 `RequestContext`，不接收 `userId` |
| 分页 | keyset（id 倒序 + 不透明 base64 游标）；`limit` 默认 20、最大 100，多取 1 条判 `hasMore` |
| 查询优化 | 酒店主档一次 `IN` 批量取回，避免逐单查库；主档缺失时名称字段为 `null` |
| 字段裁剪 | 列表不含入住人证件、条款快照、退款详情；这些字段只在详情/退款接口出现 |
| 错误 | `INVALID_PARAM` 覆盖 `limit`（0/101/非数字）、`cursor`（非法 base64/负数）、`status`（非枚举值） |
| 覆盖用例 | `ApiContractConformanceTest#orderListFieldsAndPagination`：字段、分页、过滤、跨用户隔离、空列表与 5 个参数反例 |

### 8.4 `{orderId}` 兼容订单号（v1.8）

| 项 | 落地方式 |
|---|---|
| 变更 | §5.3 / §5.3.1 / §5.4 / §5.5 四个端点的 `{orderId}` 由 `long` 改为 `String`，经 `OrderRefResolver` 解析后再进入业务层（见 §5.3「路径参数」） |
| 解析规则 | 路径参数一律按字符串处理，不判数字格式：1–19 位纯数字且装得进 `long` → 主键；其余任何值 → 按 `order_no` 精确匹配（大小写不敏感）；两路都没命中 → `404 ORDER_NOT_FOUND`。`400 INVALID_PARAM` 只留给超 64 字符的入参 |
| 不放松约束 | 解析只做定位，存在性与归属仍由 `findOrderByIdAndUser` 判定，`403` / `404` 语义与传主键完全一致 |
| 幂等一致 | `POST /cancel` 幂等指纹按解析后的主键计算，订单号与主键写同一 `X-Idempotency-Key` 命中同一条记录，可互换重放 |
| 兼容性 | 纯数字主键路径行为不变；原先 `400` 的非数字入参（`abc`、20 位数字段）改为 `404 ORDER_NOT_FOUND`，与「资源不存在」语义统一。响应体字段无变化，`orderId` 仍下发主键字符串 |
| 覆盖用例 | `ApiContractConformanceTest#orderRefAcceptsIdAndOrderNo`：三种写法（id / 大写订单号 / 小写订单号）同数据、4 端点一致、幂等重放、他人订单号 403、`abc` / 20 位数字段 / 不存在订单号一律 404、超 64 字符 400 |

### 8.5 路由级 404（v1.9）

| 项 | 落地方式 |
|---|---|
| 问题 | Spring Boot 3.2 起未匹配的请求会落到静态资源链抛 `NoResourceFoundException`，被 `GlobalExceptionHandler` 的 `Exception` 兜底捕获后返回 `500 INTERNAL_ERROR`，把「接口未注册/路径拼错」伪装成「服务异常」 |
| 变更 | `GlobalExceptionHandler` 新增对该异常的独立处理：返回 `404 ROUTE_NOT_FOUND`，日志降为 `WARN`（只记方法与路径，不打堆栈），指标计入 `api_error_total{code="ROUTE_NOT_FOUND"}` |
| 与 `ORDER_NOT_FOUND` 的区别 | `ROUTE_NOT_FOUND` 是路由不存在（前端/部署问题）；`ORDER_NOT_FOUND` 是路由存在但订单/退款单查不到（业务 404）。前端都走 404 分支，但告警口径不同 |
| 鉴权顺序 | 过滤器先于 dispatch，因此无 token 访问不存在的路径仍返回 `401`，不泄露路由表 |
| 覆盖用例 | `HotelListApiTest#unknownPathReturnsRouteNotFound`：`GET /api/v1/nonexistent` → `404 ROUTE_NOT_FOUND` |

### 8.6 酒店列表页落地（v1.10）

| 项 | 落地方式 |
|---|---|
| 数据来源 | `20261127/interface-contract/hotel-list.json` 的 12 家深圳酒店 → `db/seed/V901__hotel_list_seed.sql`；字段提取口径：`hotelInfo.summary.hotelId`、`nameInfo.name/enName`、`positionInfo.cityName/zoneNames[0]/positionDesc/mapCoordinate(WGS84)`、`hotelStar.star`、`commentInfo.commentScore/commentDescription/commenterNumber`、`hotelImages.url`、`roomInfo[0].priceInfo.price/priceExplanation/deletePrice` |
| 币种 | 样本为 HKD；`nightly_minor` 等按 **1 HKD = 0.92 CNY** 折算为 CNY 分，原值存 `source_currency` / `source_nightly_minor`。汇率同时写入 `fx_rates` 的 `fx_hkd`（`rate=1.086957` = 1 CNY 兑多少 HKD），保持与全系统「1 quote = rate CNY」的方向一致 |
| 表结构 | `V2__hotel_list_columns.sql` 给 `hotels` 加 18 列（展示位 6、城市/商圈 5、坐标 2、原币种 2、划线价 1、索引 3），全部 NULLABLE，缺失即不渲染 |
| 筛选框 | 新建 `hotel_filter_groups` / `hotel_filter_options` 两表，种子 `V902__hotel_filter_seed.sql`：ZONE 7 项、STAR 3 项、PRICE 4 档、SCORE 2 档 |
| 接口 | `GET /api/v1/hotels` 扩展 6 个查询参数（`zone` / `star` / `price` / `score` / `keyword` / `sort`），响应新增 `filters` / `appliedFilters` 与 12 个展示字段 |
| 筛选实现 | `HotelQueryService` 内存过滤 + facet 计数 + 排序；排序白名单之外一律 400（不静默回落）；`star` 必须是 `STAR` 组定义过的值 |
| Flyway | 种子占用 V900+ 段，新增 DDL 的 V2 版本号低于已应用的 V900，故开启 `spring.flyway.out-of-order=true`（`FLYWAY_OUT_OF_ORDER` 可覆盖），否则存量库启动会报 `Detected resolved migration not applied` |
| 边界数据 | 既有 `88210031`（北京半岛）只有名称与价格，`star`/`score`/`imageUrl` 保持 NULL —— 按「缺失不补假数据」约定，前端降级不渲染；`88210032` 仍是内宾专属，不进入列表 |
| 覆盖用例 | 后端 `HotelListApiTest` 10 例（字段完整性、facet 计数、多选商圈、星级、价格/评分区间、两种排序、NULL 评分排最后、关键字三来源、4 类非法值、倒置日期、路由 404）；前端 `test/hotel-list.test.tsx` 7 例（展示、排序下发、多选、单选与禁用、清空、空态、错误态） |
| 关键字限制 | 酒店名是供应侧**繁体**原文，简体「希尔顿」搜不到「希爾頓歡朋」；简繁归一应由前端输入侧处理（当前未做），商圈名是简体可直接命中 |

### 8.7 询价限流口径调整（v1.11）

| 项 | 落地方式 |
|---|---|
| 现象 | 提单页 `POST /orders/quotes` 返回 `429 RATE_LIMITED`，前端提示「请求过于频繁」 |
| 根因 | 配额为 **3 次/分钟/用户**，只能容纳「进页面 + 改一次条件」；提单页改日期/人数/币种、刷新、来回切酒店，一分钟十几次是常态。叠加两个放大因素：① 限流位于参数校验**之前**，连填错参数也扣额度；② 前端报价 `useQuery` 无 `staleTime`，重新挂载即重新询价 |
| 变更 1 | `app.quote-limit-per-minute` 3 → **20**（可用 `QUOTE_LIMIT_PER_MINUTE` 覆盖），依据：人工操作上限约 10–15 次/分，20 次仍能挡住脚本刷单 |
| 变更 2 | `QuoteService.quote` 把限流移到三个参数校验之后 —— 日期倒置 / `guestCount` 越界 / 不消耗配额；通过校验后才计数（询价会落 `quotes` 快照，属真实写入消耗） |
| 变更 3 | 前端 `CheckoutPage` 的报价查询加 `staleTime: 60_000`：报价本身有有效期，1 分钟内同参数复用缓存，避免切走再回来重复询价 |
| 不变 | `retryAfterMs` 仍固定 60 000（`InMemory` 实现不返回窗口剩余时间）；前端倒计时与重试入口行为不变 |
| 覆盖用例 | `ApiContractConformanceTest#quoteIsRateLimitedPerUser`（循环次数改为读配置，不再写死 3）、`#invalidQuoteDoesNotConsumeQuota`（连发 25 次非法请求后仍能正常询价） |
| 实测 | 连续 23 次合法询价：前 20 次 200，第 21 次起 429；连发 25 次日期倒置全 400 且随后一次合法询价 200 |

> 完整排查过程、五种负载下的压测数据与遗留问题，见 `./pricing-rate-limit-429-fix-and-load-test.md`。

### 8.8 酒店列表第二批数据（v1.12）

| 项 | 落地方式 |
|---|---|
| 数据来源 | `hotel-list-2.json`（9 家）+ `hotel-list-3.json`（13 家），与首批按 `hotel_id` 去重后 **22 家全部新增**，无重复 |
| 迁移 | `V903__hotel_list_seed_more.sql`（22 家酒店）、`V904__hotel_zone_filter_more.sql`（9 个新商圈）、`V905__zone_option_bj.sql`（补北京「王府井」选项） |
| 口径 | 与 `V901` 完全一致：HKD → CNY 按 0.92 折算、原值存 `source_*`、名称保留繁体原文、缺失字段留 NULL |
| 商圈扩张 | ZONE 组 7 → **17 项**（深圳 16 + 北京 1）。`sort_no` 按「该商圈酒店数」降序**全量重排**，热门商圈排前面；已有 option_code 不变，前端无感 |
| 补 BJ 选项的原因 | V904 后 ZONE 选项计数合计 34 ≠ totalCount 35 —— 北京酒店的 `zone_code=BJ_WANGFUJING` 没有对应选项，一旦按商圈筛选就会凭空消失。facet 计数必须能覆盖全量，故补 `BJ_WANGFUJING` 项 |
| 已知差异 | `STAR` 组合计仍为 34（北京酒店无星级数据）。这是**数据缺失而非选项缺口**：不提供「未知星级」选项，符合「缺失不补假数据」约定 |
| 数据量变化 | 涉外酒店 13 → **35 家**；价格分档 7 / 10 / 14 / 4；星级 11 / 19 / 4；评分 ≥9.5 共 21 家 |
| 默认排序首项 | 变为 `1347929`（蓝圖雲端酒店，HKD 202 → 18584 分/晚）；最贵仍是 `114945873`（香格里拉，236532 分） |
| 覆盖用例 | `HotelListApiTest` 10 例全部按新数据重算断言（总量 35、ZONE 17 项、多选罗湖+华强北=9、五星 11、<300 元 7 家、≥9.5 共 21 家、评分排序第 35 位为无评分酒店、关键字罗湖 6 家 / 希爾頓 3 家） |
| 数据质量说明 | 两个新文件的城市全部是深圳（`positionInfo.cityName`），无跨城混入；币种全部 HKD，无混币 |

### 8.9 单币种改造（v2.0）

| 项 | 落地方式 |
|---|---|
| 触发 | 提单页 `displayCurrency=CNY` 询价报 503 `FX_RATE_UNAVAILABLE`：`fx_rates` 只存「CNY→外币」，`DbFxGateway` 查「CNY→CNY」永远为空 |
| 决策 | 本服务只处理人民币（CNY 分），**汇率与多币种整体移除**，换汇由上游报价系统与支付网关负责；不做「displayCurrency 恒为 CNY」的兼容方案 |
| 后端删除 | `Gateways.FxGateway` / `DbFxGateway`、`Model.FxRate`、`Money.exchange` / `refundInPayCurrency`；QuoteService / OrderService / CancelService / RefundService / PaymentService / OutboxProcessor 全部去汇率参数；响应删除 `amounts.display`、`refundDisplay`、`fxMode`；`RefundGateway.request` 去掉 currency 参数 |
| 数据库 | `V906__drop_fx.sql`：DROP `fx_rates` 表；删除 hotels（source_currency/source_nightly_minor）、quotes（display_currency/currency/rate_id/rate/locked_at）、orders（display_currency/pay_currency/total_currency/pay_amount_minor/fx_rate_id/fx_rate/fx_locked_at）、order_amounts（currency/fx_rate_id）、payments（currency）、refunds（refund_display_minor/display_currency/pay_amount_minor/pay_currency/fx_rate_id/fx_mode）列 |
| 版本号选择 | DROP 放在 **V906** 而非 V3：Flyway 按版本号执行，种子（V900/V901/V903）仍 INSERT 旧列/旧表，先删会让新库在建库阶段失败；906 > 904 保证「先插入、后删除」 |
| 保留字段 | 响应中金额对象仍为 `{amount, currency}`，`currency` 恒为 `"CNY"`（展示用常量，非汇率逻辑）；`payments` 回调校验改为只接受常量 `"CNY"` |
| 顺带修复 | 回调金额校验 `!order.getTotalCurrency().equals(req.currency())` 改为 `!"CNY".equals(req.currency())`；询价入参不再校验币种（DTO 已无字段，旧客户端传了也被忽略） |
| 测试 | 后端 **81 用例全绿**（契约测试断言全部重写：无 display/fxMode；幂等冲突用例改用不同 quoteId 制造差异；TradeRepositoryTest 手工建库序列补 V2/V906）；前端 **65 用例全绿**（删除币种输入框、display 展示块、fxModeKeys） |
| 实测 | 用户原始请求（`displayCurrency=CNY` 询价）→ **200**，`total={amount:53728,currency:"CNY"}`；下单→回调→试算→取消全链路单币种通过，响应无任何汇率字段 |

### 8.10 酒店列表分页（v2.1）

| 项 | 落地方式 |
|---|---|
| 触发 | 列表页一次性拉全量（候选集上限 100 条），首屏渲染全部卡片；H5 首屏只需要前 10 条，其余触底再取 |
| 决策 | **offset 分页**，不用 keyset：列表支持价格 / 评分多排序，keyset 游标在可变排序下难维护；offset + 服务端给 `nextOffset` 足够 |
| 接口变更 | `GET /api/v1/hotels` 新增 `offset`（默认 0）与 `limit`（默认 10，1–50，超出 400）；响应新增 `hasMore`（boolean）与 `nextOffset`（number \| null） |
| 游标口径 | `nextOffset` **由服务端给出**（下一页起点，无下一页时 `null`）。前端**禁止**按「已加载条数」自行推算——末页不满时会重复拉取或漏数据 |
| 计数口径 | `totalCount` 与 facet 计数仍按**全量命中**算，不随分页变化；只有 `items` 是当前页。分页只在过滤与排序**之后**切结果集 |
| 前端落地 | `useHotels` 改 `useInfiniteQuery`（`initialPageParam=0`，`getNextPageParam` 取 `nextOffset`）；筛选条件进 `queryKey`，条件一变分页自动归零；`IntersectionObserver` 哨兵触底加载，`rootMargin: 200px` 提前触发 |
| 错误口径 | `limit` 为 0 或 >50、`offset` 为负 → 400 `INVALID_PARAM`（`params.field` 分别为 `limit` / `offset`），不静默截断 |
| 覆盖用例 | 后端 `HotelListApiTest` +6 例（默认 10 条 / offset 翻页不重不漏 / 末页余数 / 越界返回空 / limit 越界 400 / facet 计数不受分页影响），共 **16 例**；后端全量 **87 例全绿**；前端新增 `hotel-pagination.test.tsx` 4 例，前端全量 **65 例全绿** |
| 实测 | 首屏 `offset=0&limit=10` 返回 10 条；触底依次请求 `offset=10` / `offset=20`，累计 25 条；第 3 次触底无新请求，页面显示「已展示全部住宿」 |

### 8.11 单币种改造的前端收尾（v2.1）

| 项 | 落地方式 |
|---|---|
| 触发 | 8.9 已完成后端单币种改造（`V906` 删掉 `source_currency` 等列、`ErrorCode` 去掉 `FX_RATE_UNAVAILABLE`），但**前端残留**仍在读这些字段，编译不过时只能靠「把类型改成可选」糊过去 |
| 前端清理 | `types.ts` 删 `DisplayMoney` / `QuoteRequest.displayCurrency` / `CreateOrderRequest.displayCurrency` / `CreateOrderData.display` / `amounts.display` / `refundDisplay` / `fxMode`；`codeMap.ts` 删 `FxModeCode` 与 `fxModeKeys`；`zh-CN.ts` 删 9 个多币种词条；`CheckoutPage` 删币种输入框与 display 展示块；`OrderDetailPage` 删 display 展示块；`CancelPage` 删 fxMode 展示 |
| 后端同步 | `TradeRepository.mapHotel` 不再读 `source_currency` / `source_nightly_minor`（`V906` 已删列，不删则查酒店必然 500）；`Model.HotelInfo` 删对应两个字段 |
| 测试同步 | `codeMap.test.ts` 的契约 code 清单去掉 `ORIGINAL_AMOUNT` / `RATE_AT_REFUND` / `FX_RATE_UNAVAILABLE`；`cancel-flow.test.tsx` 去掉退款币种规则断言（后端已无 `fx_mode` 列，永远展示不出来） |
| 结果 | 前端 **65 例全绿**，与 8.9 记录的目标数量一致 —— 8.9 声称已删但代码未落地，本次补齐 |
