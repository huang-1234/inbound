# 本地环境搭建与启动（macOS arm64）

> 落地时间：2026-11-28　机器：Mac mini（arm64，macOS 27.0）　目标：让 `servers/` 能在本机连真实 MySQL 8 跑起来
> 前置事实：本机**没有 Homebrew、没有 Docker**，且 `/opt` 目录需要 sudo，因此全部用官方 tar 包安装到用户目录，不写系统目录。

## 0. 三步启动并验证（照抄即可）

```bash
cd /Users/huangshuiqing/code/mac-mini-m6/java-code/java-code

# ① 起 MySQL（已在跑则跳过；没有开机自启，重启机器后必须执行）
~/opt/mysql/start.sh

# ② 起服务端（dev 库已有 V900 种子迁移，启动时必须带上 seed 目录）
FLYWAY_LOCATIONS='classpath:db/migration,classpath:db/seed' \
  java -jar servers/target/inbound-trade-service-1.0.0.jar

# ③ 另开一个终端验证全部接口（会真实创建一笔订单）
bash scripts/verify-api.sh
```

`verify-api.sh` 会跑询价→下单→支付回调→取消，并逐个打印结果。2026-11-28 实测输出：

| 接口 | 结果 |
|---|---|
| `GET /actuator/health` | 200 `{"status":"UP"}` |
| `GET /api/v1/terms` | 200；不带鉴权头则 401 |
| `POST /api/v1/orders/quotes` | `OK` + quoteId |
| `POST /api/v1/orders` | `OK` + orderId |
| `GET /api/v1/orders/{id}` / `pay-result` | 200 / 200 |
| `POST /api/v1/internal/payments/callback` | `OK`（HMAC 验签通过） |
| `GET /api/v1/orders/{id}/cancel-preview` | 200 |
| `POST /api/v1/orders/{id}/cancel` | `OK` + refundId |
| `GET /api/v1/refunds/{refundId}` | 200 |
| `GET /actuator/prometheus` | 200 |

上表全部走内部主键 `orderId`。想验证「路径里直接写订单号」这条链路（契约 §5.3），跑另一个脚本：

```bash
bash scripts/verify-order-ref.sh
```

它会用订单号 `INB…` 依次打通详情 → 支付结果 → 试算 → 取消，并打印三个反例（`abc` / 20 位数字段 → 404，不存在订单号 → 404）。

**路径参数是字符串**：`GET /api/v1/orders/6` 与 `GET /api/v1/orders/INB20261128161742862084` 等价，响应与 `ETag` 完全一致。服务端不判「像不像数字」：先当主键试、再当订单号查（大小写不敏感），都不命中一律 `404 ORDER_NOT_FOUND`——所以只去掉 `INB` 前缀传那串 20 位数字，得到的是 404（不是 400）。只有超过 64 字符才报 `400 INVALID_PARAM`。

**所有业务请求必须带这 4 个头**，缺一即是 400/401：

```bash
-H "Authorization: Bearer u_7777"      # u_ 后必须是数字
-H "X-Display-Lang: en-US"             # zh-CN / en-US
-H "X-Display-Tz: America/New_York"    # IANA 时区
-H "X-Client-Version: h5.3.2.1"        # 最低 h5.3.0.0
```
写操作（`POST /orders`、`POST /orders/{id}/cancel`）还要额外带 `-H "X-Idempotency-Key: <唯一值>"`。

**停止**：`kill $(pgrep -f inbound-trade-service-1.0.0.jar | head -1)`；MySQL 用 `~/opt/mysql/stop.sh`。

**常见坑速查**：

| 现象 | 原因 / 处理 |
|---|---|
| `Authorization` 缺失或不是 `Bearer u_<数字>` | 401；`u_` 后必须是数字 |
| 取消返回 `ORDER_STATUS_CONFLICT` / `currentStatus=PENDING_PAY` | 未支付订单不能走取消退款，先发支付回调 |
| 第 4 次询价返回 `RATE_LIMITED` | 用户维度 3 次/分钟，属预期行为 |
| 启动时 Flyway WARN “version 900 newer than latest available migration 1” | dev 库有 V900 历史但启动参数没带 seed；按上面的命令加 `FLYWAY_LOCATIONS` |
| `CREATE INDEX IF NOT EXISTS` 报 1064 | 已修复；再出现说明用了旧 jar，重新 `mvn -f servers/pom.xml package -DskipTests` |
| MySQL 连不上 | `~/opt/mysql/start.sh`，再看 `~/opt/mysql-data/mysqld.err` |

## 0.5 用浏览器调试接口（Swagger UI）

服务启动后直接访问：**http://localhost:8080/swagger-ui/index.html**（规范 JSON 在 `/v3/api-docs`）。
订单列表接口的直达地址：**http://localhost:8080/swagger-ui/index.html#/order-controller/list**（在 `order-controller` 分组下，标题为「当前用户订单列表」）。

用法：

1. 页面右上角 **Authorize** → `bearerAuth` 填 `u_7777`（页面会自动加 `Authorization: Bearer` 前缀）→ Authorize；
2. 每个接口下方都有 `X-Display-Lang` / `X-Display-Tz` / `X-Client-Version` / `X-Idempotency-Key` 输入框（已通过 `OperationCustomizer` 注入），按默认值填即可；
3. 点 **Try it out** → 填 body → **Execute**，下面直接看状态码和响应体。

**写操作有先后顺序**：`POST /orders` 需要先用 `POST /orders/quotes` 拿到 `quoteId`；`POST /orders/{id}/cancel` 只对已支付订单有效，先用内部回调接口 `POST /api/v1/internal/payments/callback` 把订单置为 PAID（回调的 `sign` 是 `HMAC-SHA256(canonical, dev-pay-secret)`，canonical = 除 sign 外字段按名称排序后的紧凑 JSON；本地可用 `scripts/verify-api.sh` 自动生成完整链路）。

注意：`springdoc` 只是本地调试工具，`RequestContextFilter` 已放行 `/swagger-ui`、`/v3/api-docs`、`/webjars` 等路径；生产环境用 `springdoc.api-docs.enabled=false` 关掉，避免暴露内部回调接口。

## 一、已装好的组件

| 组件 | 版本 | 安装位置 | 说明 |
|---|---|---|---|
| JDK | Temurin **17.0.21.1** (arm64) | `~/Library/Java/JavaVirtualMachines/jdk-17.0.21.1+2/Contents/Home` | 用户级 JVM 目录，`/usr/bin/java` 直接可用，**无需改 PATH** |
| MySQL | **8.0.44** (macOS 15 arm64) | `~/opt/mysql` → `~/opt/mysql-8.0.44-macos15-arm64` | 数据目录 `~/opt/mysql-data`，配置 `~/opt/mysql/my.cnf` |
| Maven | 3.10.x | `~/.workbuddy/toolchain/maven` | 沿用原有工具链，未改 |

验证：

```bash
java -version                 # openjdk version "17.0.21.1"
/usr/libexec/java_home -V     # 17.0.21.1 (arm64) "Eclipse Adoptium"
~/opt/mysql/bin/mysqld --version   # 8.0.44 for macos15 on arm64
```

MySQL 关键参数（`~/opt/mysql/my.cnf`）：`port=3306`、`bind-address=127.0.0.1`、`character-set-server=utf8mb4`、`collation-server=utf8mb4_general_ci`、`lower_case_table_names=1`、`default-time-zone='+08:00'`。

## 二、MySQL 启停

```bash
~/opt/mysql/start.sh    # 幂等：已在运行则直接返回
~/opt/mysql/stop.sh     # 走 mysqladmin shutdown，不硬 kill
```

失败排查看 `~/opt/mysql-data/mysqld.err`。

**没有开机自启**：本机无 brew services / launchctl 配置，重启后需手动执行 `start.sh`。

## 三、库与账号

```text
库：inbound_trade（utf8mb4 / utf8mb4_general_ci）
账号：inbound / inbound（对 inbound_trade.* 全权限，含首次启动 Flyway 建表所需 DDL 权限）
root：当前为空密码，且只监听 127.0.0.1
```

给 root 设密码（建议尽早做）：

```sql
ALTER USER 'root'@'localhost' IDENTIFIED BY '<新密码>';
```

## 四、启动服务

### 方式 A：连真实 MySQL（接近生产口径）

```bash
cd /Users/huangshuiqing/code/mac-mini-m6/java-code/java-code
java -jar servers/target/inbound-trade-service-1.0.0.jar
```

默认值已对齐本机：`DB_URL=jdbc:mysql://localhost:3306/inbound_trade`、`DB_USER=inbound`、`DB_PASSWORD=inbound`，无需额外 export。

首次启动 Flyway 自动建 16 张业务表 + `flyway_schema_history`。本机 dev 库已经执行过 V900 种子迁移，所以**推荐始终用下面这条命令**（否则 Flyway 会 WARN “version 900 newer than latest available migration 1”，虽然不阻断启动）：

```bash
FLYWAY_LOCATIONS='classpath:db/migration,classpath:db/seed' \
  java -jar servers/target/inbound-trade-service-1.0.0.jar
```

生产环境的干净库不要带 seed，只保留 `db/migration`。

### 方式 B：零依赖（H2 内存库，只在 test 作用域）

```bash
SPRING_DATASOURCE_URL='jdbc:h2:mem:local;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE' \
SPRING_DATASOURCE_DRIVER_CLASS_NAME=org.h2.Driver SPRING_DATASOURCE_USERNAME=sa SPRING_DATASOURCE_PASSWORD= \
SPRING_FLYWAY_LOCATIONS='classpath:db/migration,classpath:db/seed' SERVER_PORT=18080 \
mvn -f servers/pom.xml spring-boot:run -Dspring-boot.run.useTestClasspath=true
```

生产环境必须覆盖的 env（默认值是 dev 值）：

| 变量 | 说明 |
|---|---|
| `DB_URL` / `DB_USER` / `DB_PASSWORD` | 生产库连接 |
| `DOC_CIPHER_KEY` | base64，解码后必须 16/24/32 字节；不合法启动即失败 |
| `AUTH_SECRET` / `PAY_SIGN_SECRET` | 鉴权与支付回调 HMAC 密钥 |
| `SQL_INIT_MODE` | 保持 `never`，建表只由 Flyway 负责 |
| `FLYWAY_LOCATIONS` | 生产**只**留 `classpath:db/migration` |
| `MQ_ENABLED` / `REDIS_LIMITER` | 默认 false；开启后对应健康检查才会生效 |

## 五、验证清单（本次实测结果）

```bash
curl -s localhost:8080/actuator/health            # {"status":"UP","groups":["liveness","readiness"]}
curl -s localhost:8080/actuator/health/readiness  # {"status":"UP"}
curl -s localhost:8080/actuator/prometheus | grep order_create_total
```

MySQL 上跑通的真实链路（2026-11-28 实测）：

| 环节 | 结果 |
|---|---|
| Flyway | `V1 init schema` + `V900 dev fixture` 均 success，17 张表 |
| 询价 → 下单 | `quoteId` → `orderId=2`，`total=123456 CNY`，`pay=17123 USD`（汇率 7.21） |
| 支付回调 | HMAC 验签通过 → `PAID`，`payments` + `outbox(ORDER_PAID)` 落库 |
| 取消 | `PAID → CANCELLING → CANCELLED(v5)`，退款单 `SUCCESS`，罚金 0、原额原路 USD 17123 |
| 证件加密 | `doc_no_enc` 37 字节（12 IV + 9 密文 + 16 tag），`doc_no_mask=E12****78` |
| Outbox | 5 条事件全部 `SENT`，`outbox_pending=0` |
| 指标 | `order_create_total=2`、`pay_callback_total{result="ok"}=1`、`api_error_total{code="ORDER_STATUS_CONFLICT"}=2` |

## 六、本次排查出的真实缺陷

**`CREATE INDEX IF NOT EXISTS` 在 MySQL 8 不支持**（那是 MariaDB / H2 的语法）。H2 在 MySQL 兼容模式下接受该写法，所以 68 个用例全绿也发现不了，直到在真实 MySQL 上启动才炸在 `V1__init_schema.sql` 第 109 行。

修复口径（已写入迁移文件头与 `backend-L2`）：

- DDL 必须是 **MySQL 8 与 H2 的交集**，禁止 `IF NOT EXISTS`、禁止 MariaDB 专有语法；
- 存量库（有表无历史）靠 `baseline-on-migrate: true` + `baseline-version: 1` 跳过 V1 纳管，不再用 `IF NOT EXISTS` 兜底；
- 任何 DDL 变更都要在真实 MySQL 上跑一次，H2 通过不等于 MySQL 通过。

## 七、仍未做

| 项 | 影响 |
|---|---|
| MySQL 无开机自启 | 重启机器后要手动 `start.sh` |
| root 空密码 | 仅本机 127.0.0.1 可连，对外无暴露；仍建议设密码 |
| 未装 Redis / Kafka | 限流走内存版（单实例口径）、MQ 走日志桩；多实例或真 MQ 需补 |
| 无 Docker / docker-compose | 无法一键复刻环境；换机需按本文重装 |
| 连接池仍默认 10 | 容量假设是 20，上线前要在 `application-prod.yml` 显式配 |
