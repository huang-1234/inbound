# 入境游酒店提单 / 订单详情 / 取消链路 后端技术方案

> 版本：v1.1　日期：2026-11-27　状态：设计稿（待评审）
> 代码落地现状：见 `./inbound-hotel-booking-server-architecture.md`（分层、数据流、并发、日志、鉴权的实际实现与差异）
> 场景：移动端 H5，海外游客在中国内地旅游，供给为内地酒店。
> 核心口径：**中文是唯一内容源，但后端不下发任何中文展示文案**；前端只接收 code + 结构化参数，翻译发生在渲染层。法律条款是唯一例外，由服务端下发法务定稿的多语言版本。
> 审核：已按 `fullstack-boundary-review` 模式 A（判归属 → 盘数据流 → 过清单 → 扫文档与代码 → 分级输出）复核，修订记录见 §16。**未做代码级验证**（工作区无业务源码）。

---

## 0. 目标、范围与非目标

### 0.1 目标

1. 支撑三个页面：提单页、订单详情页、取消页的完整服务端链路。
2. 把「多语言」问题收敛在前端渲染层，服务端只输出稳定契约：`code + params + 结构化数值/时间戳`。
3. 对交易正确性负责：幂等、状态机、金额服务端计算、退款可追溯、条款与证件可举证。

### 0.2 范围内

- 询价锁价、创建订单、支付回调、订单查询、取消试算、取消执行、退款进度、条款版本查询。
- 与酒店供给、库存、支付、退款、消息、公安登记上报的集成。

### 0.3 非目标

- 不做前端翻译 SDK 选型与 DOM 注入实现（见 `../frontend/inbound-hotel-booking-frontend-design.md`）。
- 不做酒店列表 / 房型列表的检索与排序（只消费其供给属性与报价）。
- 不做通用评价、营销活动、会员体系。
- 不做人民币以外的结算币种；报价与结算币种固定为 CNY。

### 0.4 已确认前提与待决项

| 项 | 结论 | 备注 |
|---|---|---|
| 内容源 | 中文唯一 | 前端文案、后端文案均为中文源 |
| 翻译位置 | 渲染层，本地 SDK | 服务端不参与翻译 |
| 服务端文案 | **不下发中文展示文案** | 只下发 code + params；条款除外 |
| 条款版本 | 法务定稿多语言版本，服务端下发 | 中文源之外的唯一例外 |
| 酒店时区 | `Asia/Shanghai`，固定 UTC+8 | 内地供给，无夏令时 |
| 展示时区 | 用户在前端显式指定，IANA 时区名 | 不信任浏览器自动时区（代理/VPN 可改） |
| 退款汇率规则 | **待财务确认**，v1 按「原支付币种原额原路退回」实现 | 见 §7.3 |
| 境外卡 DCC / 3DS | **待支付团队确认** | 见 §14 |
| 阿拉伯语 RTL | v1 不支持，前端需预留结构 | 见前端方案 |
| 对外 ID | 一律字符串；内部 BIGINT 在 DTO 层转 string | 防 19 位 ID 精度丢失 |
| 服务端时间 | 读接口 body 下发 `serverTime`，304 用 `X-Server-Time` 头（epoch millis） | 前端校准倒计时，禁止用设备本地时间 |
| 最小支持版本 | H5 `h5.3.0.0` 起；旧版本走询价失败降级 | 见 §12 |
| 询价语义 | **弱写**（预占库存 + 写汇率快照），不是纯只读 | 见 §4.1 |
| 超时层级 | 服务 < 网关 < 端上；端上超时后走确认路径 | 见 §5 |
| 展示时区 / 语言 | 缺失或非法返回 `INVALID_PARAM`，不静默兜底 | 见 §6.1 |
| 状态写入方 | 每个迁移都有明确写入方与兜底路径 | 见 §2.1 |

---

## 1. 总体架构

```
H5 (React + TS)
   │  HTTPS / JSON，X-Display-Lang / X-Display-Tz / X-Idempotency-Key
   ▼
API 网关（鉴权、限流、 traceId 注入、幂等 header 透传）
   ▼
交易应用层（Spring Boot）
   ├─ OrderQueryService      订单详情 / 退款进度（只读聚合）
   ├─ OrderCommandService    询价 / 创建 / 取消（写链路）
   ├─ PaymentCallbackHandler 支付回调（内部）
   └─ TermsService           条款定稿版本查询
   ▼
领域层
   ├─ 订单聚合（状态机 + 乐观锁 version）
   ├─ 金额域（CNY 分单位计算、快照、汇率快照）
   ├─ 证件域（结构化字段、校验、加密存储）
   ├─ 取消策略域（规则 JSON → penalty 计算）
   └─ Outbox（本地事务与消息最终一致）
   ▼
基础设施
   MySQL（主从）  Redis（幂等 token / 汇率缓存 / 会话）  MQ（Mafka/Kafka）
   ↓ 外部依赖
   供给服务 / 库存服务 / 支付网关 / 退款网关 / 风控 / 公安上报 / 汇率源
```

组件落地映射（公司内设施）：配置用 Lion，功能开关用 Horn，RPC 用 Octo，消息用 Mafka，监控用 Raptor / CAT。上云或自建时按等价组件替换。

### 1.1 分层硬约束

1. Controller 不写业务逻辑，只做参数绑定与错误码映射。
2. 应用层负责编排与事务边界，**事务内禁止任何 RPC / MQ / 文件 IO**。
3. 领域对象只暴露行为方法，状态变更必须走状态机，禁止直接 setStatus。
4. 所有对下游的写操作都必须有补偿路径，补偿动作由 Outbox 消费者执行。
5. 金额计算只在金额域完成，Controller 与 DTO 不允许出现 `double`。

---

## 2. 领域模型

### 2.1 订单状态机

```
                 ┌──────────── PAY_TIMEOUT ────────────┐
                 ▼                                    │
CREATED ──提交支付──▶ PENDING_PAY ──支付成功──▶ PAID ──酒店确认──▶ CONFIRMED
   │                                          │                  │
   └──用户放弃──▶ CLOSED                       └──取消申请──┐       └──取消申请──┐
                                                          ▼                  ▼
                                                     CANCELLING ──退款成功──▶ CANCELLED
                                                          │
                                                          └──退款失败──▶ REFUND_FAILED（人工介入）
```

| 状态 | 含义 | 允许的下一步 |
|---|---|---|
| `CREATED` | 订单落库，未发起支付 | PENDING_PAY / CLOSED |
| `PENDING_PAY` | 已发起支付，等待回调 | PAID / CLOSED（超时关单） |
| `PAID` | 支付成功，酒店未确认 | CONFIRMED / CANCELLING |
| `CONFIRMED` | 酒店已确认，可入住 | CANCELLING |
| `CANCELLING` | 取消中，退款处理中 | CANCELLED / REFUND_FAILED |
| `CANCELLED` | 已取消，退款完成 | 终态 |
| `REFUND_FAILED` | 退款失败，需人工 | CANCELLED / 重试 |
| `CLOSED` | 超时关闭 | 终态 |

**实现约束**：状态迁移统一走 `OrderStateMachine.transition(from, to, event)`，SQL 带 `WHERE status = ? AND version = ?` 的 CAS，影响行数为 0 时抛 `ORDER_STATUS_CONFLICT`。禁止无条件 update。**权威副本只有 `orders.status` 一份**，前端不得凭本地状态推进流程。

**状态写入方与兜底清单**（每个迁移必须有唯一写入方，否则视为设计缺口）：

| 迁移 | 写入方 | 触发 | 兜底路径 |
|---|---|---|---|
| CREATED → PENDING_PAY | 创建订单应用 | 支付准备成功 | 支付准备失败 → CLOSED 并释放库存 |
| PENDING_PAY → PAID | 支付回调处理器 | 支付网关回调 | 回调丢失由 T+1 对账任务 + 端上结果查询兜底（见 §4.3） |
| PENDING_PAY → CLOSED | 超时关单定时任务 | 超过支付时限 | 任务失败进重试队列 + 告警 |
| PAID → CONFIRMED | 酒店确认回执消费者 | 供给方确认消息 | 回执丢失由对账任务补；未确认也允许取消 |
| CANCELLING → CANCELLED | 退款回调处理器 | 退款成功 | 回调丢失由退款状态轮询兜底 |
| CANCELLING → REFUND_FAILED | 退款回调处理器 | 退款失败 | 人工工单 |
| REFUND_FAILED → CANCELLED | 人工修复入口 | 人工重试成功 | 需二次复核，留审计 |

### 2.2 退款状态机

`INIT → PROCESSING → SUCCESS | FAILED`；`FAILED → PROCESSING`（重试，最多 3 次，之后转人工）。退款单号唯一索引保证重复回调幂等。

**乱序防护**：退款回调也带 `version`，按 `WHERE refund_status = ? AND version = ?` CAS；收到比当前状态更旧的回调直接丢弃并打点（`refund_callback_stale`），不做状态回退。支付回调同理。

### 2.3 取消策略模型

取消政策不存中文句子，存结构化规则：

```json
{
  "policyId": "cp_8821",
  "version": 3,
  "rules": [
    {
      "penaltyType": "FREE",
      "beforeHours": 48,
      "feeMinor": 0,
      "feeCurrency": "CNY"
    },
    {
      "penaltyType": "FIXED",
      "beforeHours": 0,
      "feeMinor": 56800,
      "feeCurrency": "CNY"
    }
  ],
  "deadlineRule": "HOTEL_LOCAL_DAY_18:00",
  "timezone": "Asia/Shanghai"
}
```

服务端根据订单 `checkInAt` 与 `hotelTz` 算出**绝对时间戳** `freeCancelDeadlineAt`，前端只拿到时间戳，不自行推算业务日期。

**规则优先级（原 v1.0 未写明，属契约缺口）**：`deadlineRule` 与 `beforeHours` 同时存在时，**以 `deadlineRule` 为准**；`beforeHours` 仅用于展示兜底，不参与最终计算。`HOTEL_LOCAL_DAY_18:00` 的含义固定为：入住日当天 `Asia/Shanghai` 18:00 对应的绝对时间戳。规则解析失败时按最严格口径处理（不享免费取消）并立即告警，禁止静默按宽松规则放行。

前端拿到 `penaltyType` + `feeMinor` + `currency` 后渲染成预设中文模板再交给 SDK 翻译，不会收到「不可取消」这类中文句子。

---

## 3. 核心表设计

> 金额一律 `BIGINT` 分单位 + `CHAR(3)` 货币代码；时间一律 `BIGINT` epoch millis（UTC）；字符串字段 `utf8mb4`。

### 3.1 订单主表 `orders`

| 字段 | 类型 | 说明 |
|---|---|---|
| `id` | BIGINT PK | 自增主键 |
| `order_no` | VARCHAR(32) UNIQUE | 对外订单号 |
| `user_id` | BIGINT | 从 token 推导，不接受前端传入 |
| `hotel_id` / `room_type_id` | BIGINT | **供给系统 ID 空间**（外部 ID），维度为酒店 / 房型；归一化由供给服务负责，交易服务不二次映射，也不让前端承担映射 |
| `status` | VARCHAR(24) | 见 §2.1 |
| `version` | INT | 乐观锁 |
| `quote_id` | VARCHAR(64) | 询价单号，关联锁价快照 |
| `check_in_at` / `check_out_at` | BIGINT | UTC 绝对时间戳 |
| `hotel_tz` | VARCHAR(48) | 固定 `Asia/Shanghai` |
| `display_tz` | VARCHAR(48) | 用户显式选择的 IANA 时区 |
| `display_lang` | VARCHAR(16) | BCP47，仅用于快照举证 |
| `display_currency` | CHAR(3) | 展示币种 |
| `pay_currency` | CHAR(3) | 支付币种 |
| `total_amount_minor` | BIGINT | CNY 应付总额（分） |
| `total_currency` | CHAR(3) | 固定 CNY |
| `fx_rate_id` | VARCHAR(64) | 汇率快照 ID |
| `terms_version` | VARCHAR(32) | 下单时确认的条款版本 |
| `accepted_lang` | VARCHAR(16) | 用户确认条款时看到的语言版本 |
| `cancel_policy_version` | INT | 取消策略版本，保证后续试算口径一致 |
| `created_at` / `updated_at` | BIGINT | 时间戳 |

索引：`uk_order_no`，`idx_user_created(user_id, created_at)`，`idx_status_created(status, created_at)`。

### 3.2 入住人 `order_guests`

| 字段 | 类型 | 说明 |
|---|---|---|
| `order_id` | BIGINT | FK 逻辑 |
| `given_name` | VARCHAR(128) | 名，**保留原始字符，不转写、不翻译** |
| `surname` | VARCHAR(128) | 姓 |
| `doc_type` | VARCHAR(24) | `PASSPORT` / `HKMO_PERMIT` / `TW_PERMIT` |
| `doc_no_enc` | VARBINARY(512) | AES-GCM 加密，KMS 托管密钥 |
| `doc_no_mask` | VARCHAR(64) | 脱敏展示用 |
| `nationality` | CHAR(2) | ISO 3166-1 alpha-2 |
| `issuing_country` | CHAR(2) | 签发国/地区代码 |
| `doc_expire_at` | BIGINT | 证件有效期 |
| `is_primary` | TINYINT | 是否 primary guest |

唯一索引：`uk_order_doc(order_id, doc_type, doc_no_enc)`，防同一证件重复添加。

### 3.3 金额明细 `order_amounts`

`order_id, item_type(ROOM/TAX/FEE/DISCOUNT/PENALTY/REFUND), amount_minor, currency, fx_rate_id, description_code`。`description_code` 是枚举 code，不是中文文案。

### 3.4 订单快照 `order_snapshots`

`order_id, snapshot_type(CREATE/PAY/CANCEL), payload_json, lang, terms_version, created_at`。

**这是举证核心**：用户当时看到的金额、币种、条款语言版本、政策版本全部固化。禁止后续 UPDATE，只 INSERT。

### 3.5 幂等表 `idempotency_keys`

`idempotency_key, user_id, scope, request_hash, response_json, status(PROCESSING/DONE/FAILED), created_at, expires_at`。

唯一索引 `uk_scope_key(scope, user_id, idempotency_key)`。保留 7 天，定时任务清理。命中时校验 `request_hash`，不一致返回 `IDEMPOTENCY_CONFLICT`，一致则直接返回首次响应（含完整 body）。

**状态补充**：首次处理失败落 `FAILED`，后续复用同 key 返回 `IDEMPOTENCY_PROCESSING_FAILED`，客户端必须换新 key 重试；`PROCESSING` 超过 30 秒由定时任务转 `FAILED` 并释放预占资源，防幂等表悬挂。TTL 7 天须大于业务最长重试窗口（下单 15 分钟），否则会出现旧 key 被清理后重复下单。

### 3.6 其他表

- `payments`：`pay_no` 唯一，记录回调原始报文 `raw_callback_json`，便于对账。
- `refunds`：`refund_no` 唯一，`fx_mode(ORIGINAL_AMOUNT / RATE_AT_REFUND)`，`penalty_minor`，`version`。
- `fx_rates`：`rate_id, base, quote, rate, source, locked_at, valid_until`。
- `cancel_policies`：`policy_id, version, rules_json`。
- `terms_versions`：`scene, lang, version, content, approved_by, effective_at, status`。
- `outbox_events`：`aggregate_type, aggregate_id, event_type, payload_json, status, created_at, sent_at`。
- `audit_logs`：`user_id, action, target, trace_id, created_at`（敏感字段不入库）。

---

## 4. 关键链路

### 4.1 询价锁价（提单页进入时）

1. 校验供给涉外资质：`hotel.accepts_foreign_guest = true`，且证件类型在酒店允许范围内。
2. 调用库存服务预占房量（返回 `holdToken`，TTL 15 分钟）。
3. 调用报价服务重算价格（**不信前端传的价格**），生成 `quoteId`。
4. 取汇率快照（CNY → displayCurrency），写 `fx_rates`，得到 `rateId`。
5. 计算 `freeCancelDeadlineAt`（绝对时间戳）。
6. 返回：金额明细（分 + 币种）、`quoteExpireAt`、取消策略结构化规则、`termsVersion`、`hotelEligibility`。

**失败处理**：任一步失败，释放 `holdToken`，返回对应 code。

**询价不是纯只读**（原 v1.0 表述矛盾，已修正）：它会预占库存、写汇率快照，属**弱写**。因此：
- 每次询价生成新 `quoteId` / `holdToken`，并释放同一用户上一次未使用的 `holdToken`，防止反复询价把房量占满；
- 同一用户 1 分钟内最多 3 次询价，超限返回 `RATE_LIMITED`；
- 释放库存的补偿动作进 Outbox，最多重试 3 次后进死信队列并告警，**不允许无限静默重试**。

### 4.2 创建订单

```
1. 网关校验 token → user_id（绝不从 body 取）
2. 幂等表 INSERT ... ON DUPLICATE KEY：
   - 已 DONE → 返回缓存响应
   - PROCESSING → 返回 PROCESSING，前端保持按钮禁用
   - request_hash 不一致 → IDEMPOTENCY_CONFLICT
3. 校验 quoteId 未过期、价格未变、holdToken 有效
4. 校验 guests：字段完整性、证件有效期覆盖入住期、有效期/国籍/签发国符合 doc_type 分支
5. 校验 termsVersion 为当前生效版本，且 acceptedLang 有定稿版本
6. 风控同步校验（只读，超时按「拦截」处理，不默认放行）
7. 【本地事务】写 orders + order_guests + order_amounts + order_snapshots + outbox(ORDER_CREATED)
   —— 事务内无 RPC、无 MQ、无循环
8. 事务提交后，Outbox 消费者确认库存预占、发支付准备消息
9. 返回 orderId、status、payParams（不透明串，前端不解析）
```

补偿：步骤 7 失败 → 调库存释放（`holdToken`），释放失败进重试队列。风控超时按拦截，是因为入境游证件场景的默认放行风险高于体验损失。

### 4.3 支付回调

- 验签 → 幂等（pay_no 唯一）→ 金额比对（`AMOUNT_MISMATCH` 告警人工）→ 状态机 CAS `PENDING_PAY → PAID`，乱序/过期回调按「更旧 status 直接丢弃」处理。
- 回调中不做退款、不做库存实际扣减，只发 `ORDER_PAID` Outbox 事件，由消费者异步完成。
- 重复回调返回成功，避免网关无限重试。

**确认路径（超时兜底，原 v1.0 缺失）**：
1. 端上写请求超时后，按 `orderId` 调结果查询接口（幂等键也可作为查询键）确认是否支付成功，不直接提示失败。
2. 支付回调丢失由 T+1 对账任务比对支付网关账单补单。
3. 不一致窗口目标 ≤ 5 秒（回调到达至 Outbox 消费完成）；窗口内前端展示「支付处理中」，不展示已支付或失败。

### 4.4 订单详情

- 单条聚合查询：订单主表 + 金额明细 + 入住人（脱敏）+ 退款单（如有）+ 时间线 code 列表。
- **不下发中文状态串、中文原因串、中文酒店名翻译**，只下发状态码与中文原文名称（原文供 SDK 翻译与到店出示）。
- 时间线元素：`{ "eventCode": "PAY_SUCCEEDED", "at": 1730000000000, "params": {} }`，前端映射成中文模板再翻译。
- ETag = `updatedAt + version`，未变更返回 304，降低跨境带宽；**304 响应头仍必须带 `X-Server-Time`**，否则前端拿不到校时基准（原 v1.0 与 §0.4「所有读接口下发 serverTime」矛盾，已明确）。
- 降级：退款单查询失败时返回订单主体 + `refundUnavailable: true`，不让整页 500；其他可选区块（英文译名、客服信息）缺失时局部隐藏，不整页失败。

### 4.5 取消试算（只读）

1. 校验订单状态允许取消。
2. 用订单快照里的 `cancel_policy_version` 重算规则，**不用当前最新政策**（否则用户下单后政策调整会引发纠纷）。
3. 计算罚金（分）、退款额（分）、退款币种、预计到账工作日。
4. 返回 `freeCancelDeadlineAt`、`penalty`、`refundAmount`、`fxMode`、`refundEtaWorkdays`。
5. 不写库、不占库存、不发消息。

### 4.6 取消执行

```
1. 幂等校验（scope = ORDER_CANCEL）
2. 重新试算（防止试算后时间跨过截止点，罚金变化）
   - 若罚金变化 → 返回 PENALTY_CHANGED，前端必须重新展示试算页
3. 【本地事务】状态机 CAS → CANCELLING；写 refunds(INIT)；写 order_snapshots(CANCEL)；写 outbox(REFUND_REQUESTED / INVENTORY_RELEASE)
4. Outbox 消费者调用退款网关；成功后 CAS → SUCCESS → 订单 CANCELLED
5. 退款失败：状态 REFUND_FAILED，告警 + 人工工单；前端统一展示「处理中 / 需人工核实」，**禁止展示「已退款」**（原 v1.0 口径不一致，已修正）
```

**重复点击防护是三层**：前端按钮禁用 + `X-Idempotency-Key` 稳定复用；服务端幂等表；`refund_no` 唯一索引 + 状态机 CAS。

---

## 5. 幂等、并发与事务边界

| 手段 | 用在哪 | 注意 |
|---|---|---|
| 唯一索引 | `order_no`、`refund_no`、`pay_no`、`uk_order_doc` | 最后一道防线，不能只靠应用层 |
| 幂等表 | 创建订单、取消订单 | `request_hash` 校验，防同 key 不同参 |
| 状态机 CAS | 所有状态流转 | `WHERE status=? AND version=?`，0 行即冲突 |
| 令牌 / 预占 | 库存 holdToken、报价 quoteId | TTL 15 分钟，过期释放 |
| Outbox | 本地事务与消息一致 | 禁止「写库后直接发 MQ」 |

**事务边界红线**：事务内不调 RPC、不发 MQ、不跑长循环、不做文件 IO。`@Transactional` 只回滚 `RuntimeException`，受检异常必须显式标记；自调用不生效；默认隔离级别 RC（MySQL），行锁 + 唯一索引防并发写。

**重试放大**：所有下游 RPC 统一超时 800ms、最多 1 次重试，且只对幂等读重试；写操作不自动重试，由 Outbox 补偿。

### 5.1 超时层级（原 v1.0 设反，已修正）

原表述「网关超时需大于端上超时」会让端上先放弃而服务端仍在执行，正是超时链路事故的根因。正确层级：

```
DB / 下游 RPC 800ms  <  服务处理 1.5s  <  网关 3s  <  端上 5s（写）/ 3s（读）
```

- 端上超时后**不直接提示失败**，按 §4.3 走结果查询 / 状态轮询确认路径。
- 幂等键同时作为查询键，允许端上用同一 key 查首次结果。
- 不得通过单纯「对齐超时时间」来解决问题。

### 5.2 空值三态与默认值（服务端口径）

| 字段 | 未传 | 传空 | 传 0 |
|---|---|---|---|
| `displayLang` / `displayTz` | 400 `INVALID_PARAM` | 400 `INVALID_PARAM` | 不适用 |
| `guests` | 400 `INVALID_PARAM` | 400 `INVALID_PARAM` | 不适用 |
| `docNo` / `givenName` / `surname` | 400 `INVALID_PARAM` | 400 `INVALID_PARAM` | 不适用 |
| `fee.amount` / `penalty.amount` | 视为 0（合法免费） | 视为 0 | 0 是合法值，不按空处理 |

- 默认值只在服务端定义一处，响应中显式返回；前端用 `??` 兜底，禁止 `||`（会吞掉 0 / false）。
- 未知枚举值（含下游新增的 `docType` / `penaltyType`）按「未知」兜底处理并打点，不抛 500、不按最宽松口径放行。

### 5.3 不一致窗口

Outbox 带来的最终一致窗口目标 ≤ 5 秒；窗口内前端只展示服务端返回的权威状态，乐观更新失败时回滚展示并提示刷新，不自行推进状态。窗口超时未收敛的订单进 `outbox_pending_count` 告警。

---

## 6. 时间与证件

### 6.1 时间口径

- 存储：`epoch millis`（UTC），无字符串日期。
- 酒店时区：`Asia/Shanghai`，固定 UTC+8；取消截止时间由服务端按绝对时间点算出。
- 展示时区：header `X-Display-Tz` 传 IANA 名（如 `America/New_York`），服务端只回填到快照，展示转换在前端做（用 IANA tzdb 处理 DST）。
- 前端拿到的是绝对时间戳，不做「加 8 小时」这种业务计算；校时用响应中的 `serverTime`（含 304 的 `X-Server-Time` 头）。
- 入住日/离店日按酒店时区解释；详情页同时展示酒店当地时间（含 UTC+8 标识）与用户时区时间。
- `X-Display-Tz` 必须是合法 IANA 名、`X-Display-Lang` 必须是合法 BCP47；缺失或非法返回 400 `INVALID_PARAM`，**不静默兜底**（这两项参与订单举证，默认值会污染证据）。

### 6.2 证件与姓名

- 数据库 `utf8mb4`；姓名保留原始 Unicode 字符（`ü / ñ / Ø` 等），**禁止 transliterate、禁止过滤非 ASCII**。
- 表单显式分 `givenName` / `surname`，字段含义通过前端预设文案说明，不依赖翻译后的语义猜测。
- `doc_type` 分支校验：
  - `PASSPORT`：护照号格式按国籍分支校验；有效期需覆盖离店日；国籍与签发国必填。
  - `HKMO_PERMIT` / `TW_PERMIT`：中国香港、中国澳门、中国台湾地区居民来往内地通行证，按证件规则校验，不当作外国护照处理。
- 全部入住人必须登记，缺一不可提交（内地公安要求）。
- 证件号 AES-GCM 加密存储，密钥走 KMS；展示只返回脱敏串；日志、异常栈、监控标签中禁止出现证件号原文。
- 公安上报通过 Outbox 异步执行，失败进重试队列并告警。

---

## 7. 金额、汇率与退款

### 7.1 三个币种必须分离

| 概念 | 字段 | 值 |
|---|---|---|
| 报价 / 结算币种 | `totalCurrency` | 固定 CNY |
| 支付币种 | `payCurrency` | CNY 或用户选择的境外卡币种 |
| 展示币种 | `displayCurrency` | 用户选定的展示币种 |

金额对象统一为 `{ "amount": <minor>, "currency": "<ISO4217>" }`，`amount` 为最小货币单位整数。前端禁止 `toLocaleString`，避免 locale 改写千分位导致金额语义变化。

### 7.2 汇率快照

每次询价生成 `rateId`，记录源、锁汇时点、有效期。订单快照固化 `rateId`。展示金额由服务端按快照汇率换算后下发数值，**前端不做乘法**。

### 7.3 退款汇率（关键决策点）

- **v1 默认（推荐）**：`fxMode = ORIGINAL_AMOUNT`。用户以某币种支付 100.00，取消时原路退回同币种 100.00，汇率波动由平台承担。对用户最可解释，客诉最低。
- **备选**：`fxMode = RATE_AT_REFUND`。按退款时汇率把 CNY 退款额换算回原币种，用户可能少收多收，必须在取消页明确写出规则并经财务确认。
- 两种模式都写入订单快照与条款定稿版本；未确认前不得上线第二种。
- **罚金与退款的计算顺序（原 v1.0 未写明，属资损口径缺口）**：罚金以 CNY 分为整数计算；先按订单快照汇率把罚金折算为**支付币种**金额（`ROUND_HALF_UP`，保留该币种最小单位），再用「支付网关实际扣款的支付币种金额 − 折算罚金」得到退款额。CNY 金额只用于平台内部对账，不直接作为用户退款额。
- 折算产生的尾差归属需在财务确认 `fxMode` 时一并定死；未确认前不得上线 `RATE_AT_REFUND`。

### 7.4 退款周期

取消页必须展示预计到账工作日（境外卡 7~15 工作日）。该数值由支付通道能力决定，作为配置项下发，不硬编码在前端。

---

## 8. 条款版本化（中文源的唯一例外）

1. `terms_versions` 表按 `scene + lang + version` 存**法务定稿文本**，中文为源语言，其他语言由法务确认，不是机器翻译结果。
2. 下单时校验：
   - `termsVersion` 必须是当前生效版本，否则 `TERMS_VERSION_EXPIRED`，前端重新拉取并让用户重新确认。
   - `acceptedLang` 必须有对应定稿版本，否则不允许提交。
3. 用户勾选动作记录到 `order_snapshots(acceptedLang, termsVersion)`。
4. 取消政策在条款中以结构化规则 + 定稿文本双重表达；数字口径以结构化规则为准。
5. 条款接口 `/api/v1/terms` 是唯一允许下发自然语言文本的接口，且只下发已审核定稿版本。

> 「以中文原文为准」不能单独作为对境外有效告知的依据，因此 **不做机器翻译 + 免责声明** 的方案。

---

## 9. 涉外供给校验

- 供给属性：`acceptsForeignGuest`、`allowedDocTypes`、`advanceNoticeHours`、`requiresPoliceRegistration`。
- **列表页与提单页都要前置过滤**：只支持「可接待外宾」的酒店展示与下单，不能等到下单后拒绝。
- 部分酒店需要提前报备（公安系统录入耗时），`advanceNoticeHours` 需纳入可订判断。
- 下单后酒店拒绝接待：平台责任，走全额退款 + 赔付，赔付规则为待决项。
- 酒店中文名、中文地址原文必须透传（供到店出示、给司机看），不做 transliterate；英文译名若由供给方提供则作为独立字段下发。

---

## 10. 观测与告警

| 指标 | 说明 | 告警阈值（示例，上线后校准） |
|---|---|---|
| `order_create_qps` | 提单 QPS | 超过容量评估 80% |
| `idempotency_hit_rate` | 幂等命中率 | 突增 3 倍 → 怀疑前端重复提交 |
| `pay_callback_fail_rate` | 支付回调失败率 | > 1% 持续 5 分钟 |
| `order_status_conflict_rate` | 状态冲突率 | > 0.5% |
| `refund_backlog` | 退款单 PROCESSING 堆积 | > 50 单或 > 10 分钟 |
| `fx_rate_stale_count` | 汇率快照过期数 | > 0 |
| `doc_validate_fail_rate` | 证件校验失败率 | 突增 → 怀疑字符集被过滤 |
| `terms_version_mismatch` | 条款版本不一致 | > 0 |
| `outbox_pending_count` | 未投递事件 | > 1000 |
| `translation_failed_count`（前端上报） | 漏翻/错翻 | 突增即查 |

- 每个请求注入 `traceId`，贯穿网关 → 应用 → 下游；响应回显 `requestId`，前后端埋点用同一字段对齐口径。
- **指标口径必须写进契约**：`order_create_qps` / `idempotency_hit_rate` / `pay_callback_fail_rate` 由服务端计算；`translation_failed_count` 由前端上报；双端不得各算各的。新增指标先定计算方再上线。
- 双源不一致、鉴权失败、长度超限、乱序回调各有独立错误码，禁止用一个通用错误码吞掉（对应 `IDEMPOTENCY_CONFLICT` / `FORBIDDEN` / `PAYLOAD_TOO_LARGE` / `refund_callback_stale`）。
- 错账类问题（金额不一致、退款金额异常）一律电话告警，不走普通工单。

### 10.1 落地实现（2026-11-28）

抓取入口：`GET /actuator/prometheus`（`/actuator/health`、`/actuator/health/{liveness,readiness}` 供 K8s 探针）。`/actuator/**` 不走业务鉴权与限频，也不计入业务指标。

| 方案指标 | 实际指标名 | 计算方式 |
|---|---|---|
| `order_create_qps` | `order_create_total{result,code}` | `rate(order_create_total{result="success"}[1m])`；幂等重放不计入 |
| `idempotency_hit_rate` | `idempotency_request_total{result}` | `1 - rate(result="new") / rate(全部)`，`result` ∈ new/done/processing/failed/conflict |
| `pay_callback_fail_rate` | `pay_callback_total{result,code}` | `rate(result="fail") / rate(全部)`，`result` ∈ ok/duplicate/fail |
| `order_status_conflict_rate` | `api_error_total{code="ORDER_STATUS_CONFLICT"}` | 与 `http_server_requests_seconds_count` 同窗口相除 |
| `doc_validate_fail_rate` | `api_error_total{code="GUEST_DOC_INVALID"}` | 同上 |
| `terms_version_mismatch` | `api_error_total{code="TERMS_VERSION_EXPIRED"}` | 直接计数 |
| `fx_rate_stale_count` | `api_error_total{code="FX_RATE_UNAVAILABLE"}` | 直接计数（汇率快照过期/不可用时抛该码） |
| `refund_backlog` | `refund_backlog`（Gauge） | 定时任务 60s 查库刷新 `refunds WHERE status='PROCESSING'`，抓取时不打库 |
| `outbox_pending_count` | `outbox_pending`（Gauge） | 同上，`outbox_events WHERE status='PENDING'` |
| `translation_failed_count` | 前端上报，不落服务端指标 | — |

- 通用请求指标由 Micrometer 自带 `http_server_requests_seconds_{count,sum}` 提供（含 `uri/status/outcome` 标签），无需自建。
- 服务健康默认只判 `db`：`management.health.kafka.enabled` / `management.health.redis.enabled` 跟随 `MQ_ENABLED` / `REDIS_LIMITER` 开关，避免下游未启用时把实例判死。
- 指标只做计数与读内存 Gauge，**禁止**在抓取路径上执行 SQL 或调用下游。
- 仍未做：Grafana 看板与告警规则（部署侧），OTLP 链路追踪（方案要求 `traceId` 已随 `X-Trace-Id` 贯穿，但未接 collector）。

---

## 11. 容量与成本（示例假设，需按真实数据替换）

| 项 | 假设 | 结论 |
|---|---|---|
| 提单峰值 | 50 QPS | 单实例 20 连接池可撑，4 实例冗余 |
| 订单详情峰值 | 300 QPS | Redis 缓存订单主档，命中率目标 90% |
| 取消峰值 | 20 QPS | 异步退款，不阻塞请求 |
| MQ 峰值 | 200 msg/s | 分区数按消费能力预留 3 倍 |
| 数据库增长 | 1 万单/日 | 订单表单库约 3 GB/年，无需分表；快照表单独归档 |
| 带宽 | 详情页 2 KB/次 | 开启 ETag 与 gzip，跨境节省显著 |
| 请求体上限 | body 64 KB，header 8 KB | 超限返回 `PAYLOAD_TOO_LARGE`，不静默截断 |
| 查询上限 | 单次最多 20 条入住人；列表类查询上限 100 | 超限返回 `INVALID_PARAM`，提示分批 |
| 限频维度 | 用户 + 接口；创建订单 10 次/分钟，取消 5 次/分钟 | 超限 `RATE_LIMITED`，带 `retryAfterMs` |

**最坏单点放大（原 v1.0 只给均值，缺放大分析）**：

| 单点 | 最坏输入 | 放大倍数 | 降级路径 |
|---|---|---|---|
| 单一热门酒店 | 同一酒店 500 单同时取消 | 库存回滚事件放大 25 倍 | 库存回滚按酒店聚合批处理，超时进死信 |
| 汇率源 | 单一源不可用 | 全部询价失败（100%） | 用 5 分钟内有效快照兜底，超过则阻断询价并提示 |
| Redis 订单缓存 | 缓存击穿到 DB | DB QPS 放大 10 倍 | 空值缓存 + 单飞 + 本地二级缓存 |
| 幂等表 | 同 key 被重放 100 次 | 查询放大 100 倍 | 命中直接返回缓存响应，不打下游 |

- 超限降级：body / header 超限返回 413 且不静默截断；限频命中返回 `RATE_LIMITED` + `retryAfterMs`，端上按钮倒计时，不自动重试。
- 压测必须覆盖：重复提交、支付回调并发、退款回调乱序、下游超时、单酒店集中取消。故障演练：杀实例、断支付网关、断汇率源、MQ 积压。

---

## 12. 发布、灰度与回滚

- **DDL 用 expand-contract**：先加可空列 → 双读 → 切读 → 观察一个版本周期 → 删列。禁止直接改列类型或原地删列。
- 新链路挂在 Horn 开关后，按用户维度灰度 1% → 10% → 100%。
- 三层回滚：开关秒级、代码分钟级、**数据不可回滚**。
- 凡写数据的变更必须附带补偿脚本，并在预发演练：
  - 订单错写：按 `order_no` 生成反向订单 + 退款单。
  - 库存错占：按 `holdToken` 批量释放。
  - 快照缺失：从支付回调原始报文重建。
- 发布前检查清单：条款版本是否生效、汇率源是否可用、支付通道证书是否有效、开关默认值是否关闭。
- **存量接口加校验的推进路径**：先只告警 7 天 → 灰度拒绝 1% → 10% → 全量拒绝；不得直接开启强校验。
- **条件变化的派生状态**：入住日期、房型、证件类型任一变化，原 `quoteId` / `holdToken` / 价格立即失效，前端必须重新询价；服务端不复用旧快照。

### 12.1 环境能力矩阵（原 v1.0 缺失）

| 能力 | 线下 | 预发 | 线上 | 不一致时的兜底 |
|---|---|---|---|---|
| 支付回调 | Mock 立即回调 | 沙箱回调，可重放 | 真实网关异步回调 | 测试必须覆盖「回调丢失 → 对账补单」 |
| 公安上报 | 不打真实上报 | 打.Mock | 真实上报 | 失败进 Outbox 重试队列，不因测试环境成功而省略 |
| 汇率源 | 固定样例汇率 | 沙箱汇率 | 真实汇率源 | 预发/线上必须验证快照过期路径 |
| 条款定稿 | 样例版本 | 法务预发版本 | 生效版本 | 线上未生效版本禁止下单 |
| 缓存清理 | 每次构建清空 | 不清 | 不清 | 测试不得依赖「缓存已清」才通过 |

- 账号切换：Redis 订单缓存 key 必须绑定 `userId + orderId`，切换账号时前端订阅登录态变化事件强制失效，服务端仍校验归属，不依赖前端过滤。

---

## 13. 安全与合规

1. **认证与授权**：token 由统一登录服务签发，只走 `Authorization` header，**禁止进 URL 或 body**；有效期与登出/改密作废由登录服务负责，交易服务只处理失效响应。网关统一解析 token，业务层不另开解析路径；用户态切换时订单缓存立即失效。token 推导 userId，任何接口都校验 `order.userId == token.userId`，防水平越权；内部回调接口走独立签名 + 内网白名单，防垂直越权。
2. **金额不可信**：所有金额服务端重算，前端传的价格一律丢弃。
3. **XSS / CSRF**：H5 用 Bearer header 而非 cookie，规避 CSRF；前端输出按 text 处理。
4. **SSRF**：酒店图片代理走白名单域名。
5. **敏感数据**：证件号加密存储、脱敏展示、日志脱敏；GDPR 场景提供数据访问与删除入口（删除需满足内地公安留档要求，冲突时按法定要求保留并告知用户）。
6. **密钥**：KMS 托管，定期轮换，不落代码库。
7. **审计**：所有取消、退款、条款确认动作写 `audit_logs`。
8. **跨境网络**：静态资源与翻译 SDK 就近 CDN；接口超时设置考虑跨境 RTT。
9. **降级红线**：合规（条款、证件上报）与资金（支付、退款、罚金计算）相关依赖不可用时必须阻断并明确提示，不允许无提示降级；只有展示类依赖（酒店图片、英文译名、客服信息）可静默降级。

### 13.1 依赖阻断 / 降级矩阵（原 v1.0 只有原则，缺逐项结论）

| 依赖 | 不可用时的处理 | 是否可降级 | 用户提示 |
|---|---|---|---|
| 供给 / 报价 | 阻断下单 | 否 | 明确提示稍后重试 |
| 库存预占 | 阻断下单 | 否 | 明确提示房量不足或服务不可用 |
| 汇率源 | 5 分钟内快照可兜底，超时阻断 | 有限 | 展示汇率锁定时间 |
| 风控 | 超时按拦截 | 否 | 明确提示未通过校验 |
| 支付网关 | 阻断支付，允许查结果 | 否 | 处理中 + 确认路径 |
| 退款网关 | 落退款单 + 异步重试 | 否（资金） | 处理中 / 需人工核实 |
| 公安上报 | Outbox 重试 + 告警 | 否（合规） | 不因上报失败谎报成功 |
| 酒店图片 / 英文译名 / 客服信息 | 隐藏对应区块 | 是 | 无需提示 |

### 13.2 数据落点与留存（原 v1.0 缺失）

| 数据 | 落点 | 是否进日志 / APM | 留存 | 脱敏 |
|---|---|---|---|---|
| token | header → 网关 → 应用内存 | **禁止** | 不落库 | — |
| 证件号 | body → DB（AES-GCM）→ 响应脱敏串 | **禁止** | 按公安留档要求，待法务确认 | `docNoMask` |
| 姓名 | body → DB（`utf8mb4`）→ 响应原文 | 禁止 | 同上 | 列表可见，详情按需 |
| 订单金额 | DB + 快照 + 响应 | 可（仅数值） | 3 年 | — |
| `traceId` / `requestId` | header → 日志 / APM / 埋点 | 是 | 30 天 | 不含敏感值 |

- body 不进访问日志；异常栈打印前过滤证件字段；上报链路走统一网关，不直连独立域名。

---

## 14. 风险与待决清单

| 项 | 状态 | 影响 | 建议动作 |
|---|---|---|---|
| DCC 是否开放「以本币支付」 | 待支付团队确认 | 成本与合规 | 由支付侧给出方案后再定 `payCurrency` 枚举 |
| 3DS 支持范围与成功率 | 待支付团队确认 | 支付成功率 | 明确通道能力后写入条款 |
| 退款汇率规则 | 待财务确认 | 资损风险 | v1 按原额原路退回，财务确认后固化 |
| 条款多语言定稿流程 | 待法务确认 | 告知义务 | 明确各语种审核人与生效机制 |
| 酒店拒接待赔付规则 | 待运营确认 | 客诉与成本 | 定义赔付上限与审批流 |
| 阿拉伯语 RTL | v1 不支持 | 可用性 | 前端结构预留，后续评估 |
| 客服语种与时段 | 待客服确认 | 体验 | 在详情页展示服务语言与时段 |

---

## 15. 交付检查清单

- [ ] 状态机所有非法迁移有单测覆盖。
- [ ] 创建订单 / 取消接口重复提交 100 次，只产生 1 单 / 1 退款单。
- [ ] 支付回调乱序、重复、金额不符三类用例通过。
- [ ] 取消试算跨过截止时间时返回 `PENALTY_CHANGED`，前端重新确认。
- [ ] 订单快照包含金额、币种、汇率快照、条款版本、确认语言。
- [ ] 接口响应中无任何中文展示文案（条款接口除外）。
- [ ] 证件号在日志、监控、异常栈中不可检索。
- [ ] DDL 回滚脚本与补偿脚本在预发演练通过。
- [ ] 空值三态：`displayTz` / `displayLang` / `guests` 未传、传空均返回 `INVALID_PARAM`；`fee.amount = 0` 被当作合法值。
- [ ] 询价连续调用 4 次只保留最新 `holdToken`，第 4 次返回 `RATE_LIMITED`。
- [ ] 支付回调丢失 / 乱序 / 重复三类场景收敛到正确状态，端上超时后查询结果接口能确认支付成功。
- [ ] 304 响应带 `X-Server-Time`，前端校时偏移正确。
- [ ] 账号切换后旧账号订单缓存不可达，服务端返回 `FORBIDDEN`。
- [ ] 环境能力矩阵逐项在预发验证，未依赖「缓存已清」的测试用例。
- [ ] 取消策略 `deadlineRule` 与 `beforeHours` 冲突时按 `deadlineRule` 计算；解析失败按最严格口径并告警。

---

## 16. 审核修订记录（fullstack-boundary-review 模式 A，v1.0 → v1.1）

### 16.1 归属判定

| 问题面 | 归属 | 理由 |
|---|---|---|
| token 签发 / 有效期 / 作废 | 登录服务（契约方） | 只有签发方能判断有效性；交易服务只推导 userId 并处理失效响应 |
| `userId` 来源 | 服务端（契约方） | 凭证推导，前端传值仅用于日志 |
| `displayTz` / `displayLang` 参数位置与校验 | 服务端（契约方） | header 由契约定义，合法性校验服务端做；前端只提供值 |
| 询价预占与限频 | 服务端（契约方） | 库存权威在服务侧，前端防抖不能防资源放大 |
| 状态权威与写入方 | 服务端（契约方） | 权威副本只有 `orders.status`，前端不推进状态 |
| 页面超时后的确认路径 | 服务端提供接口，前端调用 | 只有后端能确认操作是否落库；前端不自行推断成功 |

**实现 bug 与契约缺陷分开**：本次命中项全部是**契约缺陷 / 文档缺项**（写入方未定义、超时层级写反、询价语义标错、字段三态未写），不是某个实现方的代码 bug；不把契约问题降级成「前端注意别点太快」。

### 16.2 本次修订项

| 编号 | 类别 | 原状态 | 修订 |
|---|---|---|---|
| R1 | 状态机 | 文档未说明写入方 | §2.1 补写入方 / 兜底清单，§2.2 补乱序 CAS |
| R2 | 取消策略 | 文档矛盾（双口径无优先级） | §2.3 定 `deadlineRule` 优先 + 解析失败兜底 |
| R3 | 询价语义 | 文档矛盾（写操作标为只读） | §4.1 改为弱写 + 限频 + 释放补偿 |
| R4 | 超时链路 | 文档矛盾（层级设反） | §5.1 反转层级 + 确认路径 + 幂等键查询 |
| R5 | 退款口径 | 文档缺项 | §7.3 罚金折算与尾差口径，§4.6 前端展示对齐 |
| R6 | 字段三态 | 文档未说明 | §5.2 + §6.1 缺失/非法不兜底 |
| R7 | 不一致窗口 | 文档未说明 | §5.3 定义 ≤5s 与前端表现 |
| R8 | 容量放大 | 文档未说明 | §11 最坏放大表 + 超限降级 |
| R9 | 环境能力 | 文档未说明 | §12.1 环境矩阵 + 缓存绑定 userId |
| R10 | 依赖降级 | 原则有、逐项无 | §13.1 阻断/降级矩阵 |
| R11 | 数据落点 | 文档未说明 | §13.2 落点 / 留存 / 脱敏表 |
| R12 | 可观测 | 口径未定义 | §10 指标计算方与独立错误码 |
| R13 | ID 维度 | 文档未说明 | §3.1 标注供给 ID 空间与归一化责任方 |
| R14 | 幂等状态 | 文档缺项 | §3.5 补 FAILED / PROCESSING 超时与 TTL 校验 |
| R15 | 304 校时 | 文档矛盾 | §4.4 明确 304 带 `X-Server-Time` |

### 16.3 Owner 与触发重新评审条件

| 契约条款 | Owner | 触发强制复审 |
|---|---|---|
| 参数位置与 header（`X-Display-Lang` / `X-Display-Tz` / `X-Idempotency-Key` / `X-Server-Time`） | 交易服务负责人 | 新增或改动 header、传参方式变更 |
| 幂等键生成 / 复用 / TTL | 前端 + 交易服务共同 | TTL 或复用规则变更 |
| 状态机与写入方 | 交易服务负责人 | 新增状态或迁移、新增写入方 |
| 金额 / 罚金 / 汇率口径 | 交易服务 + 财务 | `fxMode` 或舍入规则变更 |
| 条款版本与定稿语言 | 法务 + 交易服务 | 版本机制或定稿流程变更 |
| 指标口径与错误码 | 交易服务 + 前端 | 任一端新增指标或错误码 |

### 16.4 同步待办（本次未改其他文档）

- 接口契约文档需同步新增：`IDEMPOTENCY_PROCESSING_FAILED`、支付结果查询接口、`X-Server-Time` 响应头、询价限频 `RATE_LIMITED` 说明。
- 前端技术方案需同步：端上超时确认路径、304 校时头、询价限频提示、退款失败展示文案。
- 上述两项未同步前，本方案不得进入联调。

> **同步状态（2026-11-27）**：接口契约已同步，见该文档 §8「服务端实现同步记录」；服务端已按本方案落地于 `servers/`（Java 17 / Boot 3.2.5 / Spring JDBC），并补齐 §2.1 超时关单写入方、§4.6 退款失败转 `REFUND_FAILED`、§5.2 三态校验、§6.2 证件 AES-GCM 与 `doc_no_hash` 唯一键。
>
> **v1.3 追加（2026-11-27）**：自测报告里 5 条未覆盖分支已用真实断言补齐（`UncoveredBranchTest`，全量 66 用例通过）；`CANCEL_DEADLINE_PASSED` 因「试算既要 200 完整金额又要 400 错误码」自相矛盾，按契约 v1.3 §8.2 收敛移除，免费取消截止已过统一由 `isFreeCancel=false` + 非零 `penalty` 表达。前端方案同步仍待办。
>
> **v1.4 追加（2026-11-28）**：按 §10 补齐上线依赖——引入 `spring-boot-starter-actuator` + `micrometer-registry-prometheus`（指标口径见 §10.1），引入 `flyway-core` / `flyway-mysql` 接管 DDL：`db/schema.sql` → `db/migration/V1__init_schema.sql`，种子数据 → `db/seed/V900__dev_fixture.sql`（仅 test/dev 加载，约定 V900+ 保留给种子、生产迁移用 V2–V899）。`/actuator/**` 已在 `RequestContextFilter` 放行。H2 冒烟：`/actuator/health=UP`、readiness=UP、prometheus 抓取到全部自定义指标。
>
> **v1.5 追加（2026-11-28）**：本地补齐真实运行环境（Temurin JDK 17.0.21.1 + MySQL 8.0.44，手工 tar 安装，无 brew/docker），并在真实 MySQL 上跑通询价→下单→支付回调→取消全链路（明细见 `local-environment-setup-and-startup.md`）。期间修掉一个 H2 掩盖的移植性缺陷：`CREATE INDEX IF NOT EXISTS` 不被 MySQL 8 支持，已改为两端通用 DDL；存量库纳管改用 `baseline-on-migrate + baseline-version=1` 跳过 V1。口径：**DDL 只允许 MySQL 8 与 H2 的交集，H2 通过不等于 MySQL 通过**。
>
> **v1.6 追加（2026-11-28）**：本地调试页接入 `springdoc-openapi-starter-webmvc-ui:2.6.0`（Boot 3.2.5 实测兼容），`/swagger-ui/index.html` 可交互调试，`/v3/api-docs` 出规范；公共头通过 `OperationCustomizer` 补到每个接口，`RequestContextFilter` 放行 `/swagger-ui`、`/v3/api-docs` 等文档路径。生产可 `springdoc.api-docs.enabled=false` 关闭。
>
> **v1.7 追加（2026-11-28）**：新增 `GET /api/v1/orders` 当前用户订单列表（契约 §5.9），keyset 分页 + 酒店主档批量查询，只返回摘要、不返回证件/条款/退款详情；用户身份仍从 `RequestContext` 推导。契约 §8.3、接口自测报告已同步。

### 16.5 证据与边界

- **事实来源**：本方案 v1.0 原文、`fullstack-boundary-review/SKILL.md`、`references/boundary-checklist.md`（26 类）、`references/document-review-checklists.md`（后端方案清单）。
- **未复核项**：业务源码（工作区无源码目录），未做代码级验证，无 `file:line` 结论。
- **待核实项**：容量假设（50 / 300 / 20 QPS）、7~15 工作日到账、≤5s 不一致窗口均为示例值，需线上数据与支付通道口径校准；DCC / 3DS、退款汇率、条款定稿流程仍待对应团队确认。
- **建议性质**：所有修订为设计阶段建议，未产生代码变更。
