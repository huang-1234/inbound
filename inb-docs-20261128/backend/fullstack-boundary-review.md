# backend 目录文档审核报告

> 审核模式：`fullstack-boundary-review` 模式 A（判归属 → 盘数据流 → 过清单 → 扫文档与代码 → 分级输出）
> 审核对象：`inbound-hotel-booking-backend-design.md`（v1.1）、`inbound-hotel-booking-api-contract.md`（v1.0）
> 日期：2026-11-27　未做代码级验证（当前 servers 目录为空，无既有实现）

---

## 结论摘要

后端方案 v1.1 已修复上一轮 15 项，但**接口契约仍是 v1.0，未同步 v1.1 的口径**，导致 4 处文档矛盾、7 处缺项。最高优先级：契约缺支付结果确认接口与幂等处理中错误码，会直接让端上超时后无法确认下单是否成功。

## 审核范围

| 文档 | 版本 | 结论 |
|---|---|---|
| 后端技术方案 | v1.1 | 已写明大部分归属与边界；§16 有完整修订记录 |
| 接口契约文档 | v1.0 | 未同步 v1.1，存在矛盾与缺项 |
| 代码 | — | 未扫描，servers 目录为空 |

## 归属判定

| 问题面 | 归属 | 理由 |
|---|---|---|
| 响应头 `X-Server-Time` / `ETag` | 服务端（契约方） | 校时与版本由服务端产生，前端只消费 |
| 支付结果确认接口 | 服务端 | 只有后端能确认操作是否落库 |
| 幂等处理中错误码 | 服务端 | 幂等表状态只有服务端可见 |
| `deadlineRule` 优先级 | 服务端 | 罚金计算在服务端，前端不得自行判定 |
| 展示金额换算与尾差 | 服务端 + 财务 | 金额权威在服务端，舍入规则需财务定稿 |

实现 bug 与契约缺陷分开：本次全部是**契约缺陷**，不是代码 bug。

## 文档缺项与矛盾

| 项 | 文档现状 | 风险 | 应补充内容 |
|---|---|---|---|
| `X-Server-Time` 响应头 | 矛盾 | 后端 v1.1 §4.4 规定 304 带头，契约 §2.4 只写 body | 契约补响应头清单与 304 示例 |
| 支付结果查询接口 | 缺项 | 端上超时无确认路径 | 契约新增 `GET /orders/{orderId}/pay-result` |
| 幂等处理中错误码 | 缺项 | 契约 §5.2 写「 PROCESSING 变体」但无 code | 定义 `IDEMPOTENCY_PROCESSING` / `IDEMPOTENCY_PROCESSING_FAILED` |
| `deadlineRule` 优先级 | 矛盾 | 契约同时返回 `beforeHours` 与 `deadlineRuleCode`，未说明谁优先 | 注明以 `deadlineRule` 为准 |
| 错误码表完整性 | 缺项 | `ORDER_NOT_FOUND` / `RISK_REJECTED` / `TERMS_LANG_UNAVAILABLE` 出现在接口处但不在错误码表 | 补入错误码表 |
| 询价限频 | 缺项 | 后端 v1.1 限 3 次/分，契约未列 `RATE_LIMITED` | §5.1 错误列表补 `RATE_LIMITED` |
| 退款金额换算尾差 | 缺项 | 后端 v1.1 定义折算顺序，契约无 | 契约 §5.4 写清 `refundDisplay` 计算与舍入 |
| `CANCEL_DEADLINE_PASSED` 语义 | 矛盾 | §5.4 说仍返回试算，却把该 code 列为错误 | 明确仅作前端提示参数，不作为 HTTP 错误 |
| ETag 格式 | 缺项 | 后端定义 `updatedAt+version`，契约只说支持 ETag | 契约写明格式与 `If-None-Match` 用法 |

## 命中项明细

| 等级 | 位置 | 机理 | 影响 | 建议动作 |
|---|---|---|---|---|
| P0 | 契约 §5 | 缺支付结果查询接口 | 端上超时后无法确认是否支付成功，可能重复支付 | 补接口，返回 `orderStatus` / `paidAt`；写超时确认路径 |
| P0 | 契约 §5.2 | 幂等 PROCESSING 无正式 code | 前端拿到未定义 code 走通用错误，重复提交 | 定义 `IDEMPOTENCY_PROCESSING`（409，`retryAfterMs`） |
| P1 | 契约 §2.4 / 后端 §4.4 | 304 校时头不一致 | 长流程倒计时偏移 | 契约补 `X-Server-Time` |
| P1 | 契约 §5.1 / 后端 §2.3 | 取消策略双口径无优先级 | 跨过截止点罚金不一致 | 契约注明 `deadlineRule` 优先 |
| P1 | 契约 §4 | 错误码表缺 3 个已用 code | 前端兜底行为不一致 | 补表 |
| P1 | 契约 §5.4 | 退款换算口径缺 | 用户看到金额与实退不一致 | 写清 ROUND_HALF_UP 与尾差归属 |
| P2 | 契约 §5.3 / §5.6 | ETag 格式未定义 | 缓存失效判断不一致 | 写明 `W/"updatedAt-version"` |

## 契约条款（落地实现时以此为准）

| 字段 / 行为 | 参数位置 | 权威来源 | 谁校验 | 失败语义 | 超限降级 | Owner |
|---|---|---|---|---|---|---|
| `X-Display-Lang` / `X-Display-Tz` | header | 用户显式选择 | 服务端 | 400 `INVALID_PARAM` | 不降级 | 交易服务 |
| `X-Idempotency-Key` | header | 前端生成、全程复用 | 服务端幂等表 | 409 冲突 / 处理中 | 换 key 重试 | 前端 + 交易服务 |
| `X-Server-Time` | 响应头（含 304） | 服务端时钟 | 服务端 | — | — | 交易服务 |
| `deadlineRule` | 响应字段 | 策略版本 | 服务端计算 | 解析失败按最严格 | 告警 | 交易服务 |
| `refundDisplay` | 响应字段 | 汇率快照 | 服务端换算 | 汇率缺失阻断 | 不降级 | 交易服务 + 财务 |
| `pay-result` | 响应字段 | 订单状态 | 服务端 | 未支付提示处理中 | — | 交易服务 |

触发强制复审：接口字段、header 或传参方式变更；`fxMode` 变更；新增状态或写入方。

## 验收用例

| # | 输入 | 期望 |
|---|---|---|
| 1 | 详情请求带 `If-None-Match` 且未变更 | 304 + `X-Server-Time` 头 |
| 2 | 写请求超时后用同 key 查 `pay-result` | 返回真实支付状态，不重复支付 |
| 3 | 同 key 并发两次创建订单 | 一次成功，一次返回 `IDEMPOTENCY_PROCESSING` 或首次结果 |
| 4 | 取消策略同时有 `beforeHours` 与 `deadlineRule` | 按 `deadlineRule` 计算 |
| 5 | 退款展示金额换算 | `ROUND_HALF_UP`，与实退一致 |
| 6 | `lang=xx-XX` 无定稿 | `TERMS_LANG_UNAVAILABLE` |

## 证据与边界

- 事实来源：backend 目录两份文档 v1.1 / v1.0，skill 的 26 类清单与后端方案分项清单。
- 未复核项：业务源码、网关配置、数据库实例；servers 目录为空，未做代码级验证。
- 待核实项：QPS 假设、7~15 工作日、≤5s 不一致窗口、DCC/3DS、退款汇率规则。
- 建议性质：设计阶段结论；下文实现以**后端技术方案 v1.1**为权威，契约 v1.0 矛盾项以实现时的明确口径为准，并需在联调前同步契约文档。
