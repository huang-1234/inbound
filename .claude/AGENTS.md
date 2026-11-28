# AGENTS.md — inbound-trade-service

> **版本钉死（最先读）**：Java **17** / Spring Boot **3.2.5** / **Maven** / MySQL + Redis + Kafka / **当前无 Spring AI 依赖**。
> 依据：`servers/pom.xml`（读取于 2026-11-27）。本机 `java -version` 当前返回「Unable to locate a Java Runtime」，自检需在有 JDK 17 的环境执行；不要因为本机缺运行时就把编译失败误判为代码错误。
> **禁止**把 Boot 4 / Java 21+ / Spring AI 2.x 的写法带进本仓库。

## 规则分层索引（先读）

规则按「端 × 层级」拆分。本文件只保留版本基线、技术栈现状与索引，**不重复规则正文**。

| 层 | 文件 | 生效条件 |
|---|---|---|
| 全局 | `rules/coding-constraints.md` | 所有任务；最小改动 / 反过度抽象 / 反过度防御 |
| 后端路由 | `rules/backend-stack-reading.md` | **后端任务先读**：场景 → 技术栈 + 该读哪章 |
| 后端 L1 | `rules/backend-L1.md` | 所有后端任务，**无条件硬约束** |
| 后端 L2 | `rules/backend-L2.md` | 后端任务涉及对应场景时才生效 |
| 前端路由 | `rules/frontend-stack-reading.md` | **前端任务先读**：场景 → 技术栈 + 该读哪章 |
| 前端 L1 | `rules/frontend-L1.md` | 所有前端任务，**无条件硬约束** |
| 前端 L2 | `rules/frontend-L2.md` | 前端任务涉及对应场景时才生效 |
| 条件特例 | `rules/spring-ai.mdc` | 引入 Spring AI 前**先读第 0 节版本闸门** |
| 依赖选型 skill | `skills/java-backend-dependency-selection/SKILL.md` | 技术选型 / 缺依赖查坐标；**只查表不授权**，引入前先过兼容闸门 |

**L1 / L2 定义**
- **L1** = 无条件硬约束，任何任务都必须遵守，违反即不合格。
- **L2** = 条件触发的硬约束，任务涉及对应场景时才生效；一旦触发同样是「必须 / 禁止」，不是「建议 / 尽量」。

**冲突裁决**：任务明确要求 > 全局约束 > L1 > L2 > 既有代码风格 > 通用最佳实践。「更优写法」若意味着更多抽象、更多改动或更多防御，选更简单的那个。

## 技术栈与目录

**版本红线**：下表「本项目现状」来自 `servers/pom.xml` 与 `application.yml`（2026-11-28 核实）；「手册推荐」出自内部《Java 后端技术栈参考手册》（版本截至 2026-11，存档于 `20261127/`），是**通用选型，不是本项目现状**。两者冲突时一律以「本项目现状」为准，禁止按推荐值生成代码。

| 层次 | 本项目现状（已核实） | 手册推荐（仅参考，均未引入） |
|---|---|---|
| 运行 / 框架 | Java **17** / Boot **3.2.5** / Maven | Java 25 LTS / Boot 4 / Maven 3.9+ |
| Web 与接口 | Spring MVC、Jakarta Bean Validation、**springdoc OpenAPI UI 2.6.0** | WebFlux、Knife4j |
| 数据层 | MySQL + **Spring JDBC（无 ORM）**、Redis、H2(test)、**Flyway（DDL 版本化）** | MyBatis-Plus / JPA / jOOQ、Elasticsearch、pgvector |
| 消息 | Kafka（Outbox 模式） | RocketMQ（事务消息）、RabbitMQ |
| 治理 / 安全 | 自建 `RateLimiter` / `RedisRateLimiter` | Nacos、Spring Cloud Gateway、Resilience4j、Spring Security 7 |
| 异常 / 返回 | `BizException` + `GlobalExceptionHandler` + `ApiResponse` | ProblemDetail |
| 测试 | JUnit 5 + Mockito + H2 | AssertJ、Testcontainers、JaCoCo、REST Assured |
| 可观测 | SLF4J + Logback、**Actuator + Micrometer（Prometheus 导出）** | OpenTelemetry、Prometheus + Grafana 看板 |
| AI 应用 | **未引入** | Spring AI 2.x / LangChain4j 1.x（见 `spring-ai.mdc` 版本闸门） |
| AI 协作 | 本套 `.claude` 规则 | AGENTS.md 置仓库根、`.cursor/rules/*.mdc` |

**未引入即禁止私自添加**：上表右列所有组件当前都不在 POM 里。需要引入时必须先报告、由人决定；不得因为「手册推荐」或「官方示例这么写」就加依赖、改父 POM 或改命名空间。

前端基线（v1 仅 H5）：React 18 + TypeScript + Vite + TanStack Query + React Router + CSS Modules + 本地翻译 SDK；最低支持版本 `h5.3.0.0`。详见 `20261127/frontend/入境游酒店交易链路_前端技术方案.md`。

目录：
- 仓库根是 pnpm monorepo（`pnpm-workspace.yaml`，`packageManager: pnpm@12.15.0`）：`apps/h5` 为前端包 `inbound-h5`，`servers` 为后端包 `inbound-trade-server`（其 `package.json` 只把 Maven 命令暴露为 pnpm 脚本，不引入 JS 依赖）。
- 模块根是 `servers/`，**仓库根没有 pom.xml**。所有 Maven 命令必须带 `-f servers/pom.xml`，或先 `cd servers`。
- 包根 `com.workbuddy.inbound`：`controller` / `service` / `domain` / `repository` / `gateway` / `dto` / `common` / `config`。
- 配置在 `servers/src/main/resources/application.yml`；DDL 走 Flyway（`db/migration/V1__init_schema.sql`），本地种子数据在 `db/seed/V900__dev_fixture.sql`（生产不加载 `db/seed`）。表结构变更必须新增 `V{n}__xxx.sql`，禁止改历史迁移。

## 命令

```bash
pnpm install                # 在仓库根一次安装所有 workspace 包
pnpm dev                    # 启动 H5
pnpm build / pnpm test      # 仅前端，不依赖 JDK
pnpm build:server           # 等价于 mvn -q -f servers/pom.xml compile
pnpm test:server            # 等价于 mvn -q -f servers/pom.xml test
pnpm build:all / pnpm test:all  # 两端一起跑，需 JDK 17
```

后端原生命令（不受 pnpm 影响）：

```bash
mvn -q -f servers/pom.xml compile
mvn -q -f servers/pom.xml test
```

本机工具链（2026-11-28 装好，均已实测）：

```bash
java -version          # Temurin 17.0.21.1 → ~/Library/Java/JavaVirtualMachines/jdk-17.0.21.1+2
mvn -v                 # ~/.workbuddy/toolchain/maven/bin/mvn（需 JAVA_HOME 或 java 在 PATH）
~/opt/mysql/start.sh   # 本地 MySQL 8.0.44，127.0.0.1:3306，库 inbound_trade / 账号 inbound/inbound
~/opt/mysql/stop.sh
```

本地启动口径见 `20261127/backend/本地环境搭建与启动.md`（含 env 清单与 H2 兜底方式）。

## 生成后自检（最高收益，必须执行）

1. `mvn -q -f servers/pom.xml compile && mvn -q -f servers/pom.xml test` 全绿；失败就自己修，不得把失败原样交付。
2. diff 只含任务相关文件；确认没有重排 import、没有改无关行。
3. 先按端加载**阅读规则**定位该读哪章，再加载对应 L1 + L2 逐条核对；涉及接口字段 / 传参方式变更时，按 `skills/fullstack-boundary-review/SKILL.md` 走契约复审，并同步 `20261127/backend/`、`20261127/frontend/` 下的对应文档。

## 渐进披露

- 全局约束：`rules/coding-constraints.md`
- 后端：**先读** `rules/backend-stack-reading.md`（场景路由），再读 `rules/backend-L1.md`（无条件）、`rules/backend-L2.md`（条件触发）
- 前端：**先读** `rules/frontend-stack-reading.md`（场景路由），再读 `rules/frontend-L1.md`（无条件）、`rules/frontend-L2.md`（条件触发）
- 方案 / 契约评审：`skills/fullstack-boundary-review/SKILL.md`
- 依赖选型 / 查坐标：`skills/java-backend-dependency-selection/SKILL.md`（通用生态资料，**非引入授权**；先过 `references/selection-workflow.md` 兼容闸门）
- Spring AI 规则：`rules/spring-ai.mdc`（**仅当引入 Spring AI 依赖时生效**，先看版本闸门）
- 技术栈通用参考：`20261127/Java后端技术栈参考手册.md`（**通用资料，非本仓库现状**）
