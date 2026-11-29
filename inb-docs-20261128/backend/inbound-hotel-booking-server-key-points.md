# 入境游酒店交易链路 · 服务端开发技术要点总结

> 沉淀目的：把本项目三天开发实战中「真正值得记住」的工程判断与踩坑经验提炼成一份索引，
> 供后续维护、复盘与同类项目复用。它不重复架构文档的细节，只回答一个核心问题：
> **为什么这么设计，以及哪些地方最容易出错。**
>
> 配套文档：`inbound-hotel-booking-server-architecture.md`（分层与数据流）、
> `inbound-hotel-booking-api-contract.md`（契约与变更历史）、`后端技术方案.md`（设计稿）。
>
> 更新日期：2026-11-29　对应契约版本：v2.1

---

## 一、一句话结论（先读这个）

本项目是一个「入境游酒店预订」交易链路服务，技术栈 Spring Boot 3.2.5 + Java 17 + Spring JDBC（无 ORM）+ MySQL 8 / H2(测试) + Flyway。它最大的特征不是用了什么框架，而是**在无 ORM、无 Redis、无 MQ 的极简依赖下，用手写 SQL + 状态机 + 幂等 + Outbox 把一致性做对**。整份总结围绕四个主轴展开：

1. **一致性 > 便利性**：幂等、乐观锁、事务边界、Outbox 是四条命脉，任何「顺手」的简化都可能在并发下资损。
2. **契约即事实**：对外字段、错误码、币种口径、`null` 语义都由契约文档锁定，代码与文档互相校验。
3. **数据口径必须写死**：金额用「分」、时间用「epoch 毫秒」、ID 对外用字符串，这些约定靠命名后缀（`Minor`/`At`）自解释，杜绝单位混用。
4. **把「看似无关」的坑提前堵死**：Flyway 版本号、checksum、DDL 方言交集、`TEXT` 容量、进程回收，这些不是业务逻辑，却反复成为上线前最后一公里的拦路虎。

---

## 二、架构与分层：依赖方向是铁律

### 2.1 六层结构，依赖只能单向向下

```
API 层（Filter + Controller + 全局异常）
   ↓
数据服务层（service：编排 / 查询 / 横切 / 后台任务）
   ↓
领域层（domain：POJO + 状态机 + 罚金引擎）   网关层（gateway：Supply/Fx/Inventory/Risk/...）
   ↓                                    ↓
              数据访问层（repository：全部 SQL 在此）
                        ↓
                    数据库层
```

三条硬规则（架构文档 §1.3）：

- **controller 不得直连 repository**，必须经 service。
- **service 之间不互相注入**；需要组合时由上层 controller 编排，避免循环依赖与隐式调用链。
- **领域对象是贫血模型**：`Model` 里的类只有字段 + getter/setter，业务规则一律放 `domain` 的状态机 / 罚金引擎，或 `service` 层。这是刻意为之——数据载体和规则引擎分离，规则才能被单测独立覆盖。

> 关键判断：**网关层是换桩的缝**。`gateway/Gateways.java` 里 7 个接口（供应/汇率/库存/风控/支付/退款/警务）当前全是内存桩或日志桩，`GatewayConfig` 用 `@Bean` 装配。换真实下游只改这一处，service 层无感知。

### 2.2 为什么不用 ORM

全部 39 个类、约 4800 行 Java，数据访问用 `JdbcTemplate` 手写 SQL，47 个公开方法都集中在 `TradeRepository` 一个类里。理由：

- **无隐式行为**：事务、N+1、懒加载在 ORM 里是黑盒，交易链路要的是「一次事务写七张表」这种精确控制。
- **SQL 即文档**：每张表的索引、唯一约束、CAS 的 `WHERE status=? AND version=?` 都能直接对 SQL 审计。
- **代价可接受**：只有 18 张表，字段映射用手写 `mapXxx(ResultSet)` 足够，省掉 ORM 的启动开销与坑。

---

## 三、一致性：四条命脉，缺一不可

这是本项目技术含量最高的部分，也是最不能省的部分。

### 3.1 幂等：三态机 + 粘滞失败

`IdempotencyService` 用一张 `idempotency_keys` 表实现「同一请求幂等」。关键不是「存没存过 key」，而是**三态机**：

```
INIT → PROCESSING → DONE
              ↓
            FAILED（粘滞，禁止自动重试）
```

三个要点：

1. **`PROCESSING` 不是错误**：返回 `IDEMPOTENCY_PROCESSING`（409），前端保持按钮禁用、按 key 查询结果，而不是换新 key 重试。
2. **`FAILED` 是粘滞的**：返回 `IDEMPOTENCY_PROCESSING_FAILED`，**必须换新 key** 才能重试。原因：首次请求可能已经完成了副作用（如扣了库存、发了 RPC），若允许同 key 重试，会重复执行。宁可让用户手动重来，也不赌「失败就是没副作用」。
3. **指纹 = key + 参数内容**：`hash = SHA-256(请求内容 + 盐)`。下单的盐是 `userId + lang + tz`，取消的盐是 `orderId(已解析成主键) + userId`。参数一变就是「换了个请求」，同 key 不同参数返回 `IDEMPOTENCY_CONFLICT`。

> 踩坑记录：取消幂等的盐用「解析后的主键」而非原始路径串，这样 `INB…` 订单号和 `6` 主键两种写法配同一个 key 会命中同一条记录，可互换重放（契约 §8.4）。

### 3.2 乐观锁：`status + version` 双条件 CAS

并发保护不靠悲观锁，靠 `UPDATE ... WHERE id=? AND status=? AND version=?`，影响行数 `== 0` 即冲突，抛 `ORDER_STATUS_CONFLICT`。要点：

- **version 每次 +1**，是 CAS 的乐观锁条件；`status` 是状态机的前置条件，两者合起来才安全——单靠 status 会在「同一状态内并发改」时漏判。
- **先 CAS 抢库、再改内存**：`OrderStateMachine.transition` 只改内存对象，标准用法是 `casOrderStatus` 成功后再对齐内存状态，顺序不能反（见 `OrderStateMachine` 注释）。

### 3.3 事务边界：显式 `TransactionTemplate`，RPC 在事务外

全项目 **0 处 `@Transactional`**，4 个事务边界全部用显式 `TransactionTemplate`。这不是洁癖，是为了三件事：

1. **事务只在写库时开**：下单「幂等检查 → 6 项校验 → 一次事务写 7 处」里的校验都在事务外，缩短锁持有时间。
2. **RPC 一律在事务外**：风控、支付准备、库存 hold 这些外部调用若在事务内，会长时间占用数据库连接和行锁，且事务回滚时外部副作用已发生、无法撤销。
3. **失败时能精确补偿**：如询价先 `inventory.hold` 占库存，落库失败时 `catch` 里 `inventory.release(holdToken)` 释放，避免一价多单。

> 关键判断：**事务边界 = 写库的最小范围**。凡是「先做外部动作、再落库」的，都要想清楚失败补偿路径。

### 3.4 Outbox：至少一次投递 + 下游幂等兜底

异步任务（支付后通知酒店确认、取消后通知警务）走 `outbox_events` 表：事务内写入待投递记录，`OutboxProcessor` 定时扫出来投递。核心约束：

- **事务内写、事务外投**：保证「业务落库」和「待投递」原子，不会出现「业务成功但事件丢了」。
- **至少一次语义**：投递可能重复，所以下游 handler 必须幂等（如 `markConfirmed` 只判 `status='PAID'`，重复调用无副作用）。
- **当前是单实例假设**：`findPendingOutbox` 没有 `FOR UPDATE SKIP LOCKED`，多实例会取到同一批。靠下游 CAS + 状态判等兜住重复（架构文档 §11.2 列为上多实例前必补项）。

---

## 四、契约与错误处理：把「应该」变成「必须」

### 4.1 统一响应信封 + 全局异常是唯一出口

所有响应走 `{code, requestId, data, params}`，所有异常走 `@RestControllerAdvice` 的 `GlobalExceptionHandler`。要点：

- **每种异常显式映射**，而不是一个 `Exception` 兜底：`BizException`（业务错误码）、`MethodArgumentNotValidException`（@Valid 校验）、`MissingRequestHeaderException`、`MissingServletRequestParameterException`、`MethodArgumentTypeMismatchException`、`HttpMessageNotReadableException` 各自处理。
- **错误码即契约**：每个错误码有 `HttpStatus + code + params` 三件套，`params` 里带字段名（`params.field=orderId`）让前端能定位到具体表单项。

### 4.2 两个「把异常伪装成另一种错」的经典坑

1. **路由不存在 ≠ 500**（契约 §8.5）：Spring Boot 3.2 起未匹配的请求落到静态资源链抛 `NoResourceFoundException`，若被 `Exception` 兜底捕获会变成 `500 INTERNAL_ERROR`，把「接口没注册」伪装成「服务挂了」。必须单独 `@ExceptionHandler(NoResourceFoundException)` 返回 `404 ROUTE_NOT_FOUND`，日志用 `warn` 不打堆栈。这件事的教训是：**兜底 `Exception` handler 只该接真正的未知异常，框架的「正常异常」要各自认领**，否则排障方向会被带偏。

2. **`{orderId}` 传成订单号报 400 而不是业务错误**：路径参数 `long` 接不住 20 位订单号，`MethodArgumentTypeMismatchException` 被转成 400。解法是路径参数改 `String` + 一个 `OrderRefResolver`：纯数字当主键、`INB` 前缀当订单号、都查不到 404、超长才 400。**解析只负责「定位」，鉴权仍走 `findOrderByIdAndUser`**，不会因多一个入口就绕过越权。

### 4.3 契约文档的 `null` 语义必须写死

- `paidAt=null` 表示「未支付」，`refund=null` 表示「无退款」，因此 Jackson 配置 `default-property-inclusion: always`，**null 必须原样下发**，不能裁掉——否则前端无法区分「字段没返回」和「字段为空」。
- 展示位字段（`star`/`score`/`imageUrl`）为 `null` 时前端「不渲染该区块」，**禁止补 0、补假文案**。这是数据质量底线，宁可缺位也不造假（酒店列表 13 家里北京的 `star` 就是 NULL，卡片不显示星级）。

---

## 五、数据口径：靠约定与命名自解释

这一块最容易在协作中翻车，本项目用三层手段锁死：

### 5.1 四类「单位约定」，写进 `Model` 类注释

| 类别 | 约定 | 命名后缀 |
|---|---|---|
| 金额 | `long` 存「分」（最小货币单位） | `Minor`（`nightlyMinor`、`refundCnyMinor`） |
| 时间 | `long` 存 epoch 毫秒 | `At`（`checkInAt`、`createdAt`、`lockedAt`） |
| 币种 | ISO-4217 三位（v2.0 后恒为 CNY） | `Currency` |
| 对外 ID | 一律字符串 | — |

**反面教材（本项目的真实教训）**：汇率方向是「1 quote = rate CNY」，所以 CNY 换展示币种是**除法**。这个方向曾经在注释里反复强调，因为一旦写反，金额就全错且难察觉。v2.0 单币种改造后这个隐患整体移除了，但「口径靠命名 + 注释自解释」的做法保留了下来。

### 5.2 金额「分」而不是「元」

不用 `double`/`BigDecimal` 存元，用 `long` 存分。浮点误差在财务场景是资损级事故。舍入规则也明确：`HALF_UP`，且**舍入顺序不能互换**（退款「先折罚金再减」和「先减再折」会差 1 分，单币种化之前有专门测试锁这个行为）。

### 5.3 证件号三态，绝不能混

`Guest` 的证件号有三个形态，写混就是数据事故：

- `docNo` 明文：**只存在于内存加密瞬间**，不落库、不出日志。
- `docNoHash`：用于唯一约束查重（同一证件不能重复下单）。
- `docNoMask`：展示用脱敏（`E12****78`）。

`DocCipher` 用 AES-GCM 加密，写入数据库的只有密文 + hash + mask。这是隐私合规的红线，不是可选项。

---

## 六、数据库与迁移：Flyway 是重灾区

本项目的 Flyway 踩坑密度最高，单独成章。

### 6.1 版本号规划：种子占用高位段

```
V1__init_schema.sql        # 建表
V2__hotel_list_columns.sql # 加列
V906__drop_fx.sql          # 单币种 DROP
V900__dev_fixture.sql      # ── 以下 V900+ 保留给「本地种子」──
V901/V903 酒店种子
V902/V904/V905 筛选框种子
```

**约定**：`V900` 及以上版本号保留给本地种子数据，生产迁移用 `V2–V899`。种子只在 `FLYWAY_LOCATIONS` 含 `classpath:db/seed` 时执行（test/dev 有，生产没有）。

### 6.2 三个必须记住的坑

1. **版本号倒挂 → `out-of-order: true`**：因为种子占了 V900+，后面新增的 DDL（V2、V906）版本号反而**低于**已应用的种子版本。不开 `out-of-order`，存量库启动会报 `Detected resolved migration not applied`。这是编号分段方案（高位给种子）的必然代价。

2. **改已执行的迁移 → checksum mismatch**：Flyway 对每个迁移算 CRC32 校验和，改一个已执行的 SQL 文件会导致校验失败、服务起不来。本项目踩了两次（改 V901 坐标、改 V901/V903 删币种列），处理方式有两种：
   - **规范做法**：跑 Flyway 的 `repair()`（本项目离线取不到插件，没走通）。
   - **手工做法（本项目用的）**：复算 checksum 写回 `flyway_schema_history`。算法是「逐行 `CRC32.update(line bytes)`，`readLine` 已剥离换行、**不补 `\n`**，BOM 用 `utf-8-sig` 跳过」，先用未改动的迁移文件验证算法命中，再算新值写回。
   - **根本原则**：**已执行的迁移文件不要改**。要改就新开一个迁移版本。

3. **DDL 必须是 MySQL 8 与 H2 的方言交集**：测试用 H2（MySQL mode）跑同一套迁移，任何 MySQL 专有语法（如 `CREATE INDEX IF NOT EXISTS`、`ENGINE=InnoDB`）在 H2 下会炸。**写入规则：DDL 不加 `IF NOT EXISTS`、不用 MySQL 专有语法、列类型选两边都支持的**。`TEXT` 在两边都有，但容量（64KB）是另一个坑（见下）。

### 6.3 `TEXT` 容量：供应侧透传数据轻松超限

酒店详情页的 JSON 载荷列最初用 `TEXT`，结果种子单条 `image_pop_json` 实测 **329,860 字节（约 322KB）**，远超 `TEXT` 的 64KB 上限，`INSERT` 直接 `Data too long`。教训：

- **透传类 JSON 载荷列用 `MEDIUMTEXT`（16MB）**，别默认 `TEXT`。凡是「原样下发供应侧数据、结构随上游迭代」的字段，单块很容易超 64KB。
- H2 2.x 在 MySQL 兼容模式下支持 `MEDIUMTEXT`（映射 CLOB），不破坏「方言交集」约定。
- 修复时若迁移已执行（`success=0`），清掉 history 里对应版本 + DROP 表，让改好列类型的迁移重跑，比补一个「改列类型」的新迁移干净。

---

## 七、接口设计：几个「反直觉但正确」的判断

### 7.1 排序与分页：offset 而不是 keyset

酒店列表支持价格/评分多排序，**不能用 keyset 游标**（keyset 游标在「可变排序」下难维护），用 `offset + 服务端给 nextOffset`。关键约束：

- **`nextOffset` 由服务端给出**（下一页起点，无下一页时 `null`）。前端**禁止**按「已加载条数」自行推算——末页不满时会重复拉取或漏数据。
- **`totalCount` 与 facet 计数按全量命中算**，不随分页变化；只有 `items` 是当前页。

订单列表（`/orders`）则用 keyset 分页（`id` 倒序 + base64 游标）——因为它只有「按时间倒序」一种排序，keyset 在深分页下比 offset 稳定。**分页策略要按「排序是否可变」来选，不是一刀切。**

### 7.2 筛选框：文案与阈值同源，前端不自造区间

酒店筛选的价格/评分档位，前端只传 `option_code`（如 `PRICE_500_1000`、`SCORE_GE95`），**阈值存在 `hotel_filter_options` 表里由服务端查**。这样「文案改了阈值没改」的漂移不可能发生。facet 计数的口径是「应用了其他维度、但不含本维度时还能命中多少」，即用户点下去会看到几家，而不是全量静态分布。

### 7.3 限流：校验先于计数，配额贴合真实操作

询价限流最初 3 次/分钟，正常用户「进页面 + 改日期 + 改人数 + 刷新」就撞 429。修复的两条原则：

1. **参数校验放在限流之前**——日期倒置、人数越界这类明显非法请求不该消耗配额，否则用户填错几次就把自己锁在 429 外。
2. **配额要贴合真实操作量级**——3 次是拍脑袋，实测人工操作约 10–15 次/分钟，20 次既够用又挡脚本刷单。

### 7.4 Swagger 的 `example` 会变成输入框默认值

`@Parameter(example = "PAID")` 会被 springdoc 写进 `/v3/api-docs`，Swagger UI 直接把 example 预填进输入框。而 `PAID` 恰恰是秒级瞬态（支付后 0.7s 就被推进到 `CONFIRMED`），用户一点就空列表。**给参数写 example 前先想：这个值会不会误导使用者点出空结果。**

---

## 八、状态机：终态不可逆，瞬态要隐藏

### 8.1 订单状态机的几个「窄」边界

主链：`CREATED → PENDING_PAY → PAID → CONFIRMED → CANCELLING → CANCELLED`

- **`PENDING_PAY` 不能主动取消**：`canTransitionTo(CANCELLING)` 对它返回 false，只能等 15 分钟超时关单（`OrderTimeoutTask` 每 60s 扫）。「取消只对已支付订单有效」这个直觉比代码真实边界还宽——`CREATED` 也不能取消。
- **`PAID` 是秒级瞬态**：`OutboxProcessor` 每 1s 扫一次，`PAY_SUCCEEDED` 后 0.7s 就推进到 `CONFIRMED`。所以列表页「已支付」要按 `CONFIRMED` 查，`PAID` 不适合做前端可见的 tab。
- **终态不可逆**：`CANCELLED`/`CLOSED` 不能再迁往任何状态。

### 8.2 订单状态与退款状态是两套独立状态机

`OrderStatus` 和 `RefundStatus` 各自独立迁移，不能混用。退款有一条回边 `FAILED → PROCESSING`（人工介入后重试），而订单状态机没有回边。这种「两套机器、各自终态」的设计，是为了让「订单取消中」和「退款重试中」可以并行演进而不互相阻塞。

---

## 九、可观测性：日志点位与指标的边界

### 9.1 日志要「点位化」，不是「到处打」

架构文档 §9.1 列了 12 个日志点位（级别/位置/内容/用途），原则是：**关键业务动作（下单、支付、取消、退款失败）必打，纯查询不打**。`refund 3 次失败`这类需要人工介入的，用 `log.error` 显式标记，否则告警系统接不到。

### 9.2 已知缺口（当前未做，是债）

- **MDC 0 处**：`X-Trace-Id` 只回写响应头、不进日志，排障时串不起一条请求的日志。这是 P1 缺口。
- **`body.requestId` 与响应头 `X-Trace-Id` 是两个独立随机串**（实测 `req_b38f…` vs `req_7d0…`），客服拿 requestId 在日志里搜不到 trace。P2。
- **`retryAfterMs` 恒为 60000**：`RateLimiter` 接口只返回 boolean，`InMemory` 实现不暴露窗口剩余时间，实际可能只剩 2 秒，用户白等。P1。

> 这三条的核心教训：**可观测性不是「打了日志」就完事，要能在排障时真正串起来**。traceId 只回写不落日志，等于没做。

---

## 十、进程与环境的「非业务」坑

这些不属于业务逻辑，但反复成为最后一公里的拦路虎。

1. **后台进程随会话回收**：本环境里 `spring-boot:run`、`mysqld` 用 `nohup &` 启动会被 SIGTERM 回收（exit 143），日志里甚至没有 shutdown 记录就消失。表现就是前端 `ECONNREFUSED`。**排障第一步永远是 `lsof -nP -iTCP:8080 -sTCP:LISTEN` 确认进程在不在**，而不是怀疑代码。长期运行要在自己终端或 IJ 里起。

2. **macOS 上 JDK 路径要指到 `Contents/Home`**：`JAVA_HOME=~/.workbuddy/toolchain/jdk21/Contents/Home`，只指到 `jdk21` 会让 mvn 找不到 java。

3. **MySQL 无开机自启**：重启电脑后要先 `~/opt/mysql/start.sh`，否则后端 Hikari 连接失败被统一转成 500，看起来像服务坏了实则是数据库没起。

4. **IJ 误跑测试类**：日志里看到 `JUnitStarter`、`H2 context_test`、退出码 0，说明点的是测试类不是 `InboundTradeApplication` 主类。启动入口要对。

5. **IJ 用默认 Maven Central 连不上**：报 `swagger 包不存在` 的根因是 IJ 用默认中央仓库（`Remote host terminated the handshake`），只下主 jar 无传递依赖。解法是 `cp ~/.workbuddy/toolchain/settings.xml ~/.m2/settings.xml`（腾讯镜像）后 Reload Maven。

---

## 十一、测试策略：契约测试是主防线

### 11.1 分层（架构文档 §10.3）

- **契约自测**（`ApiContractConformanceTest`）：对每个接口做字段级断言 + 反例（缺字段、越界、非法值），是「响应是否符合契约」的主防线。
- **分支补齐**（`UncoveredBranchTest`）：专门补 5 个正常路径覆盖不到的分支（并发幂等、过期报价、越权等）。
- **单测**：领域规则（罚金引擎、状态机）独立测，不依赖 Spring 上下文。
- **观测测试**：`@AutoConfigureObservability` + RANDOM_PORT，验证 actuator/prometheus 端点。

### 11.2 测试要「跟随配置」，不要写死常量

限流测试的循环次数原来写死 `for (int i=0; i<3; i++)`，配额改成 20 后测试失真。改法是注入 `@Value("${app.quote-limit-per-minute}")`，测试跟随配置走。**凡是断言了「可配置常量」的测试，都要读配置而不是写死。**

### 11.3 并发测试的 Latch 陷阱

`CountDownLatch` 不可复位，`@AfterEach` 里无条件 `release.countDown()` 会让后续用例里「首单卡在风控」的前提失效，导致并发幂等用例随机失败。正确做法是 `@BeforeEach` 重建 latch（字段 `volatile` 非 final）。**并发测试的同步原语状态要纳入用例隔离。**

---

## 十二、单币种改造（v2.0）：一次「壮士断腕」的复盘

这个案例值得单独记，因为它示范了「发现设计冗余后如何干净地移除」。

- **触发**：提单页 `displayCurrency=CNY` 询价 503，根因是 `fx_rates` 只存「CNY→外币」，查「CNY→CNY」永远为空。
- **决策**：不是打补丁（加一条 CNY/CNY 记录、或「本币短路」），而是判断「本服务本就不该管汇率」——换汇是上游报价系统和支付网关的职责。于是**整体移除**：删 `FxGateway`/`Model.FxRate`/`Money.exchange`/`FX_RATE_UNAVAILABLE`，DTO 删 `displayCurrency`，数据库 `V906` DROP `fx_rates` 表和 15 个多币种列，前端删币种输入框和 display 展示块。
- **两个工程判断**：
  1. **DROP 放 V906 而不是 V3**：Flyway 按版本号执行，种子（V900+）还在 INSERT 旧表旧列，先 DROP 会让新库建库失败。906 > 904 保证「先插入、后删除」。
  2. **删字段要「前后端 + 测试」三线同删**：后端删了但前端还在读（或反过来），编译过不了时最差的应对是「把类型改成可选糊过去」——契约 §8.11 明确记录了这个坑，最终补干净。
- **教训**：**设计冗余要在它还小的时候就识别并砍掉**，拖到字段渗透到 DTO、Model、SQL、前端、测试五层时，移除成本是指数级的。单币种化晚做一天，就多几十处引用。

---

## 附录：快速自查清单

上线 / 交接前，按这份清单过一遍：

- [ ] 金额全部用「分」，时间全部用「epoch 毫秒」，对外 ID 全部是字符串
- [ ] 幂等走三态机，`FAILED` 粘滞、`PROCESSING` 不自动重试
- [ ] 所有状态迁移带 `status + version` CAS，冲突返回 `ORDER_STATUS_CONFLICT`
- [ ] RPC 在事务外，事务只包最小写库范围，失败有补偿路径
- [ ] Outbox 事务内写、事务外投，下游 handler 幂等
- [ ] 兜底 `Exception` handler 之前，`NoResourceFoundException` 等框架异常已单独认领（404 不落 500）
- [ ] 已执行的 Flyway 迁移没改过；新 DDL 是 MySQL/H2 方言交集；JSON 载荷列用 `MEDIUMTEXT`
- [ ] 参数校验在限流之前，配额贴合真实操作量级
- [ ] 排序/分页策略按「排序是否可变」选对（offset vs keyset），`nextOffset` 由服务端给
- [ ] 筛选项文案与阈值同源，前端只传 `option_code`
- [ ] `null` 语义明确（未支付 / 无退款 / 展示位缺失不渲染），Jackson 配置 `always` 不裁 null
- [ ] 证件号只有密文 + hash + mask 落库，明文不落库不出日志
- [ ] 测试断言可配置常量时读配置、不写死；并发测试的 Latch 纳入用例隔离
- [ ] traceId 进了日志（当前是债，未做则列入排期）
