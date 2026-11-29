# 入境游酒店交易链路 · 服务端架构与数据流

> 提炼版索引（为什么这么设计 + 最容易踩的坑）：见 `./inbound-hotel-booking-server-key-points.md`

> 版本：v1.0　日期：2026-11-28　范围：`servers/`（inbound-trade-service）全部代码
> 读者：接手服务端的人、做联调的前端、做评审的架构
> 配套：`./inbound-hotel-booking-api-contract.md`（对外长什么样）、`./inbound-hotel-booking-backend-design.md`（为什么这么设计）、`./api-self-test-report.md`（测了什么）、`./local-environment-setup-and-startup.md`（怎么跑起来）

这篇文档只回答一个问题：**从 HTTP 请求进来到一行数据落库，代码是怎么一层层流动的**。契约文档讲"接口长什么样"，方案文档讲"为什么这么设计"，本文讲"现在代码到底怎么接的"——包括几处实现与理想设计之间的差别，都会如实标出。

---

## 1. 全貌

### 1.1 技术栈与规模

| 项 | 取值 | 说明 |
|---|---|---|
| 框架 | Spring Boot 3.2.5 | Web + Validation + JDBC + Actuator |
| 语言 | Java 17（编译目标），本地用 JDK 21 运行 | `pom.xml` 里 `<java.version>17</java.version>` |
| 数据库 | MySQL 8（本地 3306）/ H2 2.2 MySQL 模式（测试） | DDL 必须是两者交集 |
| 数据访问 | `JdbcTemplate` + 手写 `RowMapper` | **没有 JPA / MyBatis**，SQL 全部在 `TradeRepository` |
| 迁移 | Flyway 9.22.3 | `db/migration`（生产）/ `db/seed`（本地，V900+） |
| 缓存 / MQ | Redis（限流，默认关）/ Kafka（outbox 投递，默认关） | 默认都不启动也能跑 |
| 文档 | springdoc-openapi 2.6.0 | `/v3/api-docs` + `/swagger-ui/index.html` |
| 观测 | Actuator + Micrometer + Prometheus | `/actuator/health`、`/actuator/prometheus` |
| 规模 | 36 个主类 / 3837 行；12 个测试类 / 2794 行 | `find src/main/java -name "*.java"` |

**没有引入的**：Spring Security（鉴权自己写 filter）、`@Transactional`（全部用 `TransactionTemplate`）、ORM、Spring Batch、分布式锁、链路追踪 SDK（Micrometer Tracing / Sleuth）。

### 1.2 进程内分层

```
Swagger UI / curl / H5 / 支付网关回调
        │
        ▼
① API 层
   ├─ common/RequestContextFilter      最高优先级 Servlet Filter（不是拦截器）
   │    白名单 → 限长 → Bearer 解析 → 公共头校验 → traceId/幂等键 → Context
   ├─ common/GlobalExceptionHandler    @RestControllerAdvice：异常 → 契约错误体 + 打点
   └─ controller/  OrderController(8) · PaymentCallbackController(1) · TermsController(1)
        │
        ▼
② 数据服务层  service/
   ├─ 编排类  QuoteService · OrderService · CancelService · PaymentService
   ├─ 查询类  OrderQueryService · DetailService · RefundService · TermsService
   ├─ 横切类  IdempotencyService（幂等三态）· OrderRefResolver（路径引用解析）
   └─ 后台类  OutboxProcessor · OrderTimeoutTask · MetricsSnapshotTask
        │                                    │
        ▼                                    ▼
③ 领域层  domain/                     ④ 网关层  gateway/
   Model（纯 POJO，428 行）              7 个接口：Supply / Fx / Inventory /
   OrderStatus + OrderStateMachine      Risk / Payment / Refund / Police
   CancelPolicyEngine（罚金/截止/退款）  MessagePublisher（日志桩 / Kafka）
        │
        ▼
⑤ 数据访问层  repository/TradeRepository（499 行，47 个公开方法，全部 SQL 在此）
        │
        ▼
⑥ 数据库层  MySQL 8 / H2(MySQL mode)：18 张业务表 + flyway_schema_history
```

### 1.3 依赖方向铁律

代码里能依赖谁，只有这几条，违反就是架构问题：

| 层 | 允许依赖 | 禁止 |
|---|---|---|
| controller | service、domain.Model、dto | repository（**实际有 0 处直连**）、gateway |
| service | repository、domain、gateway、common | controller、其他 service 的反向调用 |
| domain（Model / 状态机 / 罚金引擎） | common 的 `Money` 等纯函数 | repository、gateway、spring web |
| gateway 实现 | repository、domain | service |
| repository | domain.Model、JdbcTemplate | service、gateway |

`Service` 之间没有互相注入，横向编排（如"取消后要退款"）靠 **outbox 事件**解耦，不靠 A 调 B。

---

## 2. 请求进来之后（竖切）

### 2.1 过滤器链：所有业务请求的唯一入口

`RequestContextFilter`（`@Order(HIGHEST_PRECEDENCE)`，`OncePerRequestFilter`）在 Spring MVC 之前执行，做四件事，任何一步失败都直接产出契约格式的错误体（通过注入了 `HandlerExceptionResolver`，所以 401/400 走的是和业务异常同一条出口，body 结构一致）。

```
请求
 │
 ├─① 白名单？ uri 前缀命中 → 直接放行，不做任何校验
 │     /api/v1/internal/   支付网关回调，只认 HMAC 签名，不带用户身份
 │     /actuator           探针与指标，内网采集
 │     /swagger-ui /v3/api-docs /swagger-resources /webjars /doc.html
 │
 ├─② 限长（三个阈值）
 │     body   > 64KB → 413 PAYLOAD_TOO_LARGE {limit:"body:64KB"}
 │     header > 8KB  → 413 PAYLOAD_TOO_LARGE {limit:"header:8KB"}
 │     url    > 2KB  → 414 URI_TOO_LONG
 │
 ├─③ 鉴权 + 公共头
 │     Authorization 必须 "Bearer u_" + 纯数字 → 401 UNAUTHORIZED
 │     X-Display-Lang  ^[a-zA-Z]{2,3}(-[a-zA-Z0-9]{2,8})*$  → 400 INVALID_PARAM{field}
 │     X-Display-Tz    ZoneId.of() 能解析
 │     X-Client-Version 非空且 ≥ h5.3.0.0（按数字段逐位比较，不是字符串比较）
 │
 ├─④ 组装 Context → ThreadLocal，回写 X-Trace-Id 响应头
 │     traceId = 请求头 X-Trace-Id 或新生成 req_xxx
 │     idempotencyKey = X-Idempotency-Key（不在此强制，写接口在 service 层校验）
 │
 ▼
DispatcherServlet → Controller → Service → …
 │
 finally: RequestContext.clear()   ← 线程复用必须清，否则串号
```

要点：
- **鉴权不是 Spring Security**，没有 filter chain 配置、没有 `@PreAuthorize`。身份就是 `u_<userId>` 里的数字，**无签名、无过期、无角色**——这是本地联调的实现，生产必须换掉（见 §11.3）。
- 校验顺序固定：先限长、再鉴权、再公共头。所以"超大 body + 无 token"返回 413 而不是 401。
- `Context` 是只读快照，全链路只从 `RequestContext.get()` 取 userId / lang / tz，**任何接口都不接收 userId 参数**。

### 2.2 端点总表

| # | 方法 + 路径 | 入口 | 幂等 | 事务 | 备注 |
|---|---|---|---|---|---|
| 1 | `POST /api/v1/orders/quotes` | `QuoteService.quote` | 否（限流 3/min） | 1 次（写 quotes） | 先占库存再落库，落库失败释放 hold |
| 2 | `POST /api/v1/orders` | `OrderService.create` | **是** `CREATE_ORDER` | 1 次（7 次写 / 6 张表） | 事务外做风控/支付准备 |
| 3 | `GET /api/v1/orders` | `OrderQueryService.list` | — | 无 | keyset 分页 + 酒店主档批量补 |
| 4 | `GET /api/v1/orders/{orderId}` | `DetailService` | — | 无 | ETag/304；`{orderId}` 支持 id 或订单号 |
| 5 | `GET /api/v1/orders/{orderId}/pay-result` | `PaymentService.payResult` | — | 无 | 超时确认路径 |
| 6 | `GET /api/v1/orders/{orderId}/cancel-preview` | `CancelService.preview` | — | 无 | 只算不写 |
| 7 | `POST /api/v1/orders/{orderId}/cancel` | `CancelService.cancel` | **是** `ORDER_CANCEL` | 1 次（7 次写 / 6 张表） | 罚金必须与试算一致 |
| 8 | `GET /api/v1/refunds/{refundId}` | `RefundService` | — | 无 | ETag/304 |
| 9 | `GET /api/v1/terms` | `TermsService` | — | 无 | 唯一返回条款定稿全文的接口 |
| 10 | `POST /api/v1/internal/payments/callback` | `PaymentService.callback` | `pay_no` 唯一 | 1 次（4 次写 / 4 张表） | 走白名单，HMAC 验签，不用 Bearer |
| — | `GET /actuator/health`、`/actuator/prometheus` | Boot 内置 | — | — | 探针/抓取 |
| — | `/v3/api-docs`、`/swagger-ui/**` | springdoc | — | — | 本地调试；生产应关 |

### 2.3 统一响应与错误出口

`ApiResponse.ok(data)` / `ApiResponse.fail(errorCode, params)` 固定四字段 `code / requestId / data / params`，**没有 message**。异常 → HTTP 状态码的映射全部在 `GlobalExceptionHandler`：

| 异常 | 出口 |
|---|---|
| `BizException(ErrorCode)` | 状态码取自 `ErrorCode.status`，body 带 `params` |
| `MethodArgumentNotValidException` | 400 `INVALID_PARAM{field=第一个违规字段}` |
| `MissingRequestHeaderException` | 400 `INVALID_PARAM{field=header 名}` |
| `MissingServletRequestParameterException` | 400 `INVALID_PARAM{field=参数名}` |
| `MethodArgumentTypeMismatchException` | 400 `INVALID_PARAM{field=参数名}`（现在只覆盖 `refundId` 这类数值路径参数，`orderId` 已是字符串） |
| `HttpMessageNotReadableException` | 400 `INVALID_PARAM{field="body"}` |
| 其他 `Exception` | 500 `INTERNAL_ERROR`，`log.error("unhandled exception")` + `api.error` 计数 |

所有错误都会 `metrics.apiError(code)` 打点，这是错误率告警的唯一来源。

> **实测到的已知瑕疵**：body 里的 `requestId` 和响应头 `X-Trace-Id` 目前是**两个独立随机串**（`ApiResponse` 自己 `Ids.requestId()`，与 `Context.traceId` 无关）。客服拿 `requestId` 去日志里搜不到对应的 traceId。见 §11.3 待办 P2。

---

## 3. 数据服务层：每个服务到底动哪些表

| 服务 | 职责 | 读 | 写 | 事务 | 幂等 | 依赖网关 |
|---|---|---|---|---|---|---|
| `QuoteService` | 询价锁价 + 占库存 | hotels, fx_rates, cancel_policies, terms_versions | quotes | 1 | 否 | Supply, Fx, Inventory |
| `OrderService` | 下单 | quotes, hotels, terms_versions | orders, order_guests, order_amounts, order_snapshots, order_events, outbox_events（+ orders 的 CAS 更新） | 1 | `CREATE_ORDER` | Supply, Inventory, Risk, Payment |
| `CancelService` | 取消试算 / 执行取消 | orders, cancel_policies, terms_versions | orders(CAS), refunds, order_snapshots, order_events, refund_events, outbox_events×2 | 1（仅执行取消） | `ORDER_CANCEL` | 无（罚金纯计算） |
| `PaymentService` | 回调落账 / 支付结果查询 | payments, orders | orders(CAS), payments, order_events, outbox_events | 1（仅回调） | `pay_no` 唯一 | Payment（验签） |
| `OrderQueryService` | 当前用户订单列表 | orders, hotels | — | 无 | — | 无 |
| `DetailService` | 订单详情 / ETag | orders, order_guests, order_amounts, order_events, cancel_policies, refunds | — | 无 | — | Supply |
| `RefundService` | 退款进度 / ETag | refunds, refund_events | — | 无 | — | 无 |
| `TermsService` | 条款定稿 | terms_versions, terms_sections | — | 无 | — | 无 |
| `IdempotencyService` | 幂等三态机 | idempotency_keys | idempotency_keys | 自己不开事务（与业务事务解耦） | — | 无 |
| `OrderRefResolver` | 把 `{orderId}` 解析成主键 | orders（按 order_no） | — | 无 | — | 无 |
| `OutboxProcessor` | 异步投递 + 结单 + 警务登记 | outbox_events, orders, refunds, quotes | orders, refunds, order_events, refund_events, outbox_events | 无（每条事件独立） | 靠 CAS + 状态判定 | Inventory, Refund, Police, Publisher |
| `OrderTimeoutTask` | PENDING_PAY 超时关单 | — | orders（批量 UPDATE） | 单语句 | — | 无 |
| `MetricsSnapshotTask` | 堆积类指标 | refunds, outbox_events | — | 无 | — | 无 |

一个规律：**所有"改状态"的写操作都走 `UPDATE … WHERE status=? AND version=?`**，没有一处 `SELECT … FOR UPDATE`，也没有悲观锁。

---

## 4. 四条主数据流

### 4.1 询价：先占库存，再落快照

```
POST /orders/quotes
  │ filter: 鉴权 + 公共头 → Context(userId, lang, tz)
  ▼
QuoteService.quote
  ├─ RateLimiter.allow("quote:"+userId, 3, 60s)       ← 内存滑动窗口，超限 429 RATE_LIMITED
  ├─ 参数校验：checkIn<checkOut、1≤guestCount≤20、币种 3 位
  ├─ SupplyGateway.findHotel(hotelId)                  → 查 hotels；不存在 → 503 DOWNSTREAM_UNAVAILABLE
  ├─ acceptsForeignGuest=false → 400 HOTEL_NOT_ELIGIBLE
  ├─ 房价 = nightly×nights + taxPerNight×nights（全 CNY 分）
  ├─ FxGateway.getRate(displayCurrency, now)           → 查 fx_rates（valid_until>now）
  ├─ repo.findPolicy("cp_8821", 3)                     → 罚金规则 JSON
  ├─ repo.findActiveTermsVersion("BOOKING", lang)      → 无定稿 → 400 TERMS_LANG_UNAVAILABLE
  ├─ InventoryGateway.hold(...)                        → holdToken（内存 Map，进程内）
  ├─ tx { INSERT quotes(...hold_token, rate, expire_at=now+15min) }
  │      失败 → inventory.release(holdToken) 再抛
  └─ inventory.releasePrevious(userId+":"+hotelId, newToken)  ← 同一酒店只保留最新一次占位
         │
         ▼
      200 { quoteId, quoteExpireAt, hotel{8}, amounts{total,display,items[2]}, cancelPolicy{rules}, terms, holdToken }
```

**这条链只有一个写库点**（`quotes` 一行），没有订单。所谓"锁价"= 汇率快照 + 罚金版本 + 15 分钟 `expire_at` 三件套钉在 quotes 上，下单时只认这份快照。

### 4.2 下单：幂等 → 校验 → 一次事务写七处

```
POST /orders  (X-Idempotency-Key 必填)
  ▼
IdempotencyService.execute("CREATE_ORDER", hash(SHA256(请求+userId+lang+tz)))
  ├─ 无记录 → INSERT (scope,user_id,key,hash,status=PROCESSING,expires_at=+7d) 占位
  ├─ 有记录 DONE     → 直接回放 response_json（200，不重复落单）
  ├─ 有记录 FAILED   → 409 IDEMPOTENCY_PROCESSING_FAILED
  ├─ 有记录 PROCESSING 且 <30s → 409 IDEMPOTENCY_PROCESSING
  ├─ 有记录 PROCESSING 且 >30s → 409 IDEMPOTENCY_PROCESSING_FAILED（视为僵死）
  └─ hash 不同      → 409 IDEMPOTENCY_CONFLICT
  ▼
OrderService.doCreateInternal
  ├─ 读 quotes：不存在/不属于我/已过期 → 400 QUOTE_EXPIRED（同一 code，不泄露他人）
  ├─ InventoryGateway.isValid(holdToken) false → 400 ROOM_UNAVAILABLE
  ├─ displayCurrency 与快照不一致 → 400 INVALID_PARAM{displayCurrency}
  ├─ 重算房价 expected ≠ quotes.total → 400 PRICE_CHANGED{newAmount}
  ├─ 条款版本 ≠ 当前 ACTIVE → 400 TERMS_VERSION_EXPIRED{currentVersion}
  ├─ 入住人 7 个字段逐个校验 → 400 GUEST_DOC_INVALID{guestIndex,reasonCode,field}
  │    （人数必须等于 quotes.guest_count；docNo 5–20 位字母数字；证件有效期 ≥ 离店日）
  │    同时算出 docNoMask（E12****78）与 docNoHash（SHA-256）
  ├─ RiskGateway.check(...)                      ← 事务外 RPC
  ├─ PaymentGateway.prepare(orderNo)             ← 事务外 RPC，拿 payParams
  │
  ├─ tx {
  │    INSERT orders(status=CREATED, version=0)
  │    UPDATE orders SET status=PENDING_PAY,version=1 WHERE id=? AND status='CREATED' AND version=0   ← CAS
  │    Batch INSERT order_guests（doc_no_enc = AES-GCM(docNo)）
  │    INSERT order_amounts ×2（ROOM / TAX）
  │    INSERT order_snapshots(CREATE, 金额+汇率+条款+罚金版本)
  │    INSERT order_events(ORDER_CREATED)
  │    INSERT outbox_events(ORDER_CREATED)        ← 供 MQ 投递
  │  }
  │
  └─ InventoryGateway.release(holdToken)          ← 预占转订单，同一 quoteId 再下单会因 hold 失效被拒
         │
         ▼
      200 { orderId, orderNo, orderStatus=PENDING_PAY, payParams, total, display, createdAt, serverTime }
```

**为什么先 `CREATED` 再 CAS 到 `PENDING_PAY`**：`CREATED` 只是插入时的初始值，紧接着用 `version=0` 的 CAS 把它改成 `PENDING_PAY`——这样"订单从出生起就只被 CAS 推进过"，任何绕过状态机的写入都会让后续 CAS 失败。`stateMachine.transition(order, …)` 只同步内存对象，不写库（写库是那句 CAS）。

**事务边界**：`risk.check` 与 `payment.prepare` 两个外部调用**在事务外**，避免长事务占用连接；事务里只有 7 条本地 SQL。

### 4.3 支付回调 → 自动确认 → 警务登记

```
POST /api/v1/internal/payments/callback   （白名单，不用 Bearer）
  ▼
PaymentCallbackController：把 rawBody 原样交给 service（验签必须用原始串，不能先反序列化再拼）
  ▼
PaymentService.callback
  ├─ 6 个字段非空校验 → 400 INVALID_PARAM{field}
  ├─ HMAC-SHA256(除 sign 外字段按名排序的紧凑 JSON, paySecret) ≠ sign → 401 UNAUTHORIZED
  ├─ payments 表已有该 pay_no → 200 {"code":"OK"}（重复回调直接成功，避免网关无限重试）
  ├─ orders 无此 orderNo → 404 ORDER_NOT_FOUND
  ├─ 金额或币种与订单不一致 → 409 AMOUNT_MISMATCH
  ├─ tx {
  │    UPDATE orders SET status='PAID',version=version+1,paid_at=? 
  │      WHERE id=? AND status='PENDING_PAY' AND version=?      ← CAS；更新 0 行=乱序/重复
  │    INSERT payments(pay_no 唯一, raw_callback_json 原样留证)
  │    INSERT order_events(PAY_SUCCEEDED)
  │    INSERT outbox_events(ORDER_PAID)
  │  }
  └─ CAS 失败（订单已取消/已关单）→ 只 log.warn + 计数 duplicate，仍返回 200
  ▼
OutboxProcessor（@Scheduled 每 1s 扫 20 条 PENDING）
  ├─ ORDER_PAID      → orders PAID→CONFIRMED（markConfirmed，只判 status） + order_events(HOTEL_CONFIRMED)
  │                    + 再插一条 outbox(POLICE_REGISTRATION)
  ├─ POLICE_REGISTRATION → PoliceRegistrationGateway.register(order, guests)
  ├─ INVENTORY_RELEASE   → 按 quoteId 释放 hold
  ├─ REFUND_REQUESTED    → 见 4.4
  └─ ORDER_CREATED       → MessagePublisher.publish（日志桩 / Kafka）
      每条事件：成功 → status=SENT；失败 → attempts+1，3 次后 DEAD（人工介入）
```

**这是全系统唯一"PAID 状态"的窗口**：PAID 写进去后，最迟 1 秒就被 outbox 推到 `CONFIRMED`。实测 `PAY_SUCCEEDED → HOTEL_CONFIRMED` 间隔 0.6–1.0 秒，所以按 `status=PAID` 查订单基本查不到（详见契约 §5.9 的说明）。

### 4.4 取消 → 退款 → 结算

```
GET /orders/{id}/cancel-preview            POST /orders/{id}/cancel（幂等 ORDER_CANCEL）
  ▼                                          ▼
读订单（必须属于我）                     校验 cancelReasonCode ∈ 5 个枚举
读 cancel_policies 对应版本                状态必须能到 CANCELLING：
                                            CANCELLING/CANCELLED → 409 REFUND_IN_PROGRESS
  ▼                                          其余（CREATED/PENDING_PAY/CLOSED）→ 409 ORDER_STATUS_CONFLICT
CancelPolicyEngine.preview                 重算罚金，expectedPenalty ≠ 实际 → 409 PENALTY_CHANGED{newPenalty}
  ├─ deadlineAt：                           条款版本变了 → 400 TERMS_VERSION_EXPIRED
  │   deadlineRule=HOTEL_LOCAL_DAY_18:00    tx {
  │     → 入住日当地 18:00 的毫秒时间戳        UPDATE orders CAS(当前状态,version → CANCELLING)
  │   规则解析不出 → 0（视为已过免费期）        INSERT refunds(status=INIT,version=0, 罚金/退款三口径)
  ├─ now < deadline → FREE，罚金 0            INSERT order_snapshots(CANCEL)
  └─ 否则取罚金最高的非 FREE 规则              INSERT order_events(CANCEL_REQUESTED)
       refundCny = 总额 − 罚金                 INSERT refund_events(REFUND_REQUESTED)
       refundPay = 实付 − fx(罚金)             INSERT outbox(REFUND_REQUESTED)
       refundDisplay = pay 币种相同? refundPay  INSERT outbox(INVENTORY_RELEASE)
                       : fx(refundCny)
  ▼                                          }
 200 试算结果                                200 orderStatus=CANCELLING + refundId
                                             ▼
                     OutboxProcessor.handleRefund（每个 REFUND_REQUESTED 事件）
                       ├─ INIT → CAS PROCESSING + refund_events(REFUND_ACCEPTED)
                       ├─ RefundGateway.request(refundNo, 实付额, 支付币种)
                       │    返回 false 且未到 3 次 → 抛异常，事件重试
                       │    返回 false 且已 3 次 → refunds FAILED + order REFUND_FAILED + error 日志（人工介入）
                       └─ true → CAS PROCESSING→SUCCESS + refund_events(REFUND_SUCCEEDED)
                                  + settleOrder: orders CANCELLING→CANCELLED + order_events(ORDER_CANCELLED)
```

退款金额三个口径必须同时落库（`refund_cny_minor` / `refund_display_minor` / `pay_amount_minor`），因为"原路原币种退回"与"展示币种"是两件事，换算顺序不同会产生分位尾差（先按支付币种减罚金，不能拿 CNY 退款额反算）。

---

## 5. 领域模型与状态机

### 5.1 `Model`（428 行，纯 POJO，无注解）

| 内嵌类 | 用途 | 关键字段 |
|---|---|---|
| `HotelInfo` | 供给主档 | hotelId, nameOriginal（中文原文）, nameEn, timezone, acceptsForeignGuest, allowedDocTypes, nightlyMinor, taxPerNightMinor |
| `FxRate` | 汇率快照 | rateId, base/quote, rate, lockedAt, validUntil |
| `CancelPolicy` / `PolicyRule` | 罚金政策 | policyId+version, rulesJson → rules[{penaltyType,beforeHours,feeMinor}], deadlineRule, timezone |
| `Quote` | 报价 | quoteId, userId, 房型, 日期, guestCount, totalMinor, rateId/rate/lockedAt, expireAt, holdToken, policyVersion, termsVersion |
| `Order` | 订单 | id, orderNo, userId, status, **version**, quoteId, 时间/时区/语言, total/pay 双金额, fx 三件套, terms, cancelPolicyVersion, paidAt |
| `Guest` | 入住人 | givenName, surname, docType, docNo（仅入参内存态）, docNoHash, docNoMask, nationality, issuingCountry, docExpireAt, isPrimary |
| `MoneyAmount` | 金额出参 | amount(分), currency, fxRateId, rate, lockedAt（`@JsonInclude(NON_NULL)`，只有 display 金额带汇率） |
| `Refund` | 退款 | id, refundNo, orderId, status, version, 罚金/退款三口径, fxMode, cancelReasonCode |
| `CancelPreview` | 试算结果 | deadline, isFreeCancel, penalty, 退款三口径, fxMode, policyVersion, deadlineRule |
| `TimelineEvent` | 时间线 | eventCode, at（params 恒为空对象） |

约定：**金额一律 `long` 分为单位**；时间一律 epoch millis；所有对外 ID 出参前 `String.valueOf()`。

### 5.2 状态机

主链（一笔正常成交并取消的单）：

```
CREATED ──CAS v0──▶ PENDING_PAY ──支付回调──▶ PAID ──outbox ≤1s──▶ CONFIRMED ──取消──▶ CANCELLING ──退款成功──▶ CANCELLED
```

全部允许的迁移（这张表就是 `OrderStatus.canTransitionTo()`）：

| 当前 | 可迁往 | 谁触发 | 条件 / 结果 |
|---|---|---|---|
| `CREATED` | `PENDING_PAY` | 下单事务 | CAS `status=CREATED AND version=0` |
| `CREATED` | `CLOSED` | （代码允许，当前无触发方） | — |
| `PENDING_PAY` | `PAID` | 支付回调 | CAS `status=PENDING_PAY AND version=?`，且金额/币种一致 |
| `PENDING_PAY` | `CLOSED` | `OrderTimeoutTask` | 每 60s 扫一次，`created_at < now-15min`；**PENDING_PAY 不能主动取消** |
| `PAID` | `CONFIRMED` | outbox `ORDER_PAID` | 只判 `status='PAID'`（幂等） |
| `PAID` | `CANCELLING` | 取消接口 | CAS 当前状态 + version |
| `CONFIRMED` | `CANCELLING` | 取消接口 | 同上 |
| `CANCELLING` | `CANCELLED` | outbox 退款成功 | `settleOrder` CAS |
| `CANCELLING` | `REFUND_FAILED` | outbox 退款 3 次失败 | 同时 `log.error` 要求人工介入 |
| `REFUND_FAILED` | `CANCELLED` | 人工重试后结算 | — |
| `CANCELLED` / `CLOSED` | — | — | 终态 |

`OrderStatus.canTransitionTo()` 是这张图的唯一代码表达；`OrderStateMachine.transition()` 额外校验 `from` 必须等于对象当前状态，否则 409。

**写入方只有 5 处**：下单事务（CREATED→PENDING_PAY）、`casOrderPaid`（→PAID）、`markConfirmed`（PAID→CONFIRMED）、`closeExpiredOrders`（→CLOSED）、`CancelService`/`settleOrder`（→CANCELLING / →CANCELLED / →REFUND_FAILED）。

### 5.3 罚金与退款算法（`CancelPolicyEngine`）

1. **免费取消截止**：`deadlineRule` 优先。`HOTEL_LOCAL_DAY_HH:mm` → 把入住时刻换到酒店时区取当天日期，再拼 HH:mm，得到时间戳。规则写不出来（不认识）→ 返回 `0`，即"免费期已过"，**宁可多收不多少收**，并 `log.error`。
2. **免费段**：`now < deadline` → 取 `penaltyType=FREE` 的规则（没有就补一条 0 罚金）。非免费段 → 取所有非 FREE 规则里**罚金最大**的一条（都没有就按"罚全额"兜底）。
3. **退款三口径**：
   - `refundCny = total_amount_minor − penalty`（下限 0）
   - `refundPay = pay_amount_minor − fx(penalty)`（**先换罚金再减**，不是退款额反算，避免尾差）
   - `refundDisplay = (display == pay 币种) ? refundPay : fx(refundCny)`
   - 换算统一 `BigDecimal.divide(rate, 0, HALF_UP)`（`Common.Money`）。
4. **规则 JSON 解析失败**：返回空规则表 + `log.error`，绝不静默按"免费"放行。

### 5.4 证件号处理（`DocCipher`）

```
入参 docNo（明文，只在 create 请求体里出现）
   ├─ doc_no_enc  = AES-256-GCM(12B 随机 IV + 密文 + 16B tag)   → order_guests.doc_no_enc
   ├─ doc_no_hash = Base64(SHA-256(docNo))                      → 唯一约束 (order_id, doc_type, doc_no_hash)
   └─ doc_no_mask = E12****78                                    → 对外唯一可见形态
```
密文每次随机 IV，所以**不能拿密文做唯一键**，查重靠 hash；详情接口只回 mask。密钥来自 `app.doc-cipher-key`（Base64，必须解出 16/24/32 字节，否则启动即失败）。

---

## 6. 数据库层

### 6.1 表清单（18 张，按角色分四组）

| 组 | 表 | 主键 | 说明 |
|---|---|---|---|
| **主数据**（只读，靠种子/运营写入） | `hotels` | hotel_id | 酒店主档 + 涉外资质 + 允许证件类型 + 房价（分） |
| | `fx_rates` | rate_id | 汇率快照，`valid_until` 判失效 |
| | `cancel_policies` | (policy_id, version) | 罚金规则 JSON + 截止规则 + 时区 |
| | `terms_versions` | (version, scene, lang) | 条款版本，`status='ACTIVE'` 才算可用 |
| | `terms_sections` | (version, lang, section_code) | 条款正文段 |
| **交易事实** | `quotes` | quote_id | 报价快照 + holdToken |
| | `orders` | id（自增）+ order_no 唯一 | 订单主表，`status` + `version` 是并发控制核心 |
| | `order_guests` | id + uk(order_id, doc_type, doc_no_hash) | 入住人，证件密文/hash/mask |
| | `order_amounts` | id | 金额明细（ROOM / TAX） |
| | `order_snapshots` | id | 事实快照：CREATE / CANCEL，举证用 |
| | `order_events` | id | 时间线（前端展示 + 排障） |
| | `payments` | id + pay_no 唯一 | 支付回调留证，`raw_callback_json` 原样存 |
| | `refunds` | id + refund_no 唯一 | 退款单，`status`+`version` CAS |
| | `refund_events` | id | 退款时间线 |
| **支撑** | `idempotency_keys` | uk(scope, user_id, idempotency_key) | 幂等三态机 |
| | `hotel_filter_groups` | group_code | 筛选框分组（ZONE/STAR/PRICE/SCORE），`filter_type` 决定选项语义 |
| | `hotel_filter_options` | (group_code, option_code) | 单个筛选项；RANGE 组的阈值在此，前端只传 option_code |
| **异步** | `outbox_events` | id | 事务内写，后台投递；status PENDING/SENT/DEAD |

### 6.2 关系

```
主数据 → 报价（快照化，全部钉在 quotes 上）
  hotels           ─→ quotes (hotel_id, room_type_id)
  fx_rates         ─→ quotes (rate_id / rate / locked_at)
  cancel_policies  ─→ quotes (policy_id + policy_version)
  terms_versions   ─→ quotes (terms_version)

quotes ─→ orders（quote_id，一价一单，下单即释放 hold）

orders ─┬─→ order_guests       order_id，UK(order_id, doc_type, doc_no_hash)
        ├─→ order_amounts      order_id，ROOM / TAX 两类
        ├─→ order_snapshots    order_id，CREATE / CANCEL 两种快照
        ├─→ order_events       order_id，前端时间线 + 排障
        ├─→ payments           order_no 关联，UK(pay_no) 做回调幂等
        └─→ refunds ──→ refund_events    refund_id

idempotency_keys   无外键：(scope, user_id, idempotency_key) 自洽
outbox_events      多态：aggregate_type=ORDER/REFUND，aggregate_id=orderNo/refundNo，
                   payload 里再带内部 id 供 handler 回查
```

**全库没有外键约束**。一致性靠三点：应用层顺序（先主后子）、`user_id` 过滤、CAS 条件更新。这么做的代价是脏数据不会被数据库拦住，收益是迁移与批量清理简单（本地造数/清库不受约束顺序困扰）。

### 6.3 字段口径

| 口径 | 规则 |
|---|---|
| 金额 | 一律 `BIGINT` 存**最小单位（分）**，字段名带 `_minor`；展示币种金额由服务端算好再下发，前端不再换算 |
| 时间 | 一律 `BIGINT` epoch millis（UTC 含义），字段名 `*_at`；`hotel_tz` / `display_tz` 只用于**渲染与截止时间计算** |
| 并发 | `orders.version` / `refunds.version` 自增，CAS 必带 |
| 状态 | `VARCHAR` 存枚举名，不用数字，便于直接看库 |
| JSON | `payload_json` / `rules_json` / `raw_callback_json` 用 `TEXT`，应用层 Jackson 解析，库里不查 |
| 币种 | `CHAR(3)`，订单同时存 `total_currency`(CNY) 与 `pay_currency`(=display) |

### 6.4 索引与唯一约束

| 表 | 索引/约束 | 支撑的查询 |
|---|---|---|
| orders | UK(order_no) | 回调、详情按订单号、outbox 按订单号 |
| orders | idx(user_id, created_at) | 列表（实际按 id 倒序，此索引服务按用户+时间的将来查询） |
| orders | idx(status, created_at) | 超时关单、堆积统计 |
| order_guests | UK(order_id, doc_type, doc_no_hash) | 同一订单同证件去重 |
| payments | UK(pay_no) | 回调幂等 |
| refunds | UK(refund_no) | 退款回调/查询 |
| idempotency_keys | UK(scope, user_id, key) | 幂等占位唯一性（并发插入冲突即"命中"） |

> 说明：列表分页用的是 `WHERE user_id=? AND id<? ORDER BY id DESC`（keyset），走的是主键，`idx_orders_user_created` 实际没被这条 SQL 用上——它是留给"按用户+时间范围"的将来查询。

### 6.5 迁移策略

- `db/migration/V1__init_schema.sql` 是**基线**，已被执行过的库不允许再改它（Flyway 校验和会报错），改结构必须新增 `V2__…`。
- `db/seed/V900__dev_fixture.sql` 是本地种子，只在 `FLYWAY_LOCATIONS` 含 `classpath:db/seed` 时执行；**V900+ 版本号永久保留给种子**，生产迁移用 V2–V899。
- `baseline-on-migrate=true` + `baseline-version=1`：存量库（有表无历史）跳过 V1，新库照常建表。
- DDL 必须写成 MySQL 8 与 H2(MySQL mode) 的**交集**：禁 `CREATE INDEX IF NOT EXISTS`（MySQL 8 不支持）、禁方言专有语法。

---

## 7. 并发与一致性

### 7.1 幂等（`IdempotencyService`）

三态 + 唯一键 + 超时清扫，写接口（下单、取消）都过这一层：

```
key = (scope, user_id, X-Idempotency-Key)     scope ∈ {CREATE_ORDER, ORDER_CANCEL}
hash = SHA-256(请求内容 + 盐)                  ← 参数变了就算"换了一个请求"
       下单的盐 = userId + lang + tz；取消的盐 = orderId(已解析成主键) + userId
       （所以订单号写法与主键写法配同一个 key，会命中同一条幂等记录）

状态机：
  不存在 ──INSERT(PROCESSING)──→ 执行业务 ──成功──→ DONE（存 response_json，供回放）
                                     └──BizException/运行时异常──→ FAILED

命中已有：
  hash 不一致       → 409 IDEMPOTENCY_CONFLICT（同 key 不同请求，明确报错，不猜测）
  DONE             → 200 回放首次响应（不重复落单）
  FAILED           → 409 IDEMPOTENCY_PROCESSING_FAILED
  PROCESSING <30s  → 409 IDEMPOTENCY_PROCESSING（首单在途）
  PROCESSING >30s  → 409 IDEMPOTENCY_PROCESSING_FAILED（判僵死）
并发：两个请求同时 INSERT → 后到者拿到 DuplicateKeyException → 递归按"命中"处理
清扫：OutboxProcessor.cleanupIdempotency 每 60s 把 created_at 早于 30s 的 PROCESSING 标 FAILED
```

**已知语义（要理解，不是 bug）**：`FAILED` 是粘滞的——同一个 key 重试永远 409，必须换 key 或等 7 天 TTL。所以前端在"参数确实改了"时必须换 key，在"网络重试"时必须复用同一个 key。

### 7.2 乐观锁：只靠 `status + version`

| 位置 | SQL 条件 | 冲突时的行为 |
|---|---|---|
| 下单 | `WHERE id=? AND status='CREATED' AND version=0` | 409 `ORDER_STATUS_CONFLICT` |
| 支付回调 | `WHERE id=? AND status='PENDING_PAY' AND version=?` | 更新 0 行 → log.warn + 计数，仍返回 200（乱序回调不能报错） |
| 取消 | `WHERE id=? AND status=? AND version=?` | 409 `ORDER_STATUS_CONFLICT` |
| 退款 | `WHERE id=? AND status=? AND version=?` | 更新 0 行 → 直接 return（另一线程已推进） |
| 自动确认 | `WHERE id=? AND status='PAID'`（**只判状态**） | 幂等：重复执行无副作用 |
| 超时关单 | `WHERE status='PENDING_PAY' AND created_at<?`（批量） | 幂等：重复执行只影响"仍是 PENDING_PAY"的行 |

设计取向：**跨请求的并发用 version 严格卡死，后台任务的"重复执行"用状态判等做到幂等**。所以 outbox 被两个实例同时处理也不会把订单改坏——最多多写一条事件（这也是为什么事件表允许重复 eventCode）。

### 7.3 事务边界

全项目 **0 个 `@Transactional`**，4 处显式 `TransactionTemplate`：

| 位置 | 事务内 | 事务外（必须） |
|---|---|---|
| `QuoteService.quote` | INSERT quotes | hold 库存（RPC，失败要回滚 hold） |
| `OrderService` | 7 条本地写 | 风控、支付准备、释放 hold |
| `PaymentService.callback` | CAS + payments + event + outbox | 验签（纯计算，无需事务） |
| `CancelService.cancel` | CAS + refunds + snapshot + events + 2 条 outbox | 只读校验与试算 |

规则：**RPC 不进事务**（避免长事务与外部超时拖死连接池）；**写库与事件必须在同一事务**（保证"改了状态就一定有事件"）。

### 7.4 异步：Outbox 模式

```
业务事务内 INSERT outbox_events(PENDING) ──→ 事务提交
                                              │
OutboxProcessor @Scheduled(fixedDelay=1s) ────┘
  取 20 条 PENDING → 按 event_type 分派 → 成功 SENT / 失败 attempts+1 → 3 次后 DEAD
```

- 为什么不用"事务提交后发 MQ"：那样 MQ 挂了就丢事件；outbox 保证"只要事务成功，事件一定最终被处理"。
- 代价是**至少一次**语义：可能重复执行，所以每个 handler 都必须幂等（见 7.2 表格后两行）。
- 当前实现是**单实例假设**：`findPendingOutbox` 没有 `FOR UPDATE SKIP LOCKED`，两个实例会取到同一批。多实例前必须补（见 §11.2）。
- MQ 默认是日志桩（`LoggingMessagePublisher`）；`app.mq.enabled=true` 才切 `KafkaMessagePublisher`。

### 7.5 进程内状态（重启即丢，多实例不一致）

| 组件 | 存哪 | 影响 |
|---|---|---|
| `InMemoryInventoryGateway` | `ConcurrentHashMap<token, expireAt>` + `previous<scope, token>` | 重启后所有未转订单的 hold 失效（下单会 `ROOM_UNAVAILABLE`）；多实例间不共享，等于各算各的 |
| `RateLimiter.InMemory` | `ConcurrentHashMap<key, Deque<时间戳>>`，`synchronized` 单 key 内串行 | 多实例各限 20 次/分，实际总配额 = 20×实例数（生产应换 `RedisRateLimiter`） |
| `RedisRateLimiter` | Redis `INCR` + 首次 `EXPIRE` | `app.redis-limiter.enabled=true` 时替换内存版；有"INCR 成功后 EXPIRE 前崩溃 → key 永不过期"的理论窗口 |
| Actuator 指标 | 进程内 MeterRegistry | 重启清零，跨实例要 Prometheus 侧聚合 |

### 7.6 ThreadLocal 上下文

`RequestContext` 是 `ThreadLocal<Context>`，只在请求线程有效：`finally { clear() }` 防串号。**后台任务（`@Scheduled`）里没有 Context**，所以 `OutboxProcessor` 等一律不读 `RequestContext`；如果将来用 `@Async` 或线程池把业务逻辑挪出请求线程，必须先手动传递 Context，否则会 401。

---

## 8. 鉴权与安全

| 面 | 现状 | 位置 |
|---|---|---|
| 用户身份 | `Authorization: Bearer u_<数字>`，解析出 userId 放进 Context；无签名、无过期、无角色 | `RequestContextFilter.buildContext` |
| 越权防护 | **每条按单查询都带 userId**：`findOrderByIdAndUser`（不存在→404，不属于我→403） | `TradeRepository:196` |
| 回调鉴权 | `/api/v1/internal/**` 跳过用户鉴权，改由其自身 HMAC-SHA256 验签：`canonical = 除 sign 外字段按名排序的 JSON`，比较用 `MessageDigest.isEqual`（常时间比较），密钥 `app.pay-sign-secret` | `PaymentService:57` |
| 敏感数据 | 证件号 AES-GCM 落库，只回 mask；`raw_callback_json` 原样留证（含订单号，不含证件） | `DocCipher` |
| 请求体量 | body 64KB / header 8KB / URL 2KB；Tomcat 侧同步 `max-http-form-post-size=64KB` | filter + `application.yml` |
| 频率 | 询价 20 次/分/用户（业务限流，在 service 层；**在参数校验之后**，非法请求不扣额度） | `QuoteService.quote` |
| 信息泄露 | 报价不属于我、已过期都返回同一个 `QUOTE_EXPIRED`；不存在与他人都按 404/403 区分但不带详情 | 设计约定 |
| 文档暴露 | Swagger 默认开启，生产需 `springdoc.api-docs.enabled=false` | `application.yml` |

**明确不做**：CSRF、CORS 配置、HTTPS 强制、密钥轮换、审计表（谁看了谁的订单）。生产接入前必须补齐身份体系（真正的 JWT/OAuth）。

---

## 9. 日志与可观测

### 9.1 日志

用 SLF4J + Boot 默认 Logback（无自定义 `logback-spring.xml`）。**只打结构化 kv，不打整个对象**。全部 `log.*` 点位：

| 级别 | 位置 | 内容 | 用途 |
|---|---|---|---|
| info | `LoggingRefundGateway` | `refund requested refundNo=… amount=… currency=…` | 本地模拟退款成功 |
| info | `LoggingPoliceRegistrationGateway` | `police registration queued orderNo=… guests=N` | 本地模拟警务登记 |
| info | `LoggingMessagePublisher` | `outbox event published type=… payload=…` | 本地看 MQ 内容 |
| info | `OrderTimeoutTask` | `closed expired pending-pay orders count=N` | 关单批次观察 |
| warn | `PaymentService:80` | `payment callback stale orderNo=… payNo=… status=…` | **重要**：支付成功但订单已取消/关单，钱到了状态没动，需人工退款 |
| warn | `MetricsSnapshotTask` | `metrics snapshot failed, keep previous values` | 指标刷新失败不影响业务 |
| warn | `OutboxProcessor:61` | `unknown outbox event type=…` | 事件类型拼错 |
| error | `OutboxProcessor:69` | `outbox event dead id=… type=… attempts=…` | 3 次失败进死信，**需人工介入** |
| error | `OutboxProcessor:122` | `refund failed, manual intervention required refundNo=… orderId=…` | 退款彻底失败，订单进 REFUND_FAILED |
| error | `DetailService:130` | `refund block degraded orderId=…` | 详情页退款区块降级 |
| error | `CancelPolicyEngine:33/55` | `cancel policy rules parse failed / deadline rule unresolved` | 罚金规则数据有问题，按最严口径兜底 |
| error | `GlobalExceptionHandler:78` | `unhandled exception` + 堆栈 | 500 的唯一来源 |

**已知缺口（P1）**：没有任何 `MDC.put("traceId", …)`（全项目 0 处 MDC）。`X-Trace-Id` 只回写到响应头，**没有进日志**，因此线上无法用 traceId 把同一请求的多条日志串起来。修法：filter 里 `MDC.put` + `finally MDC.clear()` + `logging.pattern` 加 `%X{traceId}`；同时让 `ApiResponse.requestId` 复用 `Context.traceId`（一并解决 §2.3 那个"两个 requestId"的问题）。

### 9.2 指标（Prometheus，前缀 `_total` 由客户端自动加）

| 指标 | 标签 | 类型 | 语义 / PromQL 示例 |
|---|---|---|---|
| `order_create_total` | `result=success\|fail`, `code` | counter | 提单 QPS：`rate(order_create_total{result="success"}[1m])`；失败按 code 拆 |
| `idempotency_request_total` | `result=new\|done\|processing\|failed\|conflict` | counter | 幂等命中率：`1 - rate(...{result="new"}) / rate(...)` |
| `pay_callback_total` | `result=ok\|duplicate\|fail`, `code` | counter | 回调失败率：`rate(...{result="fail"}) / rate(...)` |
| `api_error_total` | `code` | counter | 各错误码速率（状态冲突率、证件失败率…） |
| `refund_backlog` | — | gauge（60s 刷新） | `PROCESSING` 状态的退款单数量，卡住说明退款通道有问题 |
| `outbox_pending` | — | gauge（60s 刷新） | 未投递事件数，持续上涨 = 下游挂了或后台任务停了 |

设计要点：**抓取时不允许打库**。所以需要 `COUNT(*)` 的两个指标由 `MetricsSnapshotTask` 每 60s 查一次写进 `Gauge`，Prometheus 只读内存值；刷新失败时保留旧值（不置 0，避免把告警打哑）。

### 9.3 探针

- `/actuator/health`（含 `liveness` / `readiness` 分组），`management.endpoint.health.show-details=never`。
- **Kafka 与 Redis 的健康检查默认关闭**（`management.health.kafka.enabled=${MQ_ENABLED:false}` 等）：这两个下游是可选的，默认不启动，若参与判定会让探针把实例判死。

---

## 10. 配置与工具链

### 10.1 配置项（`application.yml`，全部可用环境变量覆盖）

| 配置 | 默认 | 说明 |
|---|---|---|
| `spring.datasource.url` | `jdbc:mysql://localhost:3306/inbound_trade` | `DB_URL` 覆盖 |
| `spring.flyway.locations` | `classpath:db/migration` | 本地/测试加 `,classpath:db/seed` |
| `spring.sql.init.mode` | `never` | **禁止**再用 `schema.sql` 建表，建表只归 Flyway |
| `spring.jackson.default-property-inclusion` | `always` | `paidAt=null` / `refund=null` 必须原样下发 |
| `server.tomcat.max-http-form-post-size` | `64KB` | 与 filter 的 body 限制对齐 |
| `app.auth.secret` | `dev-secret` | 预留（当前未使用） |
| `app.pay-sign-secret` | `dev-pay-secret` | 回调 HMAC 密钥 |
| `app.doc-cipher-key` | 开发用 32 字节 Base64 | 证件加密密钥，生产必须换 |
| `app.hold-ttl-minutes` | `15` | 报价/占位有效期 |
| `app.pay-timeout-minutes` | `15` | PENDING_PAY 关单阈值（Task 60s 扫一次） |
| `app.quote-limit-per-minute` | `20` | 询价限流（可用 `QUOTE_LIMIT_PER_MINUTE` 覆盖） |
| `app.idempotency-ttl-days` | `7` | 幂等记录保留期 |
| `app.idempotency-processing-timeout-seconds` | `30` | PROCESSING 判僵死阈值（也是 outbox 清理阈值） |
| `app.refund-eta-code` | `7_15` | 退款时效文案码 |
| `app.hotel-timezone` | `Asia/Shanghai` | 订单 hotel_tz 兜底 |
| `app.mq.enabled` / `app.mq.topic` | `false` / `inbound.trade.outbox` | 打开走 Kafka |
| `app.redis-limiter.enabled` | `false` | 打开走 Redis 限流（需 Redis 可连） |

### 10.2 Swagger / OpenAPI

`OpenApiConfig` 做两件事：
1. `Info` + `bearerAuth` 安全方案（`Bearer u_<数字>`，页面 Authorize 里只填 `u_7777`）；
2. `OperationCustomizer` 给**每个** operation 注入 4 个公共头参数（OAS 3.0 没有全局参数），所以页面上每个接口都能直接填头和 `X-Idempotency-Key`。

文档即代码的注意点：`@Parameter(example=…)` 会被写进 `/v3/api-docs`，Swagger UI 会**预填进输入框**——所以不要给"会让用户误用"的筛选参数填 example（`status=PAID` 就是这么被去掉的）。

### 10.3 测试分层

| 层 | 类 | 依赖 | 覆盖什么 |
|---|---|---|---|
| 单元 | `CancelPolicyEngineTest`、`OrderStatusTest`、`IdempotencyServiceTest` | 无 Spring | 罚金截止/舍入、状态迁移矩阵、幂等三态 |
| 单元 + mock | `OrderServiceTest`、`CancelServiceTest`、`PaymentServiceTest` | Mockito | 服务编排分支、异常路径 |
| 仓储 | `TradeRepositoryTest` | H2（手装 Flyway） | SQL、CAS、keyset 分页 |
| 契约 | `ApiContractConformanceTest`（15 用例） | MockMvc + H2 | 9 个接口全字段断言 + 反例矩阵 |
| 分支补齐 | `UncoveredBranchTest`（5 用例） | 独立 H2 库 | 只能靠构造才能走到的分支 |
| 观测 | `ObservabilityTest`（2 用例） | `RANDOM_PORT` + TestRestTemplate | 探针与 prometheus 端点（MockMvc 抓不到 actuator） |
| 冒烟 | `scripts/verify-api.sh`、`verify-order-ref.sh` | 真实 MySQL + 8080 | 询价→下单→回调→取消 全链路；后者全用订单号走 |

总计 **70 个用例**（`mvn clean test` 全绿）。测试与生产共用同一份 DDL（Flyway V1），测试额外装 V900 种子。

### 10.4 构建与本地运行

```bash
# 编译/测试（macOS 上 JDK 要指到 Contents/Home）
export JAVA_HOME=~/.workbuddy/toolchain/jdk21/Contents/Home
mvn -f servers/pom.xml clean test

# 起服务（dev 库需要种子）
FLYWAY_LOCATIONS='classpath:db/migration,classpath:db/seed' \
  java -jar servers/target/inbound-trade-service-1.0.0.jar

# 冒烟
bash scripts/verify-api.sh
```

Maven 走腾讯镜像（`~/.m2/settings.xml`）；没有 `mvnw`，依赖本机 Maven。

---

## 11. 扩展点与已知边界

### 11.1 把桩换成真实下游

全部下游都收敛在 `GatewayConfig` 的 7 个 `@Bean` 里，换实现**只改这一个文件**：

| Bean | 当前实现 | 换真实实现时注意 |
|---|---|---|
| `SupplyGateway` | 查 `hotels` 表 | 外部供给超时要映射成 `DOWNSTREAM_UNAVAILABLE`(503)，不要漏成 500 |
| `FxGateway` | 查 `fx_rates` 表 | 同上，无汇率 → `FX_RATE_UNAVAILABLE`(503) |
| `InventoryGateway` | 进程内 Map | 必须换成带 TTL 的共享存储（Redis），否则多实例各占各的 |
| `RiskGateway` | 只校验入住人非空 | 真实风控要带超时与降级策略（放行/拒绝要显式定） |
| `PaymentGateway` | 生成假 payParams + HMAC 验签 | 支付渠道的下单与验签要分开配置密钥 |
| `RefundGateway` | 打日志返回 true | 真实退款要区分"受理成功"与"到账成功"，当前只建模到"受理" |
| `PoliceRegistrationGateway` | 打日志 | 真实登记失败应进死信 + 人工 |
| `MessagePublisher` | 日志桩 / Kafka | 打开 Kafka 后注意消息 key 用 eventType、value 用 payload |

### 11.2 上多实例前必须补的

| 项 | 现状 | 要改成 |
|---|---|---|
| Outbox 抢占 | `SELECT … WHERE status='PENDING' LIMIT 20`，无锁 | `FOR UPDATE SKIP LOCKED`（MySQL 8 支持）或加 `lock_owner` 列 + 租约 |
| 库存 hold | 进程内 Map | Redis（带 TTL）或供给方接口 |
| 限流 | 进程内滑动窗口 | Redis 计数（已有 `RedisRateLimiter`，打开开关即可） |
| 指标 | 进程内计数器 | Prometheus 侧聚合（现状即可，但要知道重启清零） |
| 定时任务 | 每个实例都跑 | 加分布式锁或改成"只有 leader 跑"（超时关单与指标刷新重复执行是安全的，outbox 不是） |

### 11.3 已知缺口清单（按优先级）

| 级别 | 缺口 | 影响 | 建议 |
|---|---|---|---|
| P0 | 身份是明文 `u_<id>`，无签名无过期 | 任何人可伪造任意用户 | 生产换 JWT/OAuth + 网关校验 |
| P1 | 日志无 MDC / traceId 不入日志 | 线上无法按请求串日志 | filter 里 `MDC.put("traceId")` + 日志 pattern 加 `%X{traceId}` |
| P2 | `body.requestId` ≠ `X-Trace-Id`（两个独立随机串） | 客服拿到 requestId 搜不到 trace | `ApiResponse` 改为读取 `Context.traceId` |
| P2 | 幂等 `FAILED` 粘滞 | 同 key 重试永远 409 | 文档已写明；如需"失败可重试"，改成"业务失败时删除记录" |
| P2 | outbox 事件表可能重复（多实例/重试） | `order_events` 出现重复 eventCode | 下游按 eventCode 去重，或给事件加幂等键 |
| P2 | `markConfirmed` / `closeExpiredOrders` 不用 version | 与请求线程的 CAS 抢同一行时，更新可能"后到覆盖"（因为条件里没有 version） | 加 version 条件；当前靠状态判等，风险低但存在 |
| P3 | 无 CORS / 无 HTTPS / Swagger 生产默认开 | 生产暴露面 | 部署侧收敛 |
| P3 | `payments.raw_callback_json` 无限增长 | 存储 | 定期归档 |

---

## 附录 A：关键类索引

| 类 | 行数 | 一句话 |
|---|---|---|
| `InboundTradeApplication` | 13 | 启动类，`@EnableScheduling`（4 个定时任务靠它） |
| `common/RequestContextFilter` | 150 | 唯一入口：限长 + 鉴权 + 公共头 + Context |
| `common/GlobalExceptionHandler` | 84 | 异常 → 契约错误体；所有错误打点 |
| `common/Common` | 205 | `ApiResponse` / `ErrorCode`(27 个) / `BizException` / `Money` / `Ids` / `RequestContext` / `Validate` |
| `common/DocCipher` | 58 | 证件 AES-GCM 加密 + SHA-256 摘要 |
| `common/PaySignature` | 55 | 回调 HMAC 签名/验签（canonical JSON 规则） |
| `common/TradeMetrics` | 49 | 4 个业务 counter |
| `common/RateLimiter` / `RedisRateLimiter` | 21 / 25 | 内存滑动窗口 / Redis 计数 |
| `controller/OrderController` | 142 | 8 个对外接口 |
| `controller/PaymentCallbackController` | 41 | 回调入口，rawBody 直传 |
| `controller/TermsController` | 24 | 条款查询 |
| `service/OrderService` | 251 | 下单：幂等 → 校验 → 一次事务写 7 处 |
| `service/QuoteService` | 197 | 询价：限流 → 定价 → 占位 → 落快照 |
| `service/CancelService` | 197 | 试算 + 执行取消（事务写 6 张表，含 2 条 outbox） |
| `service/PaymentService` | 107 | 回调验签/幂等/CAS；支付结果查询 |
| `service/OrderQueryService` | 124 | keyset 分页 + 酒店批量补 |
| `service/DetailService` | 157 | 详情组装 + ETag + 退款区块降级 |
| `service/RefundService` | 45 | 退款进度 + ETag |
| `service/TermsService` | 33 | 条款定稿 |
| `service/IdempotencyService` | 111 | 幂等三态机 |
| `service/OrderRefResolver` | 57 | `{orderId}` 字符串 → 主键（id 或订单号） |
| `service/OutboxProcessor` | 156 | 事件投递 + 确认 + 退款 + 警务 + 幂等清扫 |
| `service/OrderTimeoutTask` | 31 | PENDING_PAY 超时关单 |
| `service/MetricsSnapshotTask` | 45 | 两个查询型 Gauge |
| `domain/Model` | 428 | 全部 POJO |
| `domain/OrderStatus` / `OrderStateMachine` | 33 / 30 | 状态枚举与迁移规则 |
| `domain/CancelPolicyEngine` | 116 | 截止时间、免费判定、罚金与退款三口径 |
| `repository/TradeRepository` | 499 | 47 个公开方法，全部 SQL 在此 |
| `gateway/Gateways` | 124 | 7 个接口 + 7 个默认实现 |
| `gateway/MessagePublisher` | 36 | 日志桩 / Kafka |
| `config/GatewayConfig` | 51 | 7 个 Bean，换实现只改这里 |
| `config/OpenApiConfig` | 61 | Swagger 元信息 + 公共头注入 |

## 附录 B：与契约 / 方案文档的对应

| 本文位置 | 契约 | 后端方案 |
|---|---|---|
| §2.1 过滤器与公共头 | §2.2 公共请求头、§2.5 状态码 | §3 接入层 |
| §2.3 统一响应 | §2.3 统一响应包 | §8 错误码 |
| §4.2 下单 | §5.2 创建订单 | §4.1 幂等、§4.2 事务边界 |
| §4.3 支付回调 | §5.8 支付回调 | §5.1 超时确认、§4.3 outbox |
| §4.4 取消与退款 | §5.4 / §5.5 / §5.6 | §7.3 退款口径 |
| §5.3 罚金算法 | §3.3 罚金类型 | §2.3 取消政策引擎 |
| §6 数据库 | §2.4 数据类型 | §6 数据模型、§13.2 加密 |
| §7 并发 | §5.2/§5.5 幂等约定 | §4 一致性设计 |
| §9 观测 | — | §10 指标与告警 |
