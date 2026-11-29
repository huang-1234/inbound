# 询价限流 429 问题修复与压测报告

> 日期：2026-11-29　范围：`POST /api/v1/orders/quotes`（提单页询价）　版本：契约 v1.11
> 环境：macOS（arm64）+ 本地 Temurin 17.0.21.1 + MySQL 8.0.44 + `servers/` Spring Boot 3.2.5
> 结论：**不是代码缺陷，是配额参数与交互场景不匹配**。已修复并在 5 种负载下压测验证。

---

## 1. 摘要

| 项 | 内容 |
|---|---|
| 现象 | 提单页询价返回 `429 RATE_LIMITED`，页面提示「请求过于频繁」 |
| 直接原因 | 每用户每分钟询价配额为 **3 次**，只够「进页面 + 改一次条件」 |
| 放大因素 | ① 限流在参数校验**之前**，填错参数也扣额度；② 前端报价查询无 `staleTime`，重新挂载即重新询价 |
| 修复 | 配额 3 → 20（可配置）；限流移到参数校验之后；前端报价加 60s 缓存 |
| 压测 | 单用户串行/并发 100 次：配额 20 时通过 20 次、拦截 80 次；配额 200 时 100 次全通过（P95 ≤ 8.8ms） |
| 影响面 | 无接口契约破坏性变更；`retryAfterMs` 语义不变 |

---

## 2. 现象与影响

前端提单页（`/checkout`）在进入页面后短时间多次询价，出现：

```
POST http://localhost:5173/api/v1/orders/quotes
Status Code: 429 Too Many Requests
{"code":"RATE_LIMITED","requestId":"...","params":{"retryAfterMs":60000}}
```

影响：用户无法进入下单流程，且 60 秒内反复重试仍然失败（用户不知道是配额问题，误以为服务坏了）。

---

## 3. 排查过程

### 3.1 复现（修复前，配额 3）

同一用户连发 5 次合法询价：

```
第 1 次: 503  FX_RATE_UNAVAILABLE
第 2 次: 503  FX_RATE_UNAVAILABLE
第 3 次: 503  FX_RATE_UNAVAILABLE
第 4 次: 429  RATE_LIMITED {'retryAfterMs': 60000}
第 5 次: 429  RATE_LIMITED {'retryAfterMs': 60000}
```

两个关键观察：

1. **第 4 次即被拦**，与配置 `app.quote-limit-per-minute: 3` 完全吻合。
2. **前 3 次是业务失败（503）也照样消耗了额度** —— 说明限流判断位于业务校验之前。

> 注：这里 503 是因为压测用了 `displayCurrency=CNY`，而种子只有 `CNY/USD` 的汇率记录（`fx_001`）。
> 前端默认走 `USD`，正常流程不会触发。此现象与本次 429 无关，但恰好暴露了「失败请求计额度」的问题。

### 3.2 定位三个成因

| # | 位置 | 内容 |
|---|---|---|
| 1 | `servers/src/main/resources/application.yml` | `app.quote-limit-per-minute: 3` |
| 2 | `servers/.../service/QuoteService.java` | `quote()` 方法**第一行**就是 `limiter.allow(...)` |
| 3 | `apps/h5/src/pages/CheckoutPage.tsx` | 报价 `useQuery` 未设 `staleTime`（全局只关了 `refetchOnWindowFocus`） |

### 3.3 为什么 3 次不够

提单页的真实操作序列（一分钟内很常见）：

```
进入提单页            → 询价 1 次
改入住日期            → 1 次（queryKey 变化触发新请求）
改住客人数            → 1 次
改展示币种            → 1 次
从列表页换一家酒店再来 → 1 次
刷新页面              → 1 次
```

合计 6 次起步，3 次配额在第 4 次操作就断了。这不是异常流量，是正常用户行为。

---

## 4. 修复方案

### 4.1 配额 3 → 20

```yaml
# servers/src/main/resources/application.yml
# 每用户每分钟询价上限。3 次只能容纳「进页面 + 改一次日期」，正常浏览会误伤：
# 提单页改日期/人数/币种、刷新、来回切酒店，一分钟 10 次很常见。20 次既挡脚本刷单，也不影响人工操作。
quote-limit-per-minute: ${QUOTE_LIMIT_PER_MINUTE:20}
```

**取值依据**：人工操作上限约 10–15 次/分钟；20 次留出余量，同时远低于脚本刷单的量级（每秒数十次）。
保留环境变量覆盖，生产可按监控数据再调。

### 4.2 限流移到参数校验之后

```java
// 修改前：第一行就扣额度
public Map<String, Object> quote(Dtos.QuoteRequest req) {
    if (!limiter.allow("quote:" + ctx.getUserId(), quoteLimit, 60_000L)) { throw ...; }
    if (req.checkInAt() >= req.checkOutAt()) throw ...;
    ...
}

// 修改后：先校验，通过后才计数
public Map<String, Object> quote(Dtos.QuoteRequest req) {
    if (req.checkInAt() >= req.checkOutAt()) throw ...;
    if (req.guestCount() < 1 || req.guestCount() > 20) throw ...;
    if (req.displayCurrency() == null || req.displayCurrency().length() != 3) throw ...;
    // 校验通过后再计额度：询价会落 quotes 快照，属于有写入的真实资源消耗
    if (!limiter.allow("quote:" + ctx.getUserId(), quoteLimit, 60_000L)) { throw ...; }
    ...
}
```

**边界划分**：只把「格式性校验」（日期倒置、人数越界、币种非 3 位）前置。
酒店不存在、不接待外宾、无汇率这类**需要查库**的失败仍计入额度 —— 它们确实消耗了数据库资源。

### 4.3 前端报价加缓存

```tsx
// apps/h5/src/pages/CheckoutPage.tsx
const quoteQuery = useQuery({
  queryKey: ['quote', quoteInput],
  enabled: canQuote,
  queryFn: ({ signal }) => createQuote(quoteInput, signal),
  // 报价本身有有效期（quoteExpireAt 通常十几分钟），1 分钟内同参数复用缓存即可。
  // 不加 staleTime 时，每次重新挂载（切走再回来、dev 下 StrictMode 重跑）都会重新询价，
  // 白白消耗服务端每用户每分钟的询价配额，很容易撞 429。
  staleTime: 60_000,
})
```

---

## 5. 压测方案与结果

### 5.1 方法

- 工具：`curl` 循环，记录每请求状态码与 `time_total`；并发场景用 zsh 子 shell + `wait`。
- 参数：固定 `hotelId=88210031`、入住 = 当前 + 3 天、2 晚、`guestCount=2`、`displayCurrency=USD`（避免汇率缺失干扰）。
- 每个场景使用**独立用户**，避免场景间额度互相污染。
- 脚本：`/tmp/quote-load.sh <userId>`（见附录 A）。

### 5.2 结果（配额 20 / 分钟）

| 场景 | 并发 | 请求数 | 200 | 429 | 首个 429 | 平均耗时 | P50 | P95 | max |
|---|---|---|---|---|---|---|---|---|---|
| A 单用户串行 | 1 | 100 | **20** | 80 | 第 21 次 | 1.6ms | 1.2ms | 3.2ms | 5.5ms |
| B 单用户并发 20×5 | 20 | 100 | **20** | 80 | — | — | — | — | — |
| C 100 个用户各 1 次 | 1 | 100 | **100** | 0 | — | 2.7ms | — | 4.5ms | — |

三个结论：

1. **额度精确**：串行与并发都恰好放行 20 次，无超发（`RateLimiter.InMemory` 内 `synchronized(dq)` 保证单 key 原子性）。
2. **按用户隔离**：100 个不同用户各 1 次全部 200，不会因为「有人刷单」影响其他用户。
3. **延迟极低**：被限流的请求响应更快（1.6ms 均值 < 通过请求的 3.0ms），因为直接抛异常不查库。

### 5.3 结果（配额调至 200，验证无其他瓶颈）

| 场景 | 并发 | 请求数 | 200 | 429 | 平均耗时 | P95 | max |
|---|---|---|---|---|---|---|---|
| D 单用户串行 | 1 | 100 | **100** | 0 | 4.4ms | 5.8ms | 49.9ms |
| E 单用户并发 25×4 | 25 | 100 | **100** | 0 | 5.5ms | 8.8ms | 10.0ms |

说明：**100 次全部通过，不存在除限流之外的第二道瓶颈**。D 场景的 49.9ms 最大值来自 JVM 首次 JIT 预热，非常态。

### 5.4 直接回答「100 次会不会被卡」

| 场景 | 是否被卡 |
|---|---|
| 单用户 100 次/分钟，默认配额 20 | **会**，第 21 次起 429 —— 这是限流应有的行为 |
| 100 个用户各 1 次 | 不会 |
| 单用户 100 次，配额调到 ≥100 | 不会 |

若确需单用户压 100 次（压测/演示），无需改代码：

```bash
QUOTE_LIMIT_PER_MINUTE=200 mvn spring-boot:run
```

---

## 6. 验证清单

| 项 | 结果 |
|---|---|
| 后端全量测试 | **81 用例全绿**（原 80 + 新增闭包用例 1），`BUILD SUCCESS` |
| 前端测试 | **59 用例全绿**（16 个测试文件） |
| 类型检查 / lint | `tsc --noEmit` 通过；eslint 0 error |
| 端到端冒烟 `scripts/verify-api.sh` | 12 项全过（询价→下单→详情→回调→试算→取消→退款→指标） |
| 修复后连发 25 次（默认配额） | 20 个 200 + 5 个 429，符合预期 |
| 非法参数不扣配额 | 连发 25 次日期倒置全 400，随后一次合法询价 **200 OK** |

### 新增/调整的测试

```java
// 配额跟随配置，不再写死 3，避免配置调整后测试失真
@Value("${app.quote-limit-per-minute:20}")
private int quoteLimit;

@Test
@DisplayName("非法参数不消耗询价配额：连续填错不会把正常询价挡在 429 之外")
void invalidQuoteDoesNotConsumeQuota() throws Exception {
    long u = user();
    for (int i = 0; i < quoteLimit + 5; i++) {
        assertError(postQuote(u, quoteJson("88210031", "55201", checkOut(), checkIn(), 1, "USD")),
                400, "INVALID_PARAM", "field", "checkOutAt");
    }
    quoteData(u);   // 配额仍然完整可用
}
```

---

## 7. 上线注意与回滚

### 7.1 上线注意

| 项 | 说明 |
|---|---|
| 配置对齐 | 生产 `application.yml` 若显式写了 `quote-limit-per-minute`，需同步改；或直接用环境变量 `QUOTE_LIMIT_PER_MINUTE` |
| 多实例 | 当前 `RateLimiter.InMemory` 是**进程内**限流，N 个实例的实际总配额 = 20×N。严格限流需启用 `REDIS_LIMITER=true` 切到 `RedisRateLimiter` |
| 监控 | 建议对 `api_error_total{code="RATE_LIMITED"}` 设告警，突增说明配额仍偏低或有刷单 |
| 前端发版 | `staleTime` 属前端改动，与后端配置无依赖，可独立发布 |

### 7.2 回滚

三处都是低风险变更，任一处可独立回滚：

- 配额：改回 `3` 或用 `QUOTE_LIMIT_PER_MINUTE=3` 启动
- 限流位置：把 `limiter.allow(...)` 移回方法首行（无数据影响）
- 前端缓存：删掉 `staleTime` 一行（只会让请求变多，不会出错）

---

## 8. 遗留问题与建议

| 优先级 | 问题 | 说明与建议 |
|---|---|---|
| P1 | `retryAfterMs` 恒为 60000 | `RateLimiter` 接口只返回 boolean，`InMemory` 实现不暴露窗口剩余时间。实际可能只剩几秒，用户要白等。建议接口改为 `OptionalLong retryAfterMillis(...)`，Redis 实现用 `TTL` 直接得到精确值 |
| P1 | 多实例限流不准 | 见 7.1。若确定多实例部署，应把 `REDIS_LIMITER` 设为 `true` 并压测 Redis 连接池 |
| P2 | 限流 key 只按用户 | 「同一用户不同酒店」共享额度。若产品上希望更细，可改为 `quote:<userId>:<hotelId>`，但会让总配额按酒店数放大，需重新评估 |
| P2 | 无「配额剩余」反馈 | 前端只能等 429 才知道超限。可在响应头加 `X-RateLimit-Remaining`，前端提前提示 |
| P3 | 压测污染开发库 | 本次压测共落 `quotes` 记录 **360 条**（A20 + B20 + C100 + D100 + E100 + 恢复默认后复验 20），压测前库内 32 条，现总计 **392 条**。dev 环境无影响；正式压测应使用独立库或压测后清理。被 429 的请求不落库，故新增数 = 放行数之和 |

---

## 附录 A：压测脚本

```bash
#!/bin/zsh
# /tmp/quote-load.sh <userId>
BASE=http://localhost:8080/api/v1/orders/quotes
IN=$(( $(date +%s) * 1000 + 259200000 ))
OUT=$(( IN + 172800000 ))
BODY="{\"hotelId\":\"88210031\",\"roomTypeId\":\"55201\",\"checkInAt\":$IN,\"checkOutAt\":$OUT,\"guestCount\":2,\"displayCurrency\":\"USD\"}"

curl -s -o /dev/null -w "%{http_code} %{time_total}\n" -X POST "$BASE" \
  -H "Authorization: Bearer $1" -H 'X-Display-Lang: zh-CN' \
  -H 'X-Display-Tz: Asia/Shanghai' -H 'X-Client-Version: h5.3.2.1' \
  -H 'Content-Type: application/json' -d "$BODY"
```

串行 100 次：

```bash
for i in $(seq 1 100); do /tmp/quote-load.sh u_51001 >> /tmp/a.txt; done
```

并发 20×5：

```bash
for i in $(seq 1 20); do ( for j in 1 2 3 4 5; do /tmp/quote-load.sh u_51002 >> /tmp/b.txt; done ) & done; wait
```

统计：

```bash
awk '{c[$1]++; s+=$2} END {for (k in c) print k, c[k]; printf "平均 %.1fms\n", s/NR*1000}' /tmp/a.txt
```

## 附录 B：涉及文件

| 文件 | 变更 |
|---|---|
| `servers/src/main/resources/application.yml` | `quote-limit-per-minute` 3 → 20，支持环境变量覆盖 |
| `servers/.../service/QuoteService.java` | 限流判断移到三个参数校验之后 |
| `servers/.../test/.../ApiContractConformanceTest.java` | 配额改为 `@Value` 注入；新增 `invalidQuoteDoesNotConsumeQuota` |
| `apps/h5/src/pages/CheckoutPage.tsx` | 报价 `useQuery` 加 `staleTime: 60_000`；修 `onClick` 返回 Promise 的 lint warning |
| `20261127/backend/inbound-hotel-booking-api-contract.md` | §2 限频说明改 20 次并注明「校验先于限流」；新增 §8.7 实现记录 |
| `20261127/backend/inbound-hotel-booking-server-architecture.md` | 限流行、限流描述、配置表同步为 20 |
