# 服务端开发要点手册 · 一致性方案对比 · Java 初学者学习路线

> 面向：刚接触 Java 后端、正在读 `servers/` 这个 Spring Boot 服务的人。
>
> 这份文档回答三个问题：
> 1. 一个交易类服务端，哪些技术点最容易出错，标准应该怎么定；
> 2. 「手写 SQL + 状态机 + 幂等 + Outbox」和「ORM + Redis + MQ」在一致性上到底差在哪，谁更合理；
> 3. 作为 Java 后端初学者，先学哪一套、在这个仓库里怎么练。
>
> 不重复已有文档的细节：逐条踩坑看 `inbound-hotel-booking-server-key-points.md`，分层与数据流看
> `inbound-hotel-booking-server-architecture.md`，技术选型看 `../java-backend-stack-reference.md`。
>
> 代码基线：主代码约 4800 行 Java、20 张表、0 个 `@Transactional`、4 个显式事务边界、1 个 Repository 收口全部 SQL（591 行 / 51 个公开方法）。

## 一、三句话结论

**技术要点**：交易服务端的难点不是"功能写完"，而是"并发、重试、超时、部分失败"这四种情况下仍然正确。本项目的解法是把正确性钉在数据库里——唯一约束防重、`status + version` 做 CAS、本地事务划边界、Outbox 保证事件不丢。缓存、消息、分布式锁都只是性能手段，不能当正确性兜底。

**两套做法的区别**：它们不在同一个层次上。

- 「手写 SQL + 状态机 + 幂等 + Outbox」是一组**正确性机制**，每一条都对应一个具体的失效场景：重复请求、并发改状态、提交后崩溃、消息丢失。
- 「ORM + Redis + MQ」是一组**工具**，本身不提供一致性：ORM 提供开发效率，Redis 提供低延迟，MQ 提供解耦和削峰。一致性仍然要靠上面那组机制，只是换了实现载体。

所以正确的问法不是"哪个更一致"，而是"**我把一致性建在数据库的约束上，还是建在我对组件的正确用法上**"。前者写错了会插入失败、更新 0 行；后者写错了要等线上资损才发现。

**初学者路线**：先学第一套，并且就用这个仓库学。它把每一条约束都摆在 SQL 里，你能看见；ORM/Redis/MQ 会把这些藏进框架和中间件，出问题时既看不到现象，也找不到原因。等你能手写出一套正确的幂等 + CAS + Outbox，再去用 ORM/Redis/MQ，才知道它们各自省掉了什么、又在哪里埋了坑。

## 二、服务端技术要点：按"翻车概率"排序

下面不是按分层排，是按"最容易错、错了最贵"排。每条给：原则 → 本项目落点 → 反模式。

### 2.1 先把口径定死，再写第一行代码

所有难查的 bug 里，单位错、null 语义错、时区错占比最高，而且编译器完全帮不上忙。

- **金额**：`long` 存最小货币单位（分），命名带 `Minor` 后缀，如 `nightlyMinor`、`refundCnyMinor`。禁止 `double`，也尽量不要用 `BigDecimal` 存"元"到处传。
- **时间**：`long` 存 epoch 毫秒，命名带 `At` 后缀，如 `checkInAt`、`paidAt`、`updatedAt`。不做"字符串日期 + 本地时区"的隐式转换。
- **对外 ID**：一律字符串。`long` 主键只用于内部，订单号 `INB...` 与主键在入口层由 `OrderRefResolver` 统一解析。
- **null 语义**：`paidAt=null` 表示未支付、`refund=null` 表示无退款，所以 Jackson 配 `default-property-inclusion: always`，**null 必须原样下发**。前端要能区分"字段没返回"和"字段为空"。
- **展示字段缺失**：`star`/`score`/`imageUrl` 为 null 时前端不渲染该区块，**禁止补 0、补假文案**。

反模式：金额用 `double`；时间用 `LocalDateTime` 存"无时区"值再按服务器时区解释；为了"字段整洁"把 null 裁掉。

### 2.2 数据模型先想约束，再想字段

表结构的第一价值不是"能存下数据"，而是"存不下错数据"。

- **唯一约束是最后一道防线**：`orders.order_no`、`payments.pay_no`、`refunds.refund_no`，以及 `idempotency_keys` 的 `UNIQUE(scope, user_id, idempotency_key)`、`order_guests` 的 `UNIQUE(order_id, doc_type, doc_no_hash)`。即使应用层判重漏了，数据库也会拒绝。
- **状态字段必须配 `version`**：`orders`、`refunds` 都有 `version INT NOT NULL DEFAULT 0`，它不是给 ORM 用的，是 CAS 的条件。
- **写路径要留痕**：`order_events`、`refund_events` 记录每次状态迁移（谁、什么时候、什么事件），排障时不用猜。
- **待办事项要落表**：`outbox_events` 就是"待投递消息"的持久化队列，`status/attempts` 支撑重试与死信。
- **快照要独立成表**：`order_snapshots` 冻结下单时的政策与条款版本，避免上游改价改规则后历史订单无法解释。

反模式：靠"代码里会判重"代替唯一索引；状态字段用 `VARCHAR` 随手拼字符串；把待发消息只放在内存队列里。

### 2.3 写路径必须有一条显式状态机

- 状态枚举是**唯一真相来源**，合法迁移写在枚举里（`OrderStatus.canTransitionTo`），而不是散落在各个 service 的 `if` 里。
- 状态机只做两件事：判断"图上的可达性"、判断"前置状态是不是我以为的那个"；它**不写库**。
- **终态不可逆**：`CANCELLED`、`CLOSED` 不再允许任何迁移，`default -> false` 兜住所有未列出的组合。
- **区分语义相近的终态**：未支付超时是 `CLOSED`，已支付后取消是 `CANCELLED`。合成一个状态会污染取消率等统计口径。
- **瞬态要说明**：`PAID` 是秒级中间态（outbox 每秒推进到 `CONFIRMED`），按 `status=PAID` 查列表基本查不到，前端"已支付"应该用 `CONFIRMED`。
- **两套状态机不要合并**：订单状态与退款状态各自独立（`OrderStatus` / `RefundStatus`），退款失败不等于订单失败，订单取消也不等于退款成功。

反模式：`order.setStatus("PAID")` 直接赋值；状态迁移没有白名单；用同一个 `status` 字段同时表达订单和退款。

### 2.4 并发控制靠 CAS，不靠锁

- 标准写法是双条件更新：`UPDATE orders SET status=?, version=version+1, updated_at=? WHERE id=? AND status=? AND version=?`。影响行数为 0 就是冲突，抛 `ORDER_STATUS_CONFLICT`。
- **两个条件缺一不可**：`status` 是状态机前置条件，`version` 防"同一状态下并发改"。只带 `status` 会在同状态内并发时漏判。
- **顺序不能反**：先 CAS 抢库，成功后再改内存对象（`OrderStateMachine.transition`）。先改内存再抢库，CAS 一失败内存对象就和库不一致，后续同事务的写会基于错误 version。
- **不要用 `SELECT ... FOR UPDATE` 做长事务**：能一条 `UPDATE ... WHERE` 解决就不要先读后写。
- **分布式锁不能替代 CAS**：锁会过期、会因 GC/网络停顿失效、主从切换可能双持有，而且保护不了不经过锁的写路径（运维改库、定时任务、其他服务）。锁只适合减少冲突，不适合证明正确。
- **一个 JDBC 细节**：MySQL Connector/J 默认返回"匹配行数"而不是"实际变更行数"，CAS 判定才对。如果连接参数开了 `useAffectedRows=true`，"匹配但值没变"会返回 0，被误判成冲突。

反模式：`if (order.getStatus() == PENDING_PAY) { order.setStatus(PAID); save(order); }`——读改写三步之间没有任何保护。

### 2.5 幂等不是"防用户点两下"

幂等要解决的是"同一个请求被执行了两次，结果必须和一次一样"，包括网络重试、网关重放、客户端超时重发。

- **必须落库**：`idempotency_keys` 表 + 唯一索引，key 由客户端传 `X-Idempotency-Key`，服务端按 `scope + userId + key` 定位。
- **状态化而非布尔值**：当前实现落库即 `PROCESSING`，成功转 `DONE`，异常落 `FAILED`；链路更长（要等外部回执）时可以再加 `INIT` 表示"已受理未开始"。
- **`PROCESSING` 要单独返回**：`409 IDEMPOTENCY_PROCESSING`，让客户端保持按钮禁用、按同一 key 查结果，而不是换新 key 重试。
- **`FAILED` 必须粘滞**：同 key 重试返回 `IDEMPOTENCY_PROCESSING_FAILED`，**必须换新 key**。因为首次请求可能已经产生了副作用（扣了库存、发了 RPC），允许同 key 重试就是赌"失败等于没副作用"。
- **指纹校验参数**：`hash = SHA-256(请求内容 + 盐)`，同 key 不同参数返回 `IDEMPOTENCY_CONFLICT`，否则幂等键会变成"万能钥匙"。
- **结果要可重放**：`DONE` 时把响应 JSON 存进去，重放返回完全一致的响应，而不是重新算一遍。
- **并发插入靠唯一索引**：捕获 `DuplicateKeyException` 后按"已存在"处理，不要先查后插。

反模式：只用 Redis `SETNX` 记一个标记（回答不了"上次结果是什么"）；用业务参数拼 key 但不做规范化；幂等失败后允许同 key 无限重试。

### 2.6 事务边界 = 写库的最小范围

- 本项目 **0 个 `@Transactional`，4 个显式 `TransactionTemplate`**（下单、询价、支付、取消）。不是反框架，是为了让边界肉眼可见。
- **只在写库时开事务**：参数校验、鉴权、幂等检查都在事务外，缩短锁持有时间。
- **RPC 一律在事务外**：供给校验、风控、库存 hold、支付准备，放事务里会长时间占用连接和行锁；更糟的是事务回滚时外部副作用已经发生、撤不回来。
- **失败要能补偿**：先 `inventory.hold` 再落库，落库失败时 `catch` 里 `inventory.release(holdToken)`，避免一价多单。
- **事务里不发消息、不写缓存、不做 HTTP**：这些动作没有回滚语义。
- **如果一定要用 `@Transactional`**，记住四个高频坑：自调用不走代理、默认只回滚 `RuntimeException`、传播行为（`REQUIRES_NEW`/`NESTED`）会开新连接或新保存点、异步线程里的事务上下文不会传递。

反模式：`@Transactional` 包住整个 controller 方法；事务里 `Thread.sleep`；try-catch 吞掉异常导致事务照常提交。

### 2.7 跨进程一致性靠 Outbox，不靠 MQ

- **事务内写、事务外投**：业务落库和 `outbox_events` 插入在同一个本地事务里，保证"业务成功则事件一定最终会发"。
- **至少一次语义**：投递可能重复，所以每个 handler 必须幂等。本项目靠状态判等兜底，例如 `handleOrderPaid` 只处理 `status='PAID'`，退款只从 `INIT` CAS 到 `PROCESSING`。
- **有上限的重试 + 死信**：`MAX_ATTEMPTS = 3`，超过置 `DEAD`，不无限静默重试。
- **单实例假设要写出来**：`findPendingOutbox` 没有 `FOR UPDATE SKIP LOCKED`，多实例会取到同一批。当前靠下游幂等兜住，但上多实例前必须补。
- **MQ 只是传输层**：`MessagePublisher` 默认是日志实现，`app.mq.enabled=true` 才换成 Kafka。Outbox 换成 CDC/Debezium 或 RocketMQ 事务消息也可以，但"消费端幂等"这一步永远省不掉。

反模式：`db.commit()` 之后直接 `mq.send()`（send 失败或进程被杀，事件永久丢）；先 `send` 再 `commit`（消费方可能读到未提交或已回滚的数据）；以为 MQ 的"消息不丢"等于"业务和消息原子"。

### 2.8 外部回调只有三件事，但一件都不能少

以支付回调为例，顺序固定：

1. **验签**：对 body 去掉 `sign` 后按 canonical 规则重算 HMAC-SHA256，用 `MessageDigest.isEqual` 做定长比较（防时序攻击）。
2. **幂等**：先按 `pay_no` 查是否已入账，重复回调直接返回成功。支付网关通常会"不成功就一直重试"，所以**重复回调也必须回 `{"code":"OK"}`**，否则会被重试风暴打穿。
3. **校验金额与币种**：`order.totalAmountMinor == payAmount && currency == CNY`，不一致返回 `AMOUNT_MISMATCH`，绝不能"以回调金额为准"。
4. **一个事务里写全套**：CAS 订单为 `PAID` + 插 `payments` + 写 `order_events` + 写 `outbox`。CAS 返回 0 说明订单已被推进过，按重复回调处理，仍然回 OK。

反模式：信任回调里的 `status=SUCCESS` 就直接发货；先回 OK 再异步校验；把原始回调 body 落库前不做脱敏（本项目保留 rawBody 用于对账，生产要评估留存与脱敏策略）。

### 2.9 契约即事实：错误码、null、404 都要写死

- **统一响应信封**：`{code, requestId, data, params}`，所有异常从 `GlobalExceptionHandler` 一个出口出去。
- **异常要分类认领，不要一个 `Exception` 兜底**：业务异常、参数校验、缺 header、类型不匹配、body 解析失败各有映射。
- **路由不存在 ≠ 500**：Spring Boot 3.2 起未匹配路由抛 `NoResourceFoundException`，被 `Exception` 兜底会变成 500，把"接口没注册"伪装成"服务挂了"。
- **路径参数类型错误不要暴露成 400**：20 位订单号塞进 `long` 会触发 `MethodArgumentTypeMismatchException`，所以路径参数用 `String` + 解析器，解析只负责定位，鉴权仍走 `findOrderByIdAndUser`。
- **错误码带可定位参数**：`params.field=orderId`，前端能直接标红对应表单项。

反模式：所有错误都返回 200 + `success:false`；错误信息直接抛 SQL 异常文本；新增错误码不更新契约文档。

### 2.10 限流：校验先于计数，阈值来自压测

- 先做完参数校验和鉴权，再消耗配额，否则非法请求会把正常用户挤掉。
- 阈值按真实操作路径定：提单页改日期、改人数、切酒店，一分钟 10 次很常见，所以询价限流取 20 次/分钟，而不是拍脑袋 3 次。
- 超限要返回明确错误码和 `Retry-After` 语义，不能静默降级成空数据。
- 限流器做成接口（`RateLimiter`），内存实现与 Redis 实现可切换（`app.redis-limiter.enabled`）。单实例内存限流就够用，多实例再换 Redis。

反模式：在过滤器里对所有请求统一计数；阈值没有压测依据；限流组件挂了直接放行或直接全拒，没有兜底策略。

### 2.11 观测：日志点位化，探针别把可选依赖算死

- 日志打在**状态迁移、外部调用、幂等命中、补偿动作**四个位置，不要每行都打。
- 每个请求带 `requestId`，响应信封里回传，排障时能把前端报错和后端日志对上。
- 指标按业务语义命名：下单成功/失败、支付回调 ok/duplicate/fail、幂等 new/done/processing/failed，而不是只暴露 JVM 指标。
- **健康探针不要把可选依赖算进去**：`management.health.kafka.enabled` 和 `redis.enabled` 默认 `false`。Kafka/Redis 只是可选能力，它们挂了不该把实例判死、被 K8s 摘流量。
- `liveness` 与 `readiness` 分开：前者只看进程是否活着，后者才看数据库等强依赖。

反模式：用 `System.out.println` 打业务日志；把下游 RPC 失败打成 `ERROR` 并触发告警风暴；健康检查里查所有中间件。

### 2.12 迁移与发布：Flyway 的坑密度最高

- **已执行的迁移文件不要再改**。Flyway 会校验 CRC32，改一个字符就启动失败。要改就新开版本。
- **种子数据分段**：本项目 `V900+` 留给本地种子，生产迁移用 `V2–V899`；种子只在 `FLYWAY_LOCATIONS` 包含 `classpath:db/seed` 时执行。
- **分段必然导致版本号倒挂**：种子占了 V900+，后面新增的 V2、V906 反而更低，必须开 `out-of-order: true`，否则存量库启动报 `Detected resolved migration not applied`。
- **DDL 取 MySQL 8 与 H2 的方言交集**：不加 `IF NOT EXISTS`、不用 `ENGINE=InnoDB`，否则测试库跑不起来。
- **透传 JSON 列用 `MEDIUMTEXT`**：`TEXT` 上限 64KB，供应侧图片 JSON 实测 322KB，`INSERT` 直接 `Data too long`。
- **生产禁止 `clean`**：`clean-disabled: true`，且 `sql.init.mode: never`，建表只走 Flyway。

反模式：用 `schema.sql` 手工建表；改历史迁移"修一下就好"；生产库手工执行 DDL 不入版本。

### 2.13 上生产前还缺什么（当前是债，不是 bug）

- 鉴权还是开发态（`Authorization: Bearer u_<userId>`），生产要接统一登录/网关，并做越权校验的全链路覆盖。
- Outbox 扫描是单实例假设，多副本前要加 `FOR UPDATE SKIP LOCKED` 或改成分布式调度。
- 密钥（`AUTH_SECRET`、`PAY_SIGN_SECRET`、`DOC_CIPHER_KEY`）走配置中心/KMS，不能明文进镜像和环境变量文件。
- 缺分布式追踪与告警规则；缺幂等键与 outbox 历史数据的归档清理任务。
- 缺容量压测结论（当前限流阈值来自经验 + 一次压测，见 `pricing-rate-limit-429-fix-and-load-test.md`）。

## 三、两套做法的一致性差异

### 3.1 先纠正一个前提：它们不在同一层

- 手写 SQL / 状态机 / 幂等 / Outbox：**机制**，回答"在重复、并发、崩溃、超时下怎么保证对"。
- ORM / Redis / MQ：**工具**，回答"用什么写、从哪读更快、怎么解耦"。

工具不产生一致性。Redis 没有事务语义上的"业务状态"，MQ 不知道你的订单表，ORM 也不保证你写的 `if` 判断是原子的。真正的差别是：**机制放在数据库里，还是散落在应用代码对组件的使用方式里。**

### 3.2 逐项对比

**幂等**

- 手写：`idempotency_keys` 表 + 唯一索引 + 状态字段 + 存响应 JSON。key 落库、可审计、重启不丢、能返回"和第一次完全一致"的结果。
- Redis：`SET NX` + TTL 是常见写法，但它只回答"这个 key 刚来过吗"，回答不了"上次结果是什么""上次是失败还是在处理中""7 天后还能重放吗"。而且 Redis 主从是异步复制，即便开了 AOF 且 `appendfsync everysec`，也可能丢最近约 1 秒的写入——恰好可能是下单最密集的那一秒。
- 本质差异：幂等要的是**可重放的历史记录**，Redis 给的是**会过期的标记**。

**并发控制**

- 手写：一条 `UPDATE ... WHERE id=? AND status=? AND version=?`，影响行数就是结论，原子性由数据库保证，不需要额外组件。
- ORM：`@Version` 同样能做对，但正确性依赖你懂不懂脏检查何时 flush、批量 update 会不会绕过 version、detached 实体合并时 version 从哪来。用对了等价，用错了静默丢更新。
- Redis 锁：解决"多进程互斥"，不解决"这个状态能不能改"。锁会过期、会因 STW 停顿失效、主从切换可能双持有，更关键的是保护不了不经过锁的写路径。锁是减少冲突的优化，不是正确性证明。

**事务边界**

- 手写：`TransactionTemplate` 把边界画在代码里，哪几行在事务内一眼可见。
- ORM：`@Transactional` 更省事，但自调用不走代理、默认只回滚 `RuntimeException`、事务里调 RPC 造成长事务、传播行为误用，四个坑每一个都能造成"以为回滚了其实提交了"。
- 本质差异：事务边界是**设计问题**，不是框架问题；注解只是让设计更容易被忽略。

**消息与事件**

- 手写 Outbox：业务写 + outbox 写同一本地事务，定时扫描投递，至少一次，消费端幂等。保证"业务成功则事件最终发出"，代价是秒级延迟、一张表、一个扫描任务。
- 直接发 MQ：commit 后 send 会丢事件；send 后 commit 会让消费方读到脏数据。这不是 MQ 的 bug，是"两个系统两次写"的固有问题。
- 事务消息（RocketMQ）：把 outbox 搬进 broker，仍然要回查 + 消费端幂等，本质不变，只是把代码复杂度换成了中间件依赖。
- 结论：MQ 保证的是"到了 broker 的消息不丢"，不是"数据库状态和消息原子"。所以 MQ 替代不了 Outbox，只能当 Outbox 的传输层——本项目的 `MessagePublisher` 正是这个位置。

**缓存**

- Redis 一进来，系统就有两份状态。Cache-Aside 的经典窗口（写库成功、删缓存失败）只能靠延迟双删、binlog 订阅打补丁，都是"降低概率"而不是"消除"。
- 本项目的取舍：订单状态这种"读一次就必须对"的数据直读 DB；Redis 只做限流（且默认关闭），不做订单缓存。
- 判据：**能容忍"读到 1 秒前的值"的数据才配进缓存**。钱和状态不行。

**可测试与排障**

- 手写：H2 跑同一套 Flyway，SQL 可审计；在 MySQL 上锁等待能查 `information_schema.innodb_trx`，慢查询能 `EXPLAIN`。
- ORM：N+1、懒加载、生成 SQL 不可控，"测试全绿、线上超时"很常见。
- Redis/MQ：本地要么起中间件，要么 Testcontainers；丢消息、主从切换这类故障注入成本高。

**故障面**

- 每引入一个中间件，就多一种"它挂了业务怎么办"的决策。本项目默认零中间件依赖，单机 `java -jar` 能跑全链路——这是它能被初学者完整读懂的前提，也是它的一致性可以被逐行验证的原因。

### 3.3 更合理的是分层组合，不是二选一

- **正确性层（不可省）**：数据库唯一约束 + 状态机 + `status/version` CAS + 本地事务 + 幂等表 + Outbox 表。
- **性能层（按需）**：Redis 做缓存/限流/锁（锁只做优化），MQ 做异步与削峰（必须经 Outbox）。
- **开发效率层（按团队）**：ORM/MyBatis 用于 CRUD 密集的管理后台；交易核心写路径保留显式 SQL。

一句话：**用数据库保证"不会错"，用中间件保证"足够快"，用 ORM 保证"写得快"。三者不冲突，混为一谈才冲突。**

如果只能选一套作为"地基"，选数据库这套。因为它不依赖任何额外进程，出错时会硬失败（约束冲突、更新 0 行），而不是软失败（缓存过期、消息丢失）。

### 3.4 公平地说：什么时候 ORM / Redis / MQ 才是正确答案

- 纯 CRUD 后台、表多字段多、团队 SQL 水平参差 → ORM 明显更快，正确性靠约束 + 测试兜。
- 读多写少、热点集中、能容忍短暂陈旧（酒店列表、字典、配置）→ 缓存收益大。
- 下游慢或不稳定、需要削峰、多团队订阅同一事件 → MQ 是正确工具，但要配 Outbox + 消费幂等。
- 单库、QPS 几百、团队 1–3 人 → 本项目这套最省心：少三个中间件，少三类故障，少三套监控。

反过来，如果业务是秒杀、跨服务长事务、多团队共享数据，那手写 SQL 也救不了你，那时光靠数据库约束不够，要考虑分片、事务消息、Saga——但那些方案的前提，仍然是你先懂了本地事务和幂等。

### 3.5 三个判据（拿不准时按这个问）

1. 这次写错了会不会资损、合规事故、用户投诉？会 → 约束 + CAS + 幂等 + Outbox，一条都不能省。
2. 这个读能不能容忍"1 秒前的值"？不能 → 不要缓存。
3. 这个动作能不能容忍"晚几秒发生"？能 → 异步 + Outbox；不能 → 同步做完，别发消息。

## 四、Java 后端初学者学习路线

### 4.1 为什么建议从"手写"开始

- **约束可见**：`WHERE status=? AND version=?` 写在 SQL 里，你能指着它说"这里防并发"。ORM 的 `@Version` 藏在框架里，出问题只能搜博客。
- **依赖最少**：只需要 JDK + Maven + 一个数据库（H2 就够），不用先学会 Docker、Kafka、Redis 集群。
- **能力可迁移**：懂了 Outbox，再看 RocketMQ 事务消息，你知道它在补哪个洞；懂了 CAS，再看 JPA 乐观锁，你知道它可能在哪失效。
- **这才是评审真正问的**：面试和代码评审问"怎么防重复下单""消息丢了怎么办""事务里能不能调 RPC"，问的都是机制，不是 API。

但要提醒：不是"永远不用 ORM/Redis/MQ"，而是**先会手写，再用工具**。顺序反了，工具会替你做决定，而你不知道为什么。

### 4.2 五阶段路线（每阶段有验收标准）

**阶段 0：跑起来（3–5 天）**

- 学：Java 基础语法、Maven、Spring Boot 启动流程、HTTP/JSON、一层 Controller–Service–Repository。
- 练：不看文档启动本项目，用 curl 或 Swagger 走通"询价 → 下单 → 支付回调 → 取消"。
- 验收：能说清一次请求经过哪些类、在哪一层做校验、响应信封在哪拼。

**阶段 1：SQL 与事务（1–2 周）**

- 学：索引（B+ 树、最左前缀、回表）、唯一约束、四种隔离级别、行锁与间隙锁、`UPDATE` 的影响行数、`EXPLAIN`。
- 练：读 `V1__init_schema.sql` 与 `TradeRepository`，手写"扣库存不超卖"的 SQL。
- 验收：能解释 `casOrderStatus` 为什么带两个条件、为什么不能先查后改。

**阶段 2：状态机 + 幂等 + Outbox（1–2 周）**

- 学：有限状态机、幂等语义（至少一次 / 至多一次 / 恰好一次的真相）、Outbox 模式、补偿事务。
- 练：读 `OrderStatus`、`IdempotencyService`、`OutboxProcessor`。
- 验收：能画出订单与退款两张状态图，说出每个迁移的 CAS 条件；能解释 `FAILED` 为什么粘滞；能指出 outbox 单实例假设那一行。

**阶段 3：Redis（约 1 周）**

- 学：缓存穿透/击穿/雪崩、TTL 与淘汰策略、分布式锁的边界（为什么要 fencing token）、限流算法（固定窗口/滑动窗口/令牌桶）。
- 练：读 `RateLimiter` 与 `RedisRateLimiter`，比较单机与多实例的差别。
- 验收：能说出"为什么本项目只用 Redis 限流，不缓存订单状态"。

**阶段 4：MQ（1–2 周）**

- 学：至少一次投递、消费幂等、积压与扩容、顺序消息、死信队列。
- 练：把 `app.mq.enabled=true` 打开，接本地 Kafka 或 Testcontainers，观察重复投递发生在哪一步。
- 验收：能说清"publish 成功后进程被杀"会怎样、消费端靠什么幂等。

**阶段 5：ORM（持续）**

- 顺序：先 MyBatis（SQL 仍可见），再 JPA/Hibernate（理解对象状态与脏检查）。
- 学：`@Transactional` 失效场景、N+1、懒加载、批量更新绕过 version、连接池与 flush 时机。
- 验收：能说出 ORM 在哪些地方会让"看起来对的代码"在并发下出错。

### 4.3 在这个仓库里的 8 个练习

1. 给 `V1__init_schema.sql` 里每个 `UNIQUE` 约束标注"它在防哪种脏数据"，标不出来的说明没读懂。
2. 读 `IdempotencyService.execute`，找出"幂等键落库"与"业务事务提交"之间那个窗口：进程在这里崩溃，用户重试会发生什么？给两个修法。
3. 读 `OrderService.doCreateInternal`，数一数事务内写了几张表、哪些 RPC 在事务外、失败时怎么补偿。
4. 读 `OutboxProcessor.drain`，指出多实例会重复投递的那一行，改成 `FOR UPDATE SKIP LOCKED`（先确认测试库方言是否支持）。
5. 并发实验：两个线程同时取消同一订单，在 `casOrderStatus` 返回 0 的分支加日志，观察第二个请求拿到的错误码。
6. 打开 Kafka 实现跑一遍投递，人为在 `publish` 之后、`markOutboxSent` 之前杀进程，重启后看是否重复投递、下游是否幂等。
7. 给 `hotel_details` 的一个查询加索引，用 `EXPLAIN` 对比 `type/rows/Extra` 的变化。
8. 在本地库故意改一个已执行的 Flyway 文件，看启动报什么错，再用 `repair` 或"新开版本"两种方式修好，比较优劣。

### 4.4 初学者高频反模式

- 用 Redis 分布式锁代替 `WHERE status=?` 的状态校验。
- `@Transactional` 里调 RPC、发 MQ、写缓存。
- `commit` 之后直接 `mq.send()`，不上 Outbox。
- 幂等只用 `SETNX`，不存结果、不区分处理中与失败。
- 金额用 `double`，或用 `BigDecimal` 存"元"到处传。
- 状态字段随手 `set`，没有迁移图，也没有终态保护。
- 乐观锁只在内存比较 version，SQL 不带 version 条件。
- 为了"未来可能分库"提前上分布式事务（Seata），把一个本地事务能解决的问题复杂化。
- 缓存订单状态、支付结果这类"必须准"的数据。
- 全局一个 `catch (Exception e)` 兜底，把 404 伪装成 500。

### 4.5 能力自检：什么时候可以引入 ORM / Redis / MQ

三条都答得上，再用工具才叫加速；答不上，是给自己加故障面。

- 能说清一个写请求从进来到落库，经过哪些事务边界，哪些动作在事务外。
- 能说出你引入的每个中间件挂了之后的降级行为（拒绝、放行、还是读旧值）。
- 能对每个写接口说出它的幂等键是什么、重复执行一次会怎样、重复执行十次会怎样。

## 五、一页速查

**写代码前**

- 金额单位、时间单位、ID 类型、null 语义、币种，五个口径先写进类注释。
- 这张表靠哪个唯一约束兜底？没有就补。
- 这条写路径有没有状态图？终态是哪些？

**写代码时**

- 每个状态迁移都是 `UPDATE ... WHERE id=? AND status=? AND version=?`。
- 事务里只有 SQL；RPC、消息、缓存全在外面。
- 写接口必须有幂等键，key 落库，三态，失败粘滞。
- 跨进程通知先写 outbox，再异步投。
- 外部回调：验签 → 查重 → 校验金额 → 一个事务写完 → 重复也回成功。

**上线前**

- Flyway 没改历史文件；DDL 是 MySQL/H2 方言交集；大 JSON 列是 `MEDIUMTEXT`。
- 健康探针不算可选依赖；`requestId` 能串起日志。
- 密钥不在代码和镜像里；证件号只有密文 + hash + mask。
- 限流阈值有压测依据；超限有明确错误码。

**选型时**

- 会不会错 → 数据库约束 + 本地事务 + CAS + 幂等表 + Outbox。
- 够不够快 → Redis（缓存/限流/锁，锁只优化）。
- 要不要解耦 → MQ（经 Outbox，消费端幂等）。
- 写得快不快 → ORM（管理后台优先，交易写路径谨慎）。

## 附：本仓库参考文件

- 一致性机制：`servers/src/main/java/com/workbuddy/inbound/service/IdempotencyService.java`、`domain/OrderStateMachine.java`、`domain/OrderStatus.java`、`service/OutboxProcessor.java`、`service/PaymentService.java`
- SQL 与约束：`servers/src/main/resources/db/migration/V1__init_schema.sql`、`repository/TradeRepository.java`
- 配置与开关：`servers/src/main/resources/application.yml`、`gateway/MessagePublisher.java`、`common/RedisRateLimiter.java`
- 既有文档：`inbound-hotel-booking-server-key-points.md`（踩坑索引）、`inbound-hotel-booking-server-architecture.md`（分层）、`inbound-hotel-booking-api-contract.md`（契约）、`../java-backend-stack-reference.md`（选型）
