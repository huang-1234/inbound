# inbound-trade-service 一致性加固技术方案

| 项目 | 内容 |
|---|---|
| 文档类型 | 技术方案（Design Doc） |
| 关联文档 | `20261209/server-production-readiness-review.md`（问题清单与评审结论） |
| 代码基线 | `servers/` @ Spring Boot 3.2.5 / Java 17 / JdbcTemplate / Flyway / MySQL 8 |
| 覆盖范围 | 五个一致性难点：终态竞态、幂等跨事务、罚金档位建模、房量预占、异步投递与容量边界 |
| 状态 | 待评审 |
| 日期 | 2026-12-10 |

---

## 0. 阅读前须知

**前提假设（方案均在这些约束下成立）**

1. 单库（`inbound_trade`）单服务，不引入分布式事务组件（Seata 等）。跨服务一致性一律用「本地事务 + outbox + 对账」。
2. 对外契约（`inb-docs-20261128/interface-contract/`）不做破坏性变更；新增字段允许，已有字段语义不变。
3. 订单状态机（`OrderStatus`）保持现有 8 个状态，不新增状态值——只有 `refunds.status` 允许扩展。
4. 下游（支付/库存/退款/公安）当前是桩，方案按"真实下游会超时、会重复、会半成功"设计。

**术语**

| 术语 | 含义 |
|---|---|
| 留痕 | 外部事实（收到一笔回调、收到一笔钱）必须先落库，再谈业务决策 |
| 收敛 | 异常数据不靠人工翻日志，而是有任务能自动把它推进到终态 |
| 业务唯一键 | 由业务语义天然唯一的字段（如 `quote_id`），与客户端传的幂等 key 无关 |
| claim | 多实例抢同一条待处理记录：先原子地把状态改成"我持有"，再处理 |

**五个难点一览**

| # | 难点 | 本质问题 | 事故形态 | 优先级 |
|---|---|---|---|---|
| 1 | 支付回调 × 超时关单 | 钱和单谁说了算 | 用户被扣款、无订单、查不出来 | P0 |
| 2 | 幂等键跨事务 | key 与业务不同生共死 | 崩溃窗口 → 重复下单、重复扣款 | P0 |
| 3 | 罚金档位建模 | 规则模型缺维度 | 每个用户都按最高档被罚 | P0 |
| 4 | 房量预占 | 库存没有准账 | 超卖、重启失效、多实例各算各的 | P1 |
| 5 | 异步投递与容量 | 至少一次语义没落地 | 消息静默丢失、outbox 膨胀、限流误杀 | P0/P1 |

---

## 一、支付回调与超时关单的终态竞态

### 1.1 问题陈述

`OrderTimeoutTask` 与支付回调是两个独立的写入方，都只能靠 `CAS(PENDING_PAY → X)` 竞争终态：

```java
// PaymentService.java:71
int rows = repo.casOrderPaid(order.getId(), order.getVersion(), paidAt);
if (rows == 0) return false;
```

```java
// PaymentService.java:79-83
if (!Boolean.TRUE.equals(applied)) {
    log.warn("payment callback stale orderNo={} payNo={} status={}", ...);
    metrics.payCallback("duplicate", "ORDER_STATUS_CONFLICT");
    return ok();          // ← 问题在这里
}
```

CAS 保证只有一方成功，逻辑是对的。**错的是"失败方"的处理**：回调方失败时，它手里已经握着一笔真实到账的钱，却只打了一行 warn 就 ack。后果：

| 场景 | 现状 | 结果 |
|---|---|---|
| 15 分钟后关单，第 16 分钟回调到达 | `log.warn` + ack | 钱收了，单关了，`payments` 表无记录，无退款，无人知晓 |
| 用户重复付款（两个 payNo） | 第二笔 CAS 0 行 + ack | 第二笔钱凭空消失，无凭证 |
| 回调金额与订单不符 | 抛 `AMOUNT_MISMATCH`（500/409） | 网关无限重试，且钱已入账未留证 |

### 1.2 根因

不是并发控制的问题，是**错误分支的设计缺失**。当前把"CAS 0 行"统一解释为"重复回调，可以忽略"，把三种完全不同的语义压成了一行 `log.warn`：

1. 真重复（同一 `pay_no`）→ 可以忽略，正确
2. 订单已终态但这是**新的一笔钱** → 必须退款
3. 订单不存在/金额不符 → 必须留证 + 人工介入

### 1.3 设计原则

> **ACK 的前提是留痕，不是业务成功。**
> 回调接口对网关的承诺是"这条消息我已经安全接收"，不是"这笔业务我已经办成"。所以：留痕失败 → 返回非 2xx 让网关重试；留痕成功但业务拒绝 → 仍然 ACK，但必须产生可收敛的异常单。

### 1.4 方案选型

| 方案 | 做法 | 评价 |
|---|---|---|
| A. 回调即退款（同步调退款网关） | CAS 失败就在回调线程里调退款 | ❌ 回调线程被下游阻塞，退款失败就没了；网关超时会导致重复退款 |
| B. 分散补偿（各分支各自处理） | 每个 if 分支自己打日志、自己调补偿 | ❌ 补偿逻辑散落，一年后没人能说清"钱到账但单关了"会走哪条路 |
| **C. 统一异常单 + outbox 驱动补偿（选定）** | 所有异常统一落 `payment_exceptions`，由 outbox 与对账任务驱动退款/告警 | ✅ 单一入口、可审计、可重放、可统计 |

### 1.5 详细设计

#### 1.5.1 流程改造

```
POST /internal/payments/callback
│
├─ ① 验签失败 → 401（网关会重试；不落库，因为不可信）
│
├─ ② 无条件留痕（新表 payment_callbacks，uk(pay_no)）
│     INSERT ... status='RECEIVED'
│     ├─ DuplicateKey → 同一 pay_no 重复回调 → 直接 ACK（真幂等，正确）
│     └─ 插入失败（DB 不可用）→ 500，让网关重试  ★关键：此路径绝不 ACK
│
├─ ③ 决策（纯函数，不写业务表）
│     decide(callback, order, existingPayments) → Verdict
│
└─ ④ 按 Verdict 单事务执行
      ├─ ACCEPT                  → CAS paid + payments + order_event + outbox(ORDER_PAID)
      ├─ PAID_AFTER_CLOSED       → insertPayment(留证) + refunds(AUTO_AFTER_CLOSED) + outbox(REFUND_REQUESTED) + alert
      ├─ DUPLICATE_PAYMENT       → insertPayment(留证) + refunds(AUTO_DUPLICATE_PAYMENT) + outbox + alert
      ├─ AMOUNT_MISMATCH         → payment_exceptions(MANUAL) + alert（不退款，钱可能不是这单的）
      └─ ORDER_NOT_FOUND         → payment_exceptions(MANUAL) + alert（可能是上游单号错，不能自动退）
```

**决策矩阵**（`decide()` 的全部输入输出，建议用表驱动测试覆盖）

| 订单状态 | 已有同单 payment | pay_no 是否已存在 | Verdict |
|---|---|---|---|
| `PENDING_PAY` | 无 | 否 | `ACCEPT` |
| `PENDING_PAY` | 有（另一笔） | 否 | `DUPLICATE_PAYMENT` |
| `PAID` / `CONFIRMED` / `CANCELLING` / `CANCELLED` | 任意 | 否 | `DUPLICATE_PAYMENT` |
| `CLOSED` / `REFUND_FAILED` | 任意 | 否 | `PAID_AFTER_CLOSED` |
| 订单不存在 | — | 否 | `ORDER_NOT_FOUND` |
| 任意 | — | 是 | `DUPLICATE_CALLBACK`（ACK，不产生动作） |
| 金额 ≠ 订单应付 | — | 否 | `AMOUNT_MISMATCH` |

#### 1.5.2 表结构

```sql
-- 回调原始凭证：先落这张表，再谈业务（独立于 payments，避免与"成功入账"语义混用）
CREATE TABLE payment_callbacks (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  pay_no VARCHAR(64) NOT NULL,
  order_no VARCHAR(64) NOT NULL,
  amount_minor BIGINT NOT NULL,
  paid_at BIGINT NOT NULL,
  raw_body TEXT NOT NULL,
  verdict VARCHAR(32) NOT NULL,          -- ACCEPT / DUPLICATE_PAYMENT / PAID_AFTER_CLOSED / ...
  created_at BIGINT NOT NULL,
  CONSTRAINT uk_callback_pay_no UNIQUE (pay_no),
  INDEX idx_callback_order (order_no)
);

-- 需人工介入的异常（不自动退款的那两类）
CREATE TABLE payment_exceptions (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  pay_no VARCHAR(64) NOT NULL,
  order_no VARCHAR(64) NOT NULL,
  reason VARCHAR(32) NOT NULL,            -- AMOUNT_MISMATCH / ORDER_NOT_FOUND
  detail_json TEXT NOT NULL,
  status VARCHAR(16) NOT NULL,            -- OPEN / RESOLVED
  created_at BIGINT NOT NULL,
  CONSTRAINT uk_exception_pay_no UNIQUE (pay_no)
);

-- refunds 增加来源，区分"用户取消"与"系统自动退"
ALTER TABLE refunds ADD COLUMN source VARCHAR(32) NOT NULL DEFAULT 'USER_CANCEL';
-- 允许无用户上下文的系统退款
ALTER TABLE refunds MODIFY COLUMN user_id BIGINT NULL;
-- 自动退款的罚金恒为 0（全额退回），业务上不是"取消"
```

> **注：`refunds.user_id` 可空** 是本方案唯一的结构性放宽。备选做法是塞一个系统用户 ID（如 `0`），但会让"我的退款列表"出现脏数据，故选择可空 + 查询显式 `WHERE user_id=?`。

#### 1.5.3 关键：自动退款不改订单状态

订单 `CLOSED` 是终态，`CANCELLED` 也是终态，二者不可互转。**自动退款只推进 `refunds` 自己的状态机，不动订单**。因此系统必须接受一个新组合：

```
orders.status = CLOSED   +   refunds.status = SUCCESS
```

这条组合的语义是"单已关、钱已退"，是合法终态。凡是查询/报表按"订单状态=已取消才有退款"写的逻辑，都要改成"以 refunds 为准"。**这是本方案最容易踩的兼容坑**，需要在前端订单列表与客服后台同步调整（前端应展示"已关闭（已退款）"）。

#### 1.5.4 关单前的主动查单

反向缺口：钱到账了，但回调丢了/延迟了。现有代码完全没有查单逻辑（`backend-design.md:544` 要求过，实现缺失）。

```
OrderTimeoutTask 每 60s：
  ① 取候选（分批 200）：
     SELECT ... FROM orders WHERE status='PENDING_PAY' AND created_at < now-15min LIMIT 200
  ② 对每单：paymentGateway.query(orderNo)
     ├─ PAID   → 走与回调完全相同的 applyPaid 路径（复用同一段代码，不复制）
     ├─ CLOSED/FAILED → 关单
     └─ 查询超时 → 本轮跳过（下一轮再判，绝不因查单失败就关单）
  ③ 关单必须留痕：CAS → CLOSED 成功后写 order_event(ORDER_CLOSED) + outbox(ORDER_CLOSED) + 释放房量
```

对账任务（T+0 兜底，独立于关单）：

```
每小时扫：status='PENDING_PAY' AND created_at < now-2h        （漏单）
         status IN ('CLOSED','CANCELLED') AND 近 24h 有新回调   （已关单后到账）
对网关逐笔核账，差异落 payment_exceptions
```

#### 1.5.5 失败与降级

| 故障 | 行为 |
|---|---|
| 回调留痕时 DB 不可用 | 返回 500，网关重试（**这是唯一允许丢失业务的路径，且网关会重试**） |
| 自动退款网关超时 | outbox 重试 3 次 → DEAD → 告警 + 人工队列；订单不因退款失败而回滚 |
| 回调与查单同时到达 | 都走 `applyPaid`，CAS 只有一个成功；另一个落 `payment_callbacks` + 判 `DUPLICATE_CALLBACK` |
| 决策代码抛异常 | 事务回滚，回调返回 500，网关重试；`payment_callbacks` 已存在 → 下次进入决策 |

#### 1.5.6 验收标准

1. 故障注入：关单后 1 秒发回调 → `refunds(source=AUTO_AFTER_CLOSED)` 生成、`payments` 有记录、告警触发、订单保持 `CLOSED`
2. 同一 `pay_no` 连发 10 次 → 只有 1 条 `payment_callbacks`、1 条 `payments`、0 条 refund
3. 同单两个 `pay_no` 并发 → 1 笔 ACCEPT + 1 笔 DUPLICATE_PAYMENT + 1 条自动退款
4. 回调签名错误 → 401，且库中无任何记录
5. 钱到账但回调被人为丢弃（桩不回调）→ 关单任务查单后订单变 `PAID`，不关单
6. 指标：`pay.callback{result}` 新增 `refunded` / `exception`，两者**必须**配告警阈值（任何一条都应立即告警）

---

## 二、幂等键与业务事务的跨事务间隙

### 2.1 问题陈述

`IdempotencyService` 在业务动作**之前**独立插入 key 行（`IdempotencyService.java:89`），业务订单在另一个事务（`OrderService.java:116`）：

```
INSERT idempotency_keys (PROCESSING)   ← 事务 1（自动提交）
    ↓  窗口 W：进程被杀 / DB 抖动 / finishIdem 失败
tx.execute { insert orders ... }        ← 事务 2
    ↓
UPDATE idempotency_keys SET DONE
```

窗口 W 内的三种结局：

| 崩溃点 | key 状态 | 订单 | 后续 |
|---|---|---|---|
| 事务 2 提交前 | PROCESSING | 无 | 60s 后 cleanup 标 FAILED（粘滞） |
| 事务 2 提交后 | PROCESSING | 有 | **cleanup 仍标 FAILED** → 用户换 key 重试 → 第二张单 |
| 事务 2 回滚后 | FAILED | 无 | 用户必须换 key（文档已声明的设计） |

另外 `OrderService.java:133` 的 `inventory.release()` 在事务提交之后且无 try/catch：它一抛异常，整条请求报 500，`failIdem` 执行，而订单已经落库 → 直接命中"第二张单"路径。

### 2.2 根因

三个问题叠加：

1. **key 与业务不同生共死**：两个事务之间没有原子性
2. **超时判定不区分"业务是否已生效"**：`cleanupIdempotency` 把 PROCESSING 一律标 FAILED，不反查业务结果
3. **缺失业务唯一键**：系统里没有任何"一个报价只能出一张单"的数据库约束，所以客户端换 key 就能造第二张单

### 2.3 方案选型

| 方案 | 做法 | 成本 | 评价 |
|---|---|---|---|
| A. key 与业务同一事务 | 把 `insertIdem` 移进业务事务块，`finish` 同事务 | 中（要把 5 处事务边界上移到幂等包装层，重排 RPC 位置） | 最彻底，但改动面大、回归风险高 |
| B. 幂等结果异步化（outbox 写响应） | 响应也走 outbox 回放 | 高 | 与 A 收益重叠，过度设计 |
| **C. 业务唯一键兜底 + 结果可查 + 超时收敛（选定）** | `orders.uk(quote_id)` + `GET by-idempotency-key` + cleanup 反查订单 | 低 | 用数据库约束消灭"重复单"，比修事务边界更可靠 |
| D. 只加 `uk(quote_id)` | 最小改动 | 极低 | 能挡住重复下单，但"重复扣款/重复请求"仍无解，不够 |

**结论：C 为主，A 作为 P2 长期重构项。** 理由：一致性问题的第一优先级是"绝不允许两张单"，用唯一索引做这件事是零缺陷的；而"key 与业务同事务"是为了让 409 语义更精确，属于体验优化，不值得在资金链路上做高风险重构。

### 2.4 详细设计

#### 2.4.1 业务唯一键（第一道闸门）

```sql
-- 迁移前先查存量（有重复则先人工收敛，否则建索引会失败）
SELECT quote_id, COUNT(*) c FROM orders GROUP BY quote_id HAVING c > 1;

ALTER TABLE orders ADD CONSTRAINT uk_order_quote_id UNIQUE (quote_id);
```

`insertOrder` 捕获 `DuplicateKeyException` 后：

```java
try { repo.insertOrder(order); }
catch (DuplicateKeyException e) {
    Model.Order existing = repo.findOrderByQuoteId(quote.getQuoteId());
    return existing != null ? responseOf(existing) : throwConflict();
}
```

> 语义：同一报价第二次下单，**返回已存在的订单**（而不是报错）。这比 409 更贴合用户预期——用户点重试，看到的是同一张单。

#### 2.4.2 结果可按 key 查询

新增接口（不改现有契约，纯新增）：

```
GET /api/v1/orders/by-idempotency-key
Header: X-Idempotency-Key: <同一个 key>
200 → { code:"OK", data:{ found:true, orderId, orderNo, orderStatus } }
200 → { code:"OK", data:{ found:false } }   // key 未使用或业务未生效
```

前端策略改为：**拿到 `IDEMPOTENCY_PROCESSING` / `IDEMPOTENCY_PROCESSING_FAILED` 时，先查这个接口，查到就复用结果，查不到才允许换 key。** 客户端不再需要"赌"。

#### 2.4.3 cleanup 从"标死"改为"反查收敛"

```java
// OutboxProcessor.cleanupIdempotency 重写
for (row : repo.findStaleProcessing(now - 30_000)) {
    if (row.scope.equals("CREATE_ORDER")) {
        Model.Order o = repo.findOrderByQuoteId(row.quoteIdFromRequestSnapshot);
        // 无法从 key 行拿到 quoteId → 见 2.4.4 的 request_snapshot 列
        if (o != null) { repo.finishIdem(scope, user, key, responseOf(o)); continue; }
    }
    if (row.scope.equals("ORDER_CANCEL")) {
        Model.Refund r = repo.findRefundByOrderId(row.orderIdFromSnapshot);
        if (r != null) { repo.finishIdem(scope, user, key, responseOf(r)); continue; }
    }
    repo.failIdem(scope, user, key);      // 确实没有副作用，才标死
}
```

#### 2.4.4 key 行补一份"业务定位快照"

反查的前提是能从 key 行定位到业务对象。加两列（避免为了反查去解析 request hash）：

```sql
ALTER TABLE idempotency_keys ADD COLUMN biz_ref VARCHAR(128);   -- 下单写 quoteId，取消写 orderId
ALTER TABLE idempotency_keys ADD COLUMN biz_type VARCHAR(32);   -- ORDER / REFUND
CREATE INDEX idx_idem_processing ON idempotency_keys(status, created_at);
CREATE INDEX idx_idem_expire ON idempotency_keys(expires_at);
```

`insertIdem` 时把 `quoteId` / `orderId` 一并写入。这是整个方案里"最小改动、最大收益"的一列。

#### 2.4.5 事务后副作用一律"尽力而为"

```java
// OrderService.java:133 改造
tx.executeWithoutResult(...);          // 订单已提交

try {
    inventory.release(quote.getHoldToken());
} catch (Exception e) {
    // 释放失败不影响下单结果：房量由库存的对账任务回收（见难点四）
    log.error("hold release failed after order committed quoteId={} token={}",
              quote.getQuoteId(), quote.getHoldToken(), e);
    metrics.holdReleaseFailed();
}
```

**规则：事务提交后调用的任何外部动作，失败都不得改变已提交事实，也不得让接口报错。**

#### 2.4.6 失败与降级

| 故障 | 行为 |
|---|---|
| 唯一索引冲突（并发同 quote） | 返回已存在订单（200），前端表现一致 |
| 客户端复用 key 但参数变了 | 维持现状：`IDEMPOTENCY_CONFLICT`（正确） |
| key 行 PROCESSING 且业务已生效 | cleanup 反查 → 补写 DONE → 客户端查到结果 |
| key 行 PROCESSING 且业务无副作用 | 标 FAILED（正确，允许换 key） |
| 客户端不带 key | 现状 `INVALID_PARAM`，保持 |

#### 2.4.7 验收标准

1. `kill -9` 注入在事务提交前 / 后各 10 次 → 库中订单数 ≤ 1，key 与订单状态一致（不存在"有单无 DONE"且超过 60s 不收敛）
2. 同 quoteId 100 并发下单 → 只有 1 张单，100 个响应都是 200 且 `orderId` 相同
3. 同 key 不同参数 → 409 `IDEMPOTENCY_CONFLICT`
4. `GET by-idempotency-key` 对 DONE / PROCESSING-已生效 / 未使用 三种情况返回正确
5. `inventory.release` 抛异常（桩强制抛）→ 接口仍 200，订单成功，日志有 error 且指标 +1

---

## 三、取消政策的时间窗与罚金档位

### 3.1 问题陈述

业务真实形态是分档罚金：`入住前 7 天免费 / 3 天前扣 30% / 24h 内扣 100%`。当前实现：

```java
// CancelPolicyEngine.java:166-177
private Model.PolicyRule strictestRule(Model.CancelPolicy policy, Model.Order order) {
    return policy.getRules().stream()
            .filter(r -> !"FREE".equals(r.getPenaltyType()))
            .max(Comparator.comparingLong(Model.PolicyRule::getFeeMinor))   // ← 取最高档
            .orElseGet(() -> fullPenalty(order));
}
```

配合种子数据（`V900__dev_fixture.sql:15`）：

```json
[{"penaltyType":"FREE","beforeHours":48,"feeMinor":0},
 {"penaltyType":"FIXED","beforeHours":0,"feeMinor":56800}]
```

三个后果：

1. **档位失效**：非免费场景永远取 `56800`（568 元），提前 10 天取消也扣全额罚金
2. **金额与订单脱钩**：罚金是绝对额，200 元订单罚 568 元 → `subtractNonNegative` 兜成退款 0（全损）；5000 元订单只罚 568 元（少收）
3. **配置骗人**：`deadline_rule`（酒店当地 18:00）优先于 `beforeHours`，种子里配的 `beforeHours: 48` 是**改了也没效果的死配置**，运营调参会被坑

### 3.2 根因

规则模型维度不足。`PolicyRule` 只有 `{penaltyType, beforeHours, feeMinor, feeCurrency}`：

- `feeMinor` 是**绝对额**，没有百分比 / 首晚 / 按房晚的形态
- `beforeHours` 只被用来取 `max()` 推导截止时间，**没有参与选档**
- 档位选择被"严格兜底"哲学替代——那句"宁可多收不多少收"在**解析失败**时成立，在**档位匹配**时是错的

### 3.3 规则模型 v2

```json
[
  { "window": {"type":"BEFORE_HOURS","fromHours":168}, "penalty":{"type":"PERCENT","value":0} },
  { "window": {"type":"BEFORE_HOURS","fromHours":72},  "penalty":{"type":"PERCENT","value":30} },
  { "window": {"type":"BEFORE_HOURS","fromHours":24},  "penalty":{"type":"FIRST_NIGHT"} },
  { "window": {"type":"BEFORE_HOURS","fromHours":0},   "penalty":{"type":"FULL"} }
]
```

语义：**按 `fromHours` 从大到小找第一个满足 `now <= checkInAt - fromHours` 的档**。即"现在距离入住还有 ≥168h → 命中第一档"。

| 字段 | 取值 | 说明 |
|---|---|---|
| `window.type` | `BEFORE_HOURS` / `ALWAYS` | `ALWAYS` 兜底档，必须存在且唯一 |
| `window.fromHours` | 0–8760 | 提前小时数的下界（含） |
| `penalty.type` | `PERCENT` / `FIXED` / `FIRST_NIGHT` / `FULL` | 百分比 / 固定额 / 首晚房价 / 全额 |
| `penalty.value` | PERCENT 时必填 0–100 | 其余类型忽略 |

**共存与优先级（写进契约）**

1. `deadline_rule` 存在 → 免费窗口截止时点以它为准（酒店明示承诺，不可被覆盖）
2. 进入收费区后 → 由 `window` 选档，`deadline_rule` 不再参与
3. 启动时校验：`deadline_rule` 推算的截止时间与"最大 `fromHours` 档"的边界偏差 > 2h → **启动失败**（拒绝把死配置带上线）

### 3.4 罚金计算

```java
long penalty(Model.Order o, Model.PolicyRule rule) {
    long raw = switch (rule.getPenaltyType()) {
        case "PERCENT"     -> ceilDiv(o.getTotalAmountMinor() * rule.getValue(), 100);  // 向上取整，保守
        case "FIXED"       -> rule.getFeeMinor();
        case "FIRST_NIGHT" -> o.getNightlyMinor();          // 需 orders 补存 nightly（见 3.5）
        case "FULL"        -> o.getTotalAmountMinor();
        default            -> throw new IllegalStateException();
    };
    return Math.min(Math.max(0, raw), o.getTotalAmountMinor());   // 罚金不超过订单总额
}
```

`ceilDiv` 向上取整的理由：分位尾差宁可多收 1 分，避免"退款额 + 罚金 ≠ 总额"的对账不平。

### 3.5 订单需补存房晚单价

`FIRST_NIGHT` 与后续可能的"按房晚计罚"依赖单晚价格，而 `orders` 只存总额。补一列（幂等可回填）：

```sql
ALTER TABLE orders ADD COLUMN nightly_minor BIGINT;      -- 单晚房价（不含税）
ALTER TABLE orders ADD COLUMN nights INT;                 -- 晚数，避免反复用毫秒差推算
-- 回填：从 order_amounts 的 ROOM 项 / nights 反算
UPDATE orders o SET nights = (o.check_out_at - o.check_in_at) / 86400000,
       nightly_minor = (SELECT a.amount_minor / nights FROM order_amounts a
                        WHERE a.order_id = o.id AND a.item_type='ROOM');
```

顺带修掉 `nights = (checkOut-checkIn)/86400000` 在非 24 小时时区偏移日的误差：改用 `ChronoUnit.DAYS.between(checkIn.atZone(hotelTz).toLocalDate(), checkOut...)`。

### 3.6 版本兼容（最容易漏的一步）

改算法会**影响已下单但未取消的存量订单**，因为它们引用的是历史 `policy_version`。

**策略：legacy 分支 + 新版本并行。**

```java
// 规则 JSON 含 window 字段 → 新引擎；否则走旧语义（免费/收费两态）
boolean v2 = policy.getRulesJson().contains("\"window\"");
```

1. 已存在的 `policy_version = 3` 保持旧规则 JSON 不动 → 引擎按 legacy 路径计算，行为与今天**完全一致**（保持"取最高档"），直到这些订单全部终结
2. 新建 `policy_version = 4`，使用 v2 规则 JSON（分档）
3. 新订单一律绑 v4；`quotes`/`orders` 已存 `policy_version`，天然隔离
4. 上线后 90 天，v3 订单基本终结，再下线 legacy 分支

> 不做这一步的后果：一次发版，所有历史订单的取消金额同时变化 → 已给出的试算价与实际扣款不一致 → 合规与客诉风险。**这是本方案最重要的上线约束。**

### 3.7 验收标准

1. 表驱动用例 ≥ 24 组：4 个档位 × 6 个时间点（边界前 1 分钟 / 边界 / 边界后 1 分钟 / 各档之间），试算与执行金额完全一致
2. 200 元订单命中 `PERCENT 100` → 罚金 20000，退款 0（不是 56800）
3. 5000 元订单命中 `PERCENT 30` → 罚金 150000，退款 350000
4. `deadline_rule` 与 `fromHours` 冲突 > 2h → 应用启动失败，错误信息指明 policyId/version
5. v3 规则走 legacy 分支，输出与发版前逐字节一致（用发版前快照做 golden test）
6. 跨时区用例：`America/New_York` + `deadline_rule=HOTEL_LOCAL_DAY_18:00`，夜间入住不差一天

---

## 四、房量预占的分布式一致性

### 4.1 问题陈述

```java
// Gateways.java:39-57
public static class InMemoryInventoryGateway implements InventoryGateway {
    private final Map<String, Long> expires = new ConcurrentHashMap<>();
    @Override public String hold(String hotelId, String roomTypeId, int qty, long expireAt) {
        String token = Ids.uuid("hold");
        expires.put(token, expireAt);      // ← 只存 token，不扣任何房量
        return token;
    }
    @Override public boolean isValid(String token, long now) {
        Long exp = expires.get(token);
        return exp != null && exp > now;   // ← 只看 token 是否过期
    }
}
```

四个后果：

| 问题 | 表现 |
|---|---|
| 不扣量 | 同一房型可以被无限次 hold，`isValid` 永远 true → **房量校验形同虚设，直接超卖** |
| 进程内 | 重启后所有 hold 失效 → 用户拿旧 `holdToken` 下单全部 `ROOM_UNAVAILABLE` |
| 不共享 | 多实例各算各的，A 实例的 hold 在 B 实例无效 → 负载均衡下成功率随实例数下降 |
| 无释放对账 | `release` 只是删 map 项，没有"谁占了多久"的凭证 → 无法审计、无法回收 |

> 结论：当前系统的"房量"是**存在性检查**，不是库存扣减。这也是整套代码里唯一一处"看起来做了、其实没做"的设计。

### 4.2 方案选型

| 方案 | 准账在哪 | 优点 | 缺点 |
|---|---|---|---|
| A. Redis 预扣（Lua） | Redis | 快、天然支持 TTL、多实例共享 | Redis 挂了就没库存；内存态与 DB 可能漂移；不满足"宁可拒绝不可超卖" |
| **B. MySQL 行级条件扣减（选定）** | MySQL | 强一致、可审计、可对账、`stock >= qty` 天然防超卖 | 热点房型行锁串行（但本业务量级远未到瓶颈） |
| C. 独立房量服务 | 外部 | 可横向扩展 | 超出本项目边界，且引入新的一致性面 |
| D. A + B 组合 | DB 为准，Redis 为挡板 | 高并发下挡掉无效流量 | 两套状态要维护，本期不必 |

**选 B 的理由**：房量是稀缺资源，正确性优先于吞吐。条件更新 `WHERE held >= ?` 本身就是原子的，不需要分布式锁；当前 QPS 量级（压测文档中的量级）下，行锁冲突概率极低。

### 4.3 详细设计

#### 4.3.1 按"房晚"建模，不是按订单

**这是本方案的正确性核心**：连住 3 晚要占 3 个房晚，不是 1 间房。

```sql
-- 库存准账：一行 = 一个房型 × 一个入住日
CREATE TABLE room_stock (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  room_type_id VARCHAR(32) NOT NULL,
  stay_date DATE NOT NULL,                 -- 酒店时区的那一天
  total INT NOT NULL,
  held INT NOT NULL DEFAULT 0,             -- 预占中（hold 未转订单）
  sold INT NOT NULL DEFAULT 0,             -- 已成单
  version INT NOT NULL DEFAULT 0,
  CONSTRAINT uk_stock UNIQUE (room_type_id, stay_date),
  CONSTRAINT ck_stock CHECK (held >= 0 AND sold >= 0 AND held + sold <= total)
);

-- 预占凭证：谁、什么时候、占了多少、现在什么状态
CREATE TABLE inventory_holds (
  hold_token VARCHAR(64) NOT NULL PRIMARY KEY,
  user_id BIGINT NOT NULL,
  hotel_id VARCHAR(32) NOT NULL,
  room_type_id VARCHAR(32) NOT NULL,
  check_in DATE NOT NULL,
  check_out DATE NOT NULL,
  qty INT NOT NULL,
  status VARCHAR(16) NOT NULL,             -- HELD / CONSUMED / RELEASED / EXPIRED
  order_no VARCHAR(64),
  expire_at BIGINT NOT NULL,
  created_at BIGINT NOT NULL,
  updated_at BIGINT NOT NULL,
  INDEX idx_hold_expire (status, expire_at),
  INDEX idx_hold_order (order_no)
);
```

#### 4.3.2 预占（hold）

```java
public String hold(hotelId, roomTypeId, qty, checkIn, checkOut, expireAt) {
    List<LocalDate> nights = datesBetween(checkIn, checkOut);   // 酒店时区切日
    String token = Ids.uuid("hold");
    tx.executeWithoutResult(s -> {
        // 1) 条件扣减每一晚：任意一晚不足即整体失败（同一事务内回滚）
        for (LocalDate d : nights) {
            int rows = jdbc.update(
                "UPDATE room_stock SET held = held + ?, version = version + 1 " +
                "WHERE room_type_id = ? AND stay_date = ? AND held + sold + ? <= total",
                qty, roomTypeId, d, qty);
            if (rows == 0) throw new BizException(ROOM_UNAVAILABLE,
                    Map.of("stayDate", d.toString()));
        }
        // 2) 同一事务写凭证
        repo.insertHold(token, userId, hotelId, roomTypeId, checkIn, checkOut, qty, expireAt);
    });
    return token;
}
```

关键点：

- **条件写在 `WHERE` 里**，不是 `SELECT` 完再判断（否则又是 check-then-act）
- 任意一晚失败 → 整个事务回滚，不会出现"扣了 2 晚剩 1 晚失败"
- `ROOM_UNAVAILABLE` 的 params 带上具体日期，前端可提示"10 月 3 日无房"

#### 4.3.3 转单（consume）与释放（release）

```java
// 下单成功的事务内调用：HELD → CONSUMED（held → sold，不改变占用总量）
public void consume(String token, String orderNo) {
    int rows = jdbc.update(
        "UPDATE inventory_holds SET status='CONSUMED', order_no=?, updated_at=? " +
        "WHERE hold_token=? AND status='HELD'", orderNo, now, token);
    if (rows == 0) throw new BizException(ROOM_UNAVAILABLE);   // hold 已过期/被释放
    for (LocalDate d : nights) jdbc.update(
        "UPDATE room_stock SET held = held - ?, sold = sold + ?, version = version + 1 " +
        "WHERE room_type_id=? AND stay_date=? AND held >= ?", qty, qty, roomTypeId, d, qty);
}

// 释放：HELD → RELEASED，held 回退
public void release(String token, String reason) { ... }
```

> **`consume` 必须在订单事务内**（与 `insertOrder` 同事务）。这解决了现有代码"先释放 hold、订单再落库"的顺序问题：现在释放后房量不占，但订单又没真正占房，中间是不一致的。

#### 4.3.4 过期回收（独立任务）

```java
@Scheduled(fixedDelay = 30_000)
public void releaseExpired() {
    // claim 一批，避免多实例重复
    List<Hold> batch = repo.claimExpiredHolds(200, now);   // UPDATE ... status='RELEASING' WHERE status='HELD' AND expire_at<now LIMIT 200
    for (Hold h : batch) releaseReserved(h);               // held 回退 + status='EXPIRED'
}
```

> **为什么必须有过期回收**：用户询价后不下单是常态（转化率 5%–15%）。没有回收，房量几小时内就被"幽灵 hold"吃光。现有 `InMemory` 版靠 `expires` 的时间戳自然失效，等价于"隐式回收"；换成 DB 准账后必须显式回收。

#### 4.3.5 与现有 `InventoryGateway` 的关系

保持接口不变，换实现：

```java
@Bean
public Gateways.InventoryGateway inventoryGateway(TradeRepository repo, TransactionTemplate tx) {
    return new DbInventoryGateway(repo, tx);     // 替换 InMemoryInventoryGateway
}
```

`OrderService` / `QuoteService` 的调用点一处不改。**这是本方案对业务代码零侵入的原因**——`InventoryGateway` 抽象当初就是为此留的。

#### 4.3.6 失败与降级

| 故障 | 行为 |
|---|---|
| 某晚无房 | 整个 hold 事务回滚，返回 `ROOM_UNAVAILABLE` + 具体日期 |
| hold 过期后用户仍下单 | `consume` 影响 0 行 → `ROOM_UNAVAILABLE`（语义正确：房没了） |
| 下单事务回滚 | 走 `release`（在事务内/补偿里），房量回退 |
| 释放任务漏跑 | 兜底：`isValid` 除了看 `expires`，还查 `status='HELD'`；同时监控 `held / total` 比例，异常升高告警 |
| 双实例并发回收 | claim 保证同一 hold 只被一个实例处理 |

#### 4.3.7 验收标准

1. 100 间库存，1000 并发抢 2 晚 → 成功 ≤ 100，`room_stock.held + sold` 永不超过 `total`（DB `CHECK` 约束兜底，超了直接报错）
2. 重启服务后，旧 `holdToken` 仍可下单（凭证在 DB，不在内存）
3. 双实例部署，A 询价 B 下单 → 成功
4. hold 过期 30s 内被回收，`held` 归零
5. 连住 3 晚、库存只剩 2 晚的某一天 → 整单拒绝，另外两天不受影响
6. 监控：`room_soldout_total{roomTypeId}`（条件更新 0 行次数）+ `hold_expired_total`，前者突增说明真实售罄或超卖兜底在生效

---

## 五、异步投递与容量边界

### 5.1 问题陈述（两块，同一个根因：边界没被定义）

**5.1.1 投递可靠性**

```java
// MessagePublisher.java:31-35
public void publish(String eventType, String payload) {
    template.send(topic, eventType, payload);     // ← 异步，立即返回
}
```

`OutboxProcessor` 拿到 `publish()` 返回就 `markOutboxSent`。broker 不可用、超时、序列化失败时，outbox 已标 SENT，事件永久丢失——**outbox 模式的全部价值被这一行抹掉**。同时 producer 未配 `acks` / `enable.idempotence`，默认配置本身就可能丢。

**5.1.2 容量与背压**

| 缺口 | 后果 |
|---|---|
| `outbox_events` 无 `(status, id)` 索引 | 每秒 `WHERE status='PENDING' ORDER BY id LIMIT 20` 全表扫，随表增长线性劣化 |
| 无 claim（`FOR UPDATE SKIP LOCKED` / 状态抢占） | 多实例重复投递：重复发消息、重复上报公安、重复请求退款 |
| 无 `next_retry_at`，失败事件立刻被下一轮重取 | 毒事件占满 20 条配额，饿死后续事件（1 秒 20 条上限） |
| 全库 0 处 `DELETE` | `quotes`（每询价一行）、`idempotency_keys`（含 `response_json` 全文）、`outbox_events`、`order_events` 只增不减 |
| 无 Hikari 配置、无 `queryTimeout` | 默认 10 连接 + 无超时，一条慢 SQL 可耗尽连接池 |
| `RedisRateLimiter` INCR 与 EXPIRE 非原子 | 首次 EXPIRE 失败 → key 永不过期 → 该用户**永久 429** |
| `RateLimiter.InMemory` 的 map 只增不减 | 空 Deque 不回收，内存随用户数线性增长 |

### 5.2 方案：outbox 状态机 + claim + 退避 + 生命周期

#### 5.2.1 表结构与索引

```sql
ALTER TABLE outbox_events
  ADD COLUMN next_retry_at BIGINT,
  ADD COLUMN owner VARCHAR(64),
  ADD COLUMN locked_until BIGINT,
  ADD COLUMN last_error VARCHAR(512);

-- 投递主索引：覆盖扫描条件与排序
CREATE INDEX idx_outbox_claim ON outbox_events(status, next_retry_at, id);

-- 状态：PENDING → SENDING → SENT | FAILED(回 PENDING) | DEAD
```

#### 5.2.2 claim（多实例安全）

```java
public List<Map<String,Object>> claim(int limit) {
    String owner = instanceId();                     // host:port:uuid
    long now = System.currentTimeMillis();
    // ① 抢占：单条 UPDATE + ORDER BY + LIMIT（MySQL 8 允许）
    jdbc.update("UPDATE outbox_events SET status='SENDING', owner=?, locked_until=?, attempts=attempts+1 " +
                "WHERE status='PENDING' AND (next_retry_at IS NULL OR next_retry_at<=?) " +
                "ORDER BY id LIMIT ?", owner, now + 60_000, now, limit);
    // ② 取回自己抢到的
    return jdbc.queryForList("SELECT * FROM outbox_events WHERE owner=? AND status='SENDING' ORDER BY id", owner);
}
```

兜底回收：`UPDATE ... SET status='PENDING' WHERE status='SENDING' AND locked_until < now`（实例崩溃后 60s 内可被其他实例接手）。

#### 5.2.3 投递确认与退避

```java
// Kafka 侧必须同步确认
public void publish(String type, String payload) {
    try {
        template.send(topic, type, payload).get(3, TimeUnit.SECONDS);
    } catch (Exception e) {
        throw new DeliveryException(type, e);      // 让 outbox 重试，绝不吞
    }
}
```

```yaml
spring.kafka.producer:
  acks: all
  enable.idempotence: true
  retries: 2147483647
  delivery.timeout.ms: 5000
  max.in.flight.requests.per.connection: 5
```

退避：`next_retry_at = now + min(2^attempts * 1000, 60000)`；`attempts >= 5` → `DEAD`。

**DEAD 必须有出口**（否则死信是黑洞）：`GET /internal/admin/outbox/dead` + `POST /internal/admin/outbox/{id}/replay`（内网 + 鉴权），并配 `outbox_dead_total` 告警。

#### 5.2.4 数据生命周期

| 表 | 保留期 | 依据 |
|---|---|---|
| `quotes` | 7 天 | 报价 15 分钟即失效，保留只为排查 |
| `idempotency_keys` | 90 天（`expires_at` + 30 天宽限） | 客户端重试窗口远小于此；`response_json` 是主要体积 |
| `outbox_events`(SENT) | 30 天 | 对账与回溯 |
| `order_events` / `order_snapshots` | 永久 | 审计要求，不清理 |
| `payment_callbacks` | 1 年 | 资金凭证 |
| `payments` / `refunds` | 永久 | 财务 |

```java
@Scheduled(cron = "0 30 3 * * *")     // 每天 03:30，分批删，每批 5000，sleep 50ms 让主从追上
public void purge() { ... }
```

**上线前必须先估行数**：`quotes` 按"日询价量 × 365"、`idempotency_keys` 按"日下单+日取消量 × 90"，任何一张预计一年超 5000 万行就先上分区（`PARTITION BY RANGE(TO_DAYS(...))`）再谈归档。

#### 5.2.5 限流与连接池

```java
// RedisRateLimiter：INCR + EXPIRE 原子化
private static final String LUA =
    "local c = redis.call('INCR', KEYS[1]) " +
    "if c == 1 then redis.call('PEXPIRE', KEYS[1], ARGV[1]) end " +
    "return c";
Long count = redis.execute(new DefaultRedisScript<>(LUA, Long.class),
                           List.of(k), String.valueOf(windowMillis));
```

```java
// RateLimiter.InMemory：窗口滑空即摘除 key（否则就是内存泄漏）
synchronized (dq) {
    while (!dq.isEmpty() && now - dq.peekFirst() >= windowMillis) dq.pollFirst();
    if (dq.isEmpty()) { windows.remove(key, dq); return true; }   // 无记录 = 本窗口首个请求
    ...
}
```

```yaml
spring.datasource.hikari:
  maximum-pool-size: 20
  minimum-idle: 5
  connection-timeout: 3000
  max-lifetime: 1800000
  leak-detection-threshold: 20000        # 连接租借超 20s 打堆栈，抓泄漏
```

JdbcTemplate 统一 `queryTimeout = 3`（通过 `JdbcTemplate` Bean 定制），避免单条慢 SQL 拖死整池。

#### 5.2.6 验收标准

1. broker 停机 5 分钟 → 事件全部停在 `PENDING`，恢复后按退避重投，**0 丢失**（对比 `outbox_events` 与消费端计数）
2. 双实例各跑 1 万事件 → 消费端无重复（或重复率 0，靠 claim 而非下游兜底）
3. 毒事件（handler 恒抛）→ 5 次退避后 `DEAD`，不阻塞后续事件，告警触发，replay 后可重新投递
4. `outbox_events` 造 100 万行 → PENDING 扫描 P99 < 5ms
5. 限流：首次 EXPIRE 失败注入 → key 有 TTL（不是 -1），用户 60s 后恢复
6. 内存版限流：10 万用户各 1 次请求后，`windows.size()` 回落到 0
7. 慢 SQL 注入（`SLEEP(5)`）→ 3s 超时抛异常，连接池不被耗尽，其他接口 RT 正常

---

## 六、实施顺序与影响面

### 6.1 依赖关系

```
难点三（罚金档位）  ── 独立，可并行（但需业务先确认档位口径）
难点一（终态竞态）  ──┐
难点二（幂等间隙）  ──┼─ 都改 PaymentService / OrderService，建议同一批次评审，分两次上线
难点五（异步容量）  ──┘  难点一依赖难点五的 Kafka 同步确认才有意义

难点四（房量）      ── 独立但改动最大（新表 + 换 Bean），建议单独一个迭代
```

### 6.2 影响面

| 变更 | 触及文件 | 契约影响 | 前端影响 |
|---|---|---|---|
| 回调留痕/异常单 | `PaymentService`、`PaymentCallbackController`、新表 | 无（新增 `pay.callback{result}` 取值） | 无 |
| 自动退款 | `PaymentService`、`RefundGateway`、`refunds.source` | 无 | 订单列表需支持"已关闭（已退款）"展示 |
| 业务唯一键 | `Orders` 迁移、`TradeRepository.insertOrder` | 无（返回已存在订单） | 无 |
| 按 key 查单 | 新增 `GET /orders/by-idempotency-key` | 纯新增 | 需接入（替换"换 key 重试"逻辑） |
| 罚金档位 | `CancelPolicyEngine`、`Model.PolicyRule`、V4 政策种子 | `penaltyType` 新增枚举值 | 试算页需支持新文案（首晚/百分比） |
| 房量 | 新表 `room_stock`/`inventory_holds`、`DbInventoryGateway`、`GatewayConfig` | 无 | 无（`ROOM_UNAVAILABLE` 的 params 新增 `stayDate`） |
| outbox | `OutboxProcessor`、`MessagePublisher`、迁移、`application.yml` | 无 | 无 |

### 6.3 上线与回滚

| 变更 | 上线方式 | 回滚 |
|---|---|---|
| 回调留痕 | 双写：先落 `payment_callbacks`，业务逻辑保持旧版 | 关开关 `app.pay.callback-record=true` |
| 业务唯一键 | 先查重 → 建索引（`ALGORITHM=INPLACE, LOCK=NONE`） | 删索引（`orders` 无需改代码） |
| 罚金档位 | legacy 分支 + V4 新政策；新订单绑 V4 | 政策版本切回 V3（订单已绑版本，回滚无副作用） |
| 房量 | 新表双写期：`InMemory` 与 `DB` 同时 hold，以 DB 为准 | 切回 `InMemoryInventoryGateway`（Bean 开关） |
| outbox 同步确认 | 先改 publisher（行为更严格，安全） | 回退代码 |

---

## 七、附录：合并验收清单

上线前必须全绿（逐条可测，不接受"应该没问题"）：

- [ ] 关单后回调 → 自动退款单生成、`payments` 留证、告警触发、订单保持 `CLOSED`
- [ ] 同 `pay_no` ×10 → 1 条回调记录、1 条 payment、0 条 refund
- [ ] 同单两个 `pay_no` 并发 → 1 ACCEPT + 1 DUPLICATE_PAYMENT + 1 退款
- [ ] 回调丢包 + 关单任务查单 → 订单变 `PAID`，不被误关
- [ ] `kill -9` ×20（提交前/后各 10 次）→ 订单数 ≤ 1，key 与订单 60s 内收敛
- [ ] 同 `quoteId` ×100 并发 → 1 张单，100 个 200 响应同一 `orderId`
- [ ] 罚金 24 组边界用例，试算 = 执行
- [ ] v3 政策 golden test 与发版前输出逐字节一致
- [ ] 1000 并发抢 2 晚 100 间 → 零超卖，`CHECK` 约束未触发
- [ ] 重启 + 双实例下旧 `holdToken` 可下单
- [ ] broker 停机 5 分钟 → 0 事件丢失
- [ ] 双实例 2 万事件 → 下游无重复
- [ ] 毒事件 → `DEAD` + 告警 + replay 成功
- [ ] 限流 key TTL ≠ -1；内存版 `windows` 可回落
- [ ] 慢 SQL 注入 → 3s 超时，连接池不耗尽
- [ ] 四个新指标（`pay.callback{result=refunded|exception}`、`outbox_dead_total`、`hold_expired_total`、`hold_release_failed_total`）全部接入告警

---

## 八、本方案不做的事（明确边界）

1. **不引入分布式事务**（Seata/Saga 框架）：跨库一致性用本地事务 + outbox + 对账，足够
2. **不改订单状态机**：`CLOSED + refund.SUCCESS` 作为合法组合存在，不新增状态值
3. **不做库存分库分表**：`room_stock` 行数 = 房型 × 未来 365 天，量级可控
4. **不重构 `IdempotencyService` 为同事务模型**：列为 P2，用业务唯一键先消灭最坏结果
5. **不做多币种**：V906 已收敛为单币种 CNY，本方案不回头
