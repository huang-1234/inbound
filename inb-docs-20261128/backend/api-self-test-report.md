# 服务端接口自测报告

> 日期：2026-11-27（v1.10 更新 2026-11-29）　范围：`servers/` 全部 10 个对外接口 + 1 个内部接口　运行方式：`H2 内存库 + MockMvc`，不依赖真实 MySQL / Redis / MQ
> 命令：`mvn -f servers/pom.xml clean test`　结果：**80 个用例全部通过（Failures 0 / Errors 0）**（v1.2 契约自测 61 + v1.3 分支补齐 5 + 观测 2 + v1.7 订单列表 1 + v1.8 订单号路径 1 + v1.9 路由 404 1 + v1.10 酒店列表 9）

## 一、覆盖范围

| # | 接口 | 字段级断言 | 反例/分支 |
|---|---|---|---|
| 1 | `POST /api/v1/orders/quotes` | quoteId、quoteExpireAt、hotel 8 字段、amounts（total/display/items）、cancelPolicy（含 rules）、terms、holdToken、holdExpireAt、serverTime | 6 个必填字段缺失/为空、checkIn≥checkOut、guestCount 0/21、币种非 3 位、酒店不存在、不接待外宾、无汇率、限流第 4 次 |
| 2 | `POST /api/v1/orders` | orderId/orderNo/orderStatus/payParams/total/display/createdAt/serverTime | quoteId 缺失、他人报价、报价超时、供给涨价（`PRICE_CHANGED`）、币种不一致、guests 空、人数不符、7 个入住人字段逐个非法、条款缺失/过期、幂等缺 key/冲突/重放/在途/已失败、同报价二次下单 |
| 3 | `GET /api/v1/orders/{orderId}` | 16 个顶层字段 + hotel/stay/guests/amounts/cancelPolicy/timeline/serviceLanguage/termsSnapshot 子字段 | 304 与 `X-Server-Time`、ETag 格式、`X-Trace-Id` 回写、404、403、orderId 非数字（字符串入参 → 404） |
| 4 | `GET /api/v1/orders/{orderId}/pay-result` | orderId/orderStatus/paidAt/serverTime | 未支付 `paidAt=null`、支付后 `PAID`+时间戳、404、403、非法 id |
| 5 | `GET /api/v1/orders/{orderId}/cancel-preview` | 12 个字段（含 penalty/refundCny/refundDisplay 汇率三件套） | 403；已过免费取消截止仍 200（`isFreeCancel=false` + 罚金） |
| 6 | `POST /api/v1/orders/{orderId}/cancel` | 12 个字段（严格对齐契约 §5.5） | 非法原因、缺 expectedPenalty、罚金变化中断、同 key 重放、换 key 重复提交、403 |
| 7 | `GET /api/v1/refunds/{refundId}` | 11 个字段 + events 元素字段 | ETag/304、403、404 |
| 8 | `GET /api/v1/terms` | scene/lang/version/effectiveAt/approvedBy/sections(含 content)/serverTime | 语言无定稿、scene 无定稿、缺 lang、scene 默认值 |
| 9 | `POST /api/v1/internal/payments/callback` | 固定 `{"code":"OK"}` | 金额不符、验签失败、订单不存在、5 个必填字段逐个缺失、畸形 body、重复回调 |
| 10 | `GET /api/v1/orders` | 顶层 4 字段 + 订单摘要 21 字段 | 游标分页、状态过滤、跨用户隔离、空列表、limit 0/101/非数字、cursor 非法、status 非法 |
| — | `{orderId}` 字符串入参（v1.8） | 4 个端点的 id 路径与订单号路径返回同一份数据、同一 ETag | 小写订单号等价、`INB…` 与主键幂等重放同一记录、他人订单号 403、`abc` / 20 位数字段 / 不存在订单号一律 404、超 64 字符 400 |
| 11 | `GET /api/v1/hotels` | items 全字段（价格/税/总价、星级、评分、评价数、图片、位置、商圈）+ filters 四组与 facet 计数 + appliedFilters | 多选商圈（重复/逗号）、星级过滤、价格/评分 option_code 区间、两种排序、无评分排最后、关键字三来源、`star=9`/`price`/`score`/`sort` 非法值 400、倒置日期 400、路由 404 |
| — | 公共边界 | 统一响应包（无 `message`/`msg`） | 401（无 token / Bearer 非数字）、400（缺 header、非法语言/时区、版本过低）、413（body 64KB / header 8KB）、414（URL 2KB）、429 |

既有 8 个接口的 **80 个响应字段名全部在测试里被显式断言**（脚本核对无遗漏）；新增 `GET /orders` 的 **25 个响应字段名**（含顶层 4 个）也全部在 `orderListFieldsAndPagination` 里显式断言。

## 二、自测发现并修复的缺陷

| 级别 | 问题 | 影响 | 修复 |
|---|---|---|---|
| P0 | 同一 `quoteId` 换一个幂等键可以再下一单 | 一价多单、重复占房、可能重复支付 | 下单成功即释放预占，二次下单返回 `ROOM_UNAVAILABLE` |
| P0 | `paidAt: null` / `refund: null` 被 Jackson `non_null` 裁掉 | 契约用 null 表达「未支付 / 无退款」，前端拿到的是字段缺失 | 全局改为 `always`，null 原样下发 |
| P1 | 金额对象 `total` / `refundCny` 多出契约外字段 `lockedAt: 0` | 字段集与契约不符，前端可能误读为「有汇率快照」 | `MoneyAmount.lockedAt` 改 `Long` + `@JsonInclude(NON_NULL)`，仅 display 金额下发汇率三件套 |
| P1 | 明细与条款的 SQL 别名在 H2 下被折叠成小写（`itemtype` / `sectioncode`） | 换数据库/方言即字段名错乱，前端取不到值 | 三处查询改 `RowMapper` 手工装配字段名 |
| P1 | 执行取消的响应混入试算专属字段、且缺契约字段 | 与 §5.5 字段集不一致 | 按 §5.5 重建响应 |
| P1 | `guests[0].givenName` 被 Bean Validation 先拦，返回 `INVALID_PARAM` | 与契约要求的 `GUEST_DOC_INVALID + guestIndex/reasonCode` 不一致 | 入住人字段改由领域层统一校验 |
| P1 | `GET /terms` 缺 `lang`、`orderId=abc` 落成 500 | 契约要求 400 + `params.field`（v1.8 起 `orderId` 改字符串入参，`abc` 返回 404；该 handler 现主要兜 `refundId` 等数值路径参数） | 补 `MissingServletRequestParameterException` / `MethodArgumentTypeMismatchException` 处理 |
| P2 | 支付回调缺字段未前置校验，可能抛 NPE 变 500 | 网关重试放大 | 回调入口逐字段校验 |

## 三、原未覆盖分支的补齐（v1.3）

新增 `UncoveredBranchTest`（5 个用例，独立 H2 库，避免改库造数污染契约自测环境），把此前只能靠代码路径推断的分支全部跑成真实断言：

| 项 | 造数/注入方式 | 断言要点 |
|---|---|---|
| `PRICE_CHANGED` | 询价后把 `hotels.nightly_minor` +10000 | 下单 400 + `params.newAmount` = 新价重算值（143656）；不落任何订单；同 key 重放返回 `IDEMPOTENCY_PROCESSING_FAILED`；价格恢复后同一报价可正常下单 |
| `QUOTE_EXPIRED`（超时） | 把 `quotes.expire_at` 改为已过去时间 | 400 `QUOTE_EXPIRED`，换 key 也不能复活同一快照，订单数始终为 0 |
| `IDEMPOTENCY_PROCESSING` | 测试专用风控网关加闸门，让首单阻塞在 RPC | 第二个同 key 请求 409 `IDEMPOTENCY_PROCESSING`（且不是 `PROCESSING_FAILED`）；首单放行后 200，同 key 重放返回同一 `orderId`，全程只落 1 单 |
| `refundUnavailable=true` 降级 | `ALTER TABLE refunds RENAME` 模拟退款子查询持续报错 | 详情仍 200：`refund=null` + `refundUnavailable=true`，而 `orderStatus`/`amounts`/`timeline`/`guests` 全部照常；恢复表名后退款区块自动回来 |
| 已过免费取消截止 | 把订单 `check_in_at` 挪到昨天（截止 = 入住日 18:00 酒店当地） | 试算仍 200，`isFreeCancel=false`、`penalty=FIXED 56800`、`refundCny=66656`；执行取消按 56800 罚金通过，退款额与试算一致 |

`CANCEL_DEADLINE_PASSED` 不再作为「未覆盖」——它本身是契约矛盾（试算既要返回 200 完整金额，又要返回 400 错误码），已在契约 v1.3 §8.2 收敛移除，服务端不再产出该码。

## 四、仍未覆盖的部分（如实标注）

| 项 | 原因 |
|---|---|
| 真实支付/退款/公安网关 | 仍为 Dev stub，验签与状态机逻辑已真实 |
| 生产库方言差异 | 已在真实 MySQL 8.0.44 上跑过完整链路并修掉 `CREATE INDEX IF NOT EXISTS` 兼容问题（见 `local-environment-setup-and-startup.md`）；仍未覆盖 MySQL 主从/事务隔离下的并发场景 |
| Grafana 看板 / 告警规则 | 指标已通过 `/actuator/prometheus` 暴露（方案 §10.1），可视化与告警属部署侧，未做 |

## 五、复现命令

```bash
JAVA_HOME=<jdk17+> mvn -f servers/pom.xml clean test
# 只跑接口契约自测 / 只跑分支补齐
mvn -f servers/pom.xml test -Dtest=ApiContractConformanceTest
mvn -f servers/pom.xml test -Dtest=UncoveredBranchTest
# 真机冒烟（需服务已启动）：主键链路 / 订单号链路
bash scripts/verify-api.sh
bash scripts/verify-order-ref.sh
```
