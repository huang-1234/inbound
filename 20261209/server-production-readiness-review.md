# inbound-trade-service 服务端设计与生产级缺陷审查

- 审查对象：`servers/`（Spring Boot 3.2.5 / Java 17 / JdbcTemplate / Flyway / MySQL 8 + H2 测试）
- 代码规模：54 个 Java 类，主链路 `Quote → CreateOrder → PayCallback → Cancel/Refund → Outbox`
- 审查方式：通读 controller / service / domain / repository / gateway / migration 全量源码，按「钱、单、状态、权限、容量」五条线逐项对照
- 审查日期：2026-12-09
- 未执行：未运行 `mvn test`（结论基于静态代码与配置，不含运行时验证）

---

## 一、结论摘要

**架构判断：骨架是懂行的人写的，但"生产级"缺在三个地方——身份、钱、容量。**

做得好的部分（不是客套，是这套代码真正的资产）：

| 设计点 | 实现 | 评价 |
|---|---|---|
| 事务边界 | 全项目 0 个 `@Transactional`，4 处显式 `TransactionTemplate`，RPC 全在事务外 | 正确，比 90% 的业务代码干净 |
| 并发控制 | `UPDATE ... WHERE status=? AND version=?` 双条件 CAS，`rows==0` 即冲突 | 正确，且注释解释清了"为什么 status+version 缺一不可" |
| 幂等 | `idempotency_keys` 三态机（PROCESSING / DONE / FAILED 粘滞）+ 请求指纹 | 方向正确，但跨事务间隙有洞（见 P1-03） |
| 异步 | 事务内写 outbox、事务外投递，至少一次 + 下游幂等 | 教科书结构，但投递端是 fire-and-forget（P0-04） |
| 错误处理 | 统一信封 + 全局异常唯一出口，`NoResourceFoundException` 不伪装成 500 | 细节到位 |
| 可观测 | 计数器指标 + `MetricsSnapshotTask` 周期刷 Gauge，抓取路径不打库 | 正确 |

**风险评级：不建议以当前状态接入真实资金链路。** 最致命的三条：

1. **身份是客户端自报的明文用户 ID**（`Authorization: Bearer u_12345`），`app.auth.secret` 配了但代码从未读取 → 任意用户可下单、查单、取消他人订单。
2. **"订单已关单但支付成功"被静默 ack**，不退款、不告警、无人对账 → 用户被扣款且无订单，且事后查不出来。
3. **库存预占是进程内 `ConcurrentHashMap`，且 `hold()` 不扣任何房量** → 房量校验形同虚设，重启即全失效，多实例各算各的。

---

## 二、服务端设计全景

### 2.1 分层与依赖方向

```
controller  →  service  →  domain（状态机 / 政策引擎 / Model）
                    ↓
                repository（JdbcTemplate，手写 SQL）
                    ↓
                gateway（Supply / Inventory / Risk / Payment / Refund / Police / MQ）
```

依赖单向向下，domain 不碰数据库（`CancelPolicyEngine` 是纯函数，可被试算与执行取消共用），这一点保证了"预览到的钱"和"实际扣的钱"是同一套算法——这是本项目最值得保留的设计。

### 2.2 下单主链路（按代码实际顺序）

```
POST /api/v1/orders
  ├─ RequestContextFilter：解析 Bearer → userId（明文，无签名）★P0-01
  ├─ IdempotencyService.execute(scope=CREATE_ORDER, hash=req+user+lang+tz)
  │    ├─ findIdem 命中 → DONE 回放 / PROCESSING 409 / FAILED 粘滞 409
  │    └─ 未命中 → INSERT status=PROCESSING（独立事务，先落）★P1-03
  ├─ 校验（全在事务外，缩短锁持有）：quote 归属 & 未过期 → holdToken 有效 → 价格快照比对
  │    → terms 版本 → 入住人证件事项（DOC_NO 正则 / 有效期 / 国籍长度）
  ├─ 风控 RPC → 支付准备 RPC（均在事务外，无超时/熔断配置）★P1-18
  └─ 事务（写 7 处）：insertOrder → CAS CREATED→PENDING_PAY → guest → amounts
        → snapshot → order_event → outbox ORDER_CREATED
     事务外：inventory.release(holdToken)  ★P1-02（提交后抛异常 = 已成功却报错）
```

### 2.3 支付回调主链路

```
POST /api/v1/internal/payments/callback
  ├─ 跳过全部过滤器（含体积校验）★P2-03
  ├─ 字段非空 → HMAC-SHA256 验签（canonical = 排序后除 sign 的 JSON）
  ├─ findPayment(payNo) 非空 → 直接 OK（check-then-act，靠唯一索引兜底）★P0-03
  ├─ 金额比对：order.totalAmountMinor == req.payAmount && currency == "CNY"
  ├─ 事务：CAS PENDING_PAY→PAID（带读到的旧 version）
  │         → insertPayment → order_event → outbox ORDER_PAID
  └─ CAS 0 行 → log.warn + 返回 OK，不退款、不落 payment、不告警 ★P0-02
```

### 2.4 异步与定时任务

| 任务 | 周期 | 作用 | 缺什么 |
|---|---|---|---|
| `OrderTimeoutTask` | 60s | `PENDING_PAY` 且 `created_at < now-15min` → `CLOSED` | 无 LIMIT 分批、不写 event/outbox |
| `OutboxProcessor.drain` | 1s | 拉 20 条 PENDING 投递 | 无 claim/SKIP LOCKED，多实例重复投递 |
| `OutboxProcessor.cleanupIdempotency` | 60s | 超时 PROCESSING → FAILED（永久） | 制造了"订单已建但 key 判死"的重复下单路径 |
| `MetricsSnapshotTask` | 60s | 退款 backlog / outbox pending 刷 Gauge | 无 |

---

## 三、真正的技术难点（不是"会不会写"，是"想没想全"）

### 难点 1：支付回调 × 超时关单的竞态，本质是"钱和单谁说了算"

两个写入方都只能通过 `CAS(PENDING_PAY → X)` 竞争：关单方要 `CLOSED`，回调方要 `PAID`。CAS 保证了**只有一方成功**，但代码只处理了"单方面成功"的乐观路径，没有处理"CAS 失败的那一方手里已经有钱"这个事实。

真正的难点不是加锁，而是**失败方必须产生不可忽略的补偿动作**：CAS 失败的支付回调要落一条 `payment` 记录（钱确实收了）+ 建一条自动退款单 + 打 error 日志进告警 + 进对账工单。当前实现是 `log.warn` + `return ok()`，等于把资损静默成一行日志。

### 难点 2：幂等 key 与业务事务不在同一个事务里

`idempotency_keys` 是独立 INSERT（自动提交），业务订单在另一个事务。两者之间有一个不可消除的窗口：

- 订单提交成功 → 进程被杀 → `finishIdem` 没执行 → key 停在 PROCESSING
- 30s 后 cleanup 把它标成 **FAILED（粘滞）** → 用户带同 key 重试永远 409
- 用户换新 key 重试 → **第二张订单 + 第二次扣款**

这条路径文档里写的是"宁可让用户手动重来，也不赌失败就是没副作用"——这个判断在**副作用是本地写库**时成立，在**副作用已经是一张真实订单**时不成立。正确解法是 key 表与订单同库同事务，或提供 `GET /orders/by-idempotency-key` 让客户端按 key 查结果而不是换 key 重试。

### 难点 3：取消政策的"时间窗 → 罚金档位"建模

业务真实形态是分档：`入住前 7 天免费 / 3 天前扣 30% / 24h 内扣 100%`。当前 `CancelPolicyEngine` 的规则模型只有 `penaltyType + beforeHours + feeMinor`（**绝对金额**，没有百分比、没有按房晚计算），且 `strictestRule()` 直接 `max(feeMinor)` 取最高档。

后果：
- 用户提前 10 天取消，仍按最高档罚（种子数据是固定 568 元）
- 200 元订单被罚 568 元 → `subtractNonNegative` 兜成 0 退款 = 全损
- 5000 元订单只罚 568 元 → 少收
- `deadline_rule`（酒店当地 18:00）优先于 `beforeHours`，种子里配的 `beforeHours: 48` 成了**改了也没效果的死配置**，运营调参会被坑

这是本项目**最大的一处业务级错误**：算法"严格兜底"的哲学（宁可多收）写在注释里很漂亮，但罚金档位缺失会让"多收"变成"每单都多收"。

### 难点 4：多实例下的"至少一次投递"

`SELECT ... WHERE status='PENDING' ORDER BY id LIMIT 20` 没有 `FOR UPDATE SKIP LOCKED`，也没有先 claim 成 PROCESSING。单实例能跑，两个实例就会同时拿到同一批：重复发 `ORDER_CREATED`、重复上报公安、重复请求退款（依赖下游幂等兜底——但退款网关的幂等从未被真实验证过）。

### 难点 5：时区三件套（hotelTz / displayTz / epoch）

订单同时存 `hotel_tz` 与 `display_tz`，全部时间用 epoch 毫秒。取消截止时间必须用**酒店时区**切日再回到 epoch（`deadlineAt` 做对了，注释也解释了跨时区坑）。但两处没做：

- `nights = (checkOut - checkIn) / 86400000`：对非 24 小时时区偏移日（如跨夏令时的 America/New_York）会算错 1 小时 → 少数/多数一晚房价
- `checkInAt` 没有任何"必须晚于当前时间"的校验，可以下过去日期的单，且立刻进入收费取消区

### 难点 6：容量与背压，全项目几乎没有配置

- 无 `spring.datasource.hikari.*`：默认 10 连接、默认 30s 获取超时、**无 `queryTimeout`**
- 无任何下游调用的超时/重试/熔断配置（当前是桩，切真实网关后裸奔）
- 限流：`InMemory` 版每用户一个 `Deque` 且永不回收 → 内存随用户数线性增长；`Redis` 版 `INCR` 与 `EXPIRE` 非原子 → 首次 EXPIRE 失败该 key 永久限流
- 无数据清理：`quotes` 每次询价一行、`idempotency_keys` 每请求一行（含 `response_json` 全文）、`outbox_events`、`order_events` 只增不减；`outbox_events` 连 `(status, id)` 索引都没有，每秒全表扫

### 难点 7：状态语义被本地流程"伪造"

`PAID → CONFIRMED` 由 outbox 立刻推进（`markConfirmed`），文档说 CONFIRMED 是"酒店侧已确认"。实际上没有任何东西能阻止酒店拒绝确认，也没有 `CONFIRM_FAILED → 退款` 的回退路径。用户看到"已确认"，供应商侧可能根本没接单。这是**语义债**：等接入真实 supply 时，这张状态机要重画。

---

## 四、生产级缺陷清单

### P0 —— 会造成资损 / 数据错误 / 越权，上线前必修

#### P0-01 身份完全由客户端自报，`AUTH_SECRET` 从未被读取

- 位置：`common/RequestContextFilter.java:96-106`；`resources/application.yml:76`
- 触发：任意请求，`Authorization: Bearer u_<任意 userId>`
- 影响：**IDOR 全站**。改 `u_2` 就能查看/取消他人订单、查证件掩码、发起退款、查入住人姓名。`app.auth.secret` 只存在于 yml，全仓库无任何读取点（已 grep 确认）
- 修复：网关签发 JWT 或 HMAC 签名 token（`userId + exp + sign`），服务端验签并校验过期；过渡期至少校验 `Authorization` 与内部网关透传头的一致性。**"用户身份只从上下文取、绝不信任客户端传 userId"这句注释是对的，但 token 本身就是客户端传的 userId。**

#### P0-02 已关单却支付成功 → 静默 ack，不退款不告警

- 位置：`service/PaymentService.java:70-83`
- 触发：`PENDING_PAY` 超过 15 分钟被 `OrderTimeoutTask` 改为 `CLOSED`，此时支付网关回调到达
- 影响：CAS 影响 0 行 → `log.warn` + `return ok()`。**钱收了，单关了，payment 表没有这条记录，没有任何退款动作。** 用户投诉时无法从库中证明这笔钱对应哪张单
- 修复：`rows == 0` 分支必须（1）insertPayment 留证；（2）创建 `AUTO_REFUND` 退款单并进 outbox；（3）打 error 级日志接告警；（4）进对账队列。同时补"支付超时前 2 分钟提醒 + 关单前主动查单"的双保险

#### P0-03 重复支付（不同 payNo）被静默丢弃

- 位置：`service/PaymentService.java:58-78`
- 触发：用户重复付款 / 网关重试用了新 payNo，两笔钱都到账
- 影响：第一笔成功，第二笔 CAS 0 行 → 直接 `return ok()`，第二笔钱既没有 payment 记录也没有退款。`findPayment(payNo)` 的 check-then-act 只挡住"同一个 payNo"，挡不住"同一订单两个 payNo"
- 修复：CAS 失败 ≠ 可以忽略。失败时按 `orderNo` 查已存在的 payment，金额不同则建 `DUPLICATE_PAYMENT` 退款单 + 告警

#### P0-04 Outbox 投递是 fire-and-forget，消息可静默丢失

- 位置：`gateway/MessagePublisher.java:31-35`
- 代码：`template.send(topic, eventType, payload);` 无 `.get()`、无回调，返回即 `markOutboxSent`
- 影响：broker 不可用 / 超时 / 序列化失败时，outbox 已标 SENT，事件永久丢失。**outbox 模式的全部价值被这一行抹掉**。另外 producer 未配 `acks`、`enable.idempotence`，默认配置本身就可能丢
- 修复：`send(...).get(3, SECONDS)` 或 `whenComplete` 成功后再 `markOutboxSent`；配 `acks=all` + `enable.idempotence=true`

#### P0-05 取消罚金永远按最高档收取（业务级资损）

- 位置：`domain/CancelPolicyEngine.java:166-177`；种子 `db/seed/V900__dev_fixture.sql:15`
- 影响：罚金不分时间窗，取 `max(feeMinor)`；且罚金是**绝对金额**（568 元）与订单金额无关 → 小额单全损、大额单少收；`beforeHours` 配置被 `deadline_rule` 覆盖后失效
- 修复：规则模型补 `penaltyType=PERCENT|PER_NIGHT|FIXED` + `value`，按"当前时间落在哪个 `beforeHours` 区间"选档；`deadline_rule` 与 `beforeHours` 的优先级要在契约里写死并互相校验（同时配置视为配置错误，启动时校验）

#### P0-06 证件号哈希无密钥，可被反查

- 位置：`common/DocCipher.java:49-57`
- 代码：`SHA-256(证件号)`，无盐无 key。证件号取值空间有限（护照/身份证有固定格式与校验位），彩虹表/暴力枚举可还原明文
- 影响：个保法合规问题；`doc_no_hash` 还进了唯一索引，等于在库里留了一份可反查的明文等价物
- 修复：`HMAC-SHA256(docCipherKey, docNo)`（同一 key 保证唯一索引语义不变），或至少 `SHA-256(salt + docNo)` 且 salt 与数据分离存储。**注意：改成 HMAC 需要一次性重刷历史 hash。** 另：`DocCipher` 只有 `encrypt` 没有 `decrypt`，密文存进去就永远取不出来，向酒店/公安提供证件号时无解，需补解密方法或明确"只存不可逆"

#### P0-07 生产默认密钥直接可用

- 位置：`resources/application.yml:76-78`（`dev-secret` / `dev-pay-secret` / 硬编码 base64 doc key）
- 影响：环境变量漏配时服务正常启动，但支付回调验签密钥是公开的 `dev-pay-secret` → **任何人都能伪造回调把订单置为 PAID**（免支付下单）
- 修复：启动时校验，`prod` profile 下三个密钥为空或等于默认值直接 `IllegalStateException` 拒绝启动

### P1 —— 流量上来或真实下游接入后必然暴露

#### P1-01 事务提交后的副作用抛异常 → 接口 500 但订单已成功

- 位置：`service/OrderService.java:133`（`inventory.release(holdToken)` 在事务外、无 try/catch）
- 后果链：订单已提交 → release 抛异常（Redis 抖动/网关超时）→ 异常冒泡 → `IdempotencyService` catch 后 `failIdem` → 用户看到 500 + key 判死 → 换 key 重试 → **重复订单**
- 修复：非关键副作用全部 try/catch + 打日志 + 进补偿；事务提交后的动作一律视为"尽力而为"

#### P1-02 幂等 key 与业务事务跨库事务（见难点 2）

- 位置：`service/IdempotencyService.java:89-109`；`service/OutboxProcessor.java:145-154`
- 修复：key 记录与订单同事务写入；或 DONE 之前崩溃的 key 由"按 key 反查订单"收敛，而不是直接标 FAILED；补 `GET /orders/by-idempotency-key`

#### P1-03 库存预占是进程内 Map，且不扣房量

- 位置：`gateway/Gateways.java:39-57`；`config/GatewayConfig.java`
- 影响：`hold()` 只写 `token→expireAt`，**不扣任何库存**；`isValid()` 只看 token 未过期。重启后所有 hold 失效（未转单的报价全部 `ROOM_UNAVAILABLE`），多实例互不可见。**当前系统的"房量"是假的，没有超卖保护**
- 修复：库存服务（Redis 库存 key + Lua 原子扣减，或独立房量服务）；`holdToken` 必须对应真实扣减并可释放/对账

#### P1-04 outbox 无 claim，多实例重复投递

- 位置：`service/OutboxProcessor.java:45-75`
- 修复：`UPDATE outbox_events SET status='PROCESSING', owner=?, locked_until=? WHERE status='PENDING' AND id IN (...) LIMIT n`，或 MySQL 8 的 `FOR UPDATE SKIP LOCKED`；失败超时回退 PENDING

#### P1-05 关单不留痕、不分批

- 位置：`repository/TradeRepository.java:389-393`
- 问题：单条 UPDATE 命中所有超时单（无 LIMIT，10 万待支付单会长时间持锁）；不写 `order_events`、不发 `ORDER_CLOSED`、不释放 hold → 酒店侧仍占房，时间线缺一段，客服查不到"为什么关单"
- 修复：分批（`LIMIT 500` 循环）+ 每单补 event/outbox + 关单前 `payment.query` 主动查单一次

#### P1-06 唯一键冲突被兜成 500，而非契约错误码

- 位置：`repository/TradeRepository.java:397-402`（`uk_order_doc`）、`:284-295`（`order_no` unique）
- 触发：同一订单录入同一证件两次；同一毫秒并发下单（`Ids.orderNo` = 时间戳 + `now%1000000`）
- 影响：`DataIntegrityViolationException` → 全局兜底 → `INTERNAL_ERROR` 500，而契约要求 `GUEST_DOC_INVALID` / 幂等重放
- 修复：显式捕获 `DuplicateKeyException` 分类处理；订单号改 `雪花ID` 或 `UUIDv7`（顺带解决 P2-05 可枚举）

#### P1-07 无数据生命周期，outbox 无索引

- 位置：`db/migration/V1__init_schema.sql:210-219`（outbox 仅 PK）；全库无任何 `DELETE`
- 影响：`outbox_events` 每秒 `WHERE status='PENDING' ORDER BY id LIMIT 20` 全表扫；`idempotency_keys`（`response_json` 全文）、`quotes` 无限增长；`expires_at` 字段写了但没人用
- 修复：`(status, id)` 索引；按天归档/删除（`idempotency_keys` 按 `expires_at`、`outbox_events` 按 `sent_at`、`quotes` 按 `created_at`）；上线前先估一年行数

#### P1-08 限流实现的两个真 bug

- 位置：`common/RedisRateLimiter.java:20-23`（INCR 与 EXPIRE 非原子，首次 EXPIRE 失败 → key 永不过期 → 用户永久 429）；`common/RateLimiter.java:7-19`（`windows` map 只增不删，空 Deque 也不回收 → 内存随用户数增长）
- 修复：Redis 用 Lua 脚本原子化 `INCR+EXPIRE`（并对 `TTL == -1` 的 key 补过期）；内存版加"窗口滑空即移除 key"或换 Caffeine + `expireAfterAccess`

#### P1-09 下游全是桩，失败路径从未被验证

- 位置：`config/GatewayConfig.java`（Inventory=内存 / Refund=只打日志恒 true / Police=只打日志 / Payment=固定 token）
- 影响：退款永远"成功"，订单必然 `CANCELLED`；`REFUND_FAILED`、`REFUND_FAILED → CANCELLED` 人工重试、outbox 死信三条路径在生产上是首次运行
- 修复：接沙箱前先用"可控故障桩"（超时 / 5xx / 半成功 / 重复回调）把 `REFUND_FAILED`、死信、对账跑一遍

#### P1-10 政策与房型硬编码在业务层

- 位置：`service/QuoteService.java:80`、`service/CancelService.java:59`、`service/DetailService.java`（三处 `cp_8821`）
- 问题：`orders` 表只存 `cancel_policy_version`，**不存 `policy_id`**；`roomTypeId` 只存不查，多房型同价、不校验容量
- 影响：一旦接入第二个政策/第二个房型，历史订单取消金额算错（法务风险）；询价可对不存在的房型报价
- 修复：`orders` 补 `policy_id`；`quotes/orders` 关联房型表并校验 `roomTypeId` 存在、`guestCount <= capacity`

### P2 —— 排障与体验债

| # | 位置 | 问题 | 修复 |
|---|---|---|---|
| P2-01 | 全项目 | MDC 0 处，`X-Trace-Id` 只回响应头不进日志 | `MDC.put("traceId")` + logback pattern |
| P2-02 | `Common.java:30,35` | `body.requestId` 与响应头 `X-Trace-Id` 是两个随机串，客服搜不到 | 统一用上下文 traceId |
| P2-03 | `RequestContextFilter.java:50` + `PaymentCallbackController` | 回调跳过全部过滤（含体积校验）；`@Valid @RequestBody String` 对 String 无效 | 回调单独做 IP 白名单 + 独立体积上限 |
| P2-04 | `RequestContextFilter.java:125` | 客户端可自报 `X-Trace-Id` → 日志注入/伪造链路 | 校验格式（`[A-Za-z0-9-]{8,64}`）或直接重新生成 |
| P2-05 | `Common.java:137` | 订单号/退款号 = 时间戳+毫秒取模，可预测可枚举 | 雪花 ID / UUIDv7，保留可读前缀 |
| P2-06 | `OrderRefResolver.java:38` | 传他人订单号返回 403 → 订单存在性探测 | 归属不符统一 404（或至少对非本人一律 404） |
| P2-07 | `RequestContextFilter.java:139-149` | 版本号含非数字段（`h5.3.0-beta`）抛 `NumberFormatException` → 500 | 按 `-` 截断后再 parse，异常兜成 400 |
| P2-08 | `PaymentService` | 回调无时间戳/nonce，重放无窗口（只靠 payNo 唯一） | 校验 `paidAt` 与服务器时间差 ≤ 5 分钟；验签加入 `timestamp+nonce` |
| P2-09 | `TradeRepository.insertPayment` | `raw_callback_json` 全量落库，无脱敏无保留期 | 白名单字段或加密；设保留期 |
| P2-10 | `application.yml` | 无 Hikari 配置（默认 10 连接 / 30s 获取 / 无 queryTimeout） | `maximum-pool-size`、`connection-timeout`、`@Transactional(timeout)` 或 JdbcTemplate `queryTimeout` |
| P2-11 | `OrderQueryService` | 游标是 base64(id)，无签名（有 user 维度隔离，风险低） | 可加 HMAC 防篡改（非必须） |
| P2-12 | 状态机 | `CONFIRMED` 由本地 outbox 自动推进，不代表酒店真确认，且无失败回退 | 引入 `CONFIRMING/CONFIRM_FAILED` 或明确改名 `PAID_CONFIRMED_LOCAL` |

---

## 五、修复路线（建议 2 周，按"资损 > 越权 > 容量"排序）

**第 1-2 天（钱不能错）**
1. P0-02 / P0-03：支付回调 CAS 失败分支 → 留证 + 自动退款 + error 告警
2. P0-04：Kafka 发送改同步确认（或回调确认后再标 SENT）
3. P0-05：罚金按时间窗选档 + 支持百分比（这项要改契约与种子数据，先对齐业务）

**第 3-4 天（不能越权）**
4. P0-01：token 签名校验
5. P0-07：生产环境密钥缺失即拒绝启动
6. P0-06：证件号 hash 改 HMAC（配一次性重刷脚本）

**第 5-7 天（一致性收口）**
7. P1-01：事务后副作用全 try/catch + 补偿
8. P1-02：幂等 key 与订单同事务；补按 key 查单接口
9. P1-05：关单分批 + event/outbox
10. P1-06：唯一键冲突分类

**第 8-10 天（容量）**
11. P1-07：补索引 + 归档任务（先算行数增长）
12. P1-08：限流 Lua 原子化 + 内存版回收
13. P2-10：Hikari + 超时

**第 11-14 天（真实下游演练）**
14. P1-09：故障桩把 `REFUND_FAILED` / 死信 / 对账三条路径跑通
15. 补"支付回调丢失 → 定时查单补偿"（设计文档 `backend-design.md:544` 明确要求，代码里没有）

---

## 六、可以直接拿去讲的三个叙事（面试 / 评审）

1. **"我发现支付回调在订单关单后会静默吞掉一笔钱"** —— 顺着 CAS 0 行分支往下追，讲清"门是关的，但钱已经进来了"，以及为什么失败方必须产生补偿动作而不是只打一行 warn。这是典型的"乐观锁用对了，但错误分支没设计"。

2. **"我们的幂等表在业务事务外面，于是崩溃窗口会制造重复订单"** —— 讲三态机的价值与它的边界：副作用是本地写库时粘滞失败是对的，副作用是真实订单时就是灾难。解法是让 key 与订单同事务，或让客户端按 key 查结果而不是换 key 重试。

3. **"取消罚金取 max，于是每个用户都被按最狠的档收"** —— 讲"严格兜底"这个设计哲学在什么条件下是对的：解析失败时兜底可以严，档位匹配上不能严。这条能直接体现业务建模能力，比讲 CAS 有含金量。

---

## 七、局限与未验证项

- 未运行 `mvn test`，测试覆盖率、并发用例真实性（H2 + 测试里是否用 Latch 造并发）未核
- 测试跑 H2（`MODE=MySQL`），MySQL 8 专有行为（锁语义、`utf8mb4` 索引长度、`TEXT` 容量告警）未在真库验证；`V1` 注释提到的 `TEXT` 超限风险（`inbound-hotel-booking-server-key-points.md` §6.3）需实测
- 前端 `apps/h5` 与契约文档未逐字段比对，本文只覆盖服务端
- 性能数字无从得出（无压测记录），`pricing-rate-limit-429-fix-and-load-test.md` 里的 QPS 结论未复核
