# 服务端技术栈与阅读规则（场景路由）

> 这是**路由规则**，不是硬约束清单：告诉 Agent 遇到某类任务时，用哪种技术栈、读哪份文档的哪一章。硬约束仍以 `backend-L1.md` / `backend-L2.md` 为准。
> 版本前提：Java **17** / Spring Boot **3.2.5** / Maven（`servers/pom.xml`，2026-11-27）。手册推荐值只作学习对照，**不构成选型授权**。

## 一、阅读方式定义

| 方式 | 含义 | 什么时候算读完 |
|---|---|---|
| **精读** | 逐条核对章节内每一条约束，改动必须落在其边界内 | 能逐条说出哪些约束影响本次改动 |
| **对照读** | 同一字段 / 行为必须前后端两侧同时读，单边读完不算 | 能说明该字段在两端的语义一致 |
| **查表读** | 按 key 定位到枚举 / 错误码 / 字段表，不必通读全文 | 找到对应条目并确认语义 |

## 二、场景 → 技术栈（现状优先）

| 场景 | 本项目用（现状） | 手册对应（仅参考，未引入） | 顺手核对的源码 |
|---|---|---|---|
| HTTP 路由与参数校验 | Spring MVC + Jakarta Bean Validation | WebFlux、springdoc-openapi、Knife4j | `controller/OrderController.java`、`dto/Dtos.java` |
| 业务主库持久化 | Spring JDBC + MySQL（**无 ORM**）、Flyway 管 DDL | MyBatis-Plus / JPA / jOOQ | `repository/TradeRepository.java`、`db/migration/*.sql` |
| 缓存与限流 | Redis + 自建 `RateLimiter` / `RedisRateLimiter` | Redisson、Resilience4j、Sentinel | `common/RateLimiter.java`、`application.yml` |
| 异步消息与一致性 | Kafka + Outbox（`OutboxProcessor`） | RocketMQ 事务消息 | `gateway/MessagePublisher.java`、`service/OutboxProcessor.java` |
| 统一异常与返回 | `BizException` + `GlobalExceptionHandler` + `ApiResponse` | ProblemDetail | `common/GlobalExceptionHandler.java` |
| 身份与请求上下文 | `RequestContextFilter` + `RequestContext` | Spring Security 6 / 7 | `common/RequestContextFilter.java` |
| 测试 | JUnit 5 + Mockito + H2 | AssertJ、Testcontainers、JaCoCo | 精读 `backend-L1.md` 测试节 |
| 日志 | SLF4J + Logback | JSON 结构化 + traceId | 沿用同目录既有写法 |
| 可观测 | Actuator + Micrometer（Prometheus 导出，自定义计数在 `common/TradeMetrics.java`） | OTel / Grafana 看板 | `common/TradeMetrics.java`、`service/MetricsSnapshotTask.java` |
| AI 能力 | **未引入** | Spring AI 2.x / LangChain4j 1.x | 先读 `spring-ai.mdc` 第 0 节版本闸门 |

**禁止**因为上表右列「看起来更先进」就替换左列；引入新组件必须先报告、由人决定。

## 三、场景 → 阅读清单

路径均相对仓库根。

| 任务场景 | 精读 | 对照读 | 查表读 |
|---|---|---|---|
| 改接口字段 / 参数位置 / 必填 | `20261127/backend/入境游酒店交易链路_接口契约文档.md` §1 §2 §5 §7 | `20261127/frontend/入境游酒店交易链路_前端技术方案.md` §3 §4 | 同文档 §3 枚举、§4 错误码 |
| 改幂等 / 状态机 / 并发 | `20261127/backend/入境游酒店交易链路_后端技术方案.md` §5 + `service/IdempotencyService.java`、`domain/OrderStateMachine.java` | 接口契约 §5 幂等字段 | — |
| 改金额 / 汇率 / 退款 | 后端方案 §7 | 接口契约 §5 金额字段 + 前端方案 §4.1 `AmountLine` | — |
| 改时间 / 时区 / 倒计时 | 后端方案 §6 | 接口契约 §2 §5 + 前端方案 §3.1 `DateTimeDual` | — |
| 改条款版本 | 后端方案 §8 + `service/TermsService.java` | 接口契约 §5 条款接口 | — |
| 改领域模型 / 表结构 | 后端方案 §2 §3 | 接口契约 §5 字段层级 | `db/migration/` 下最新迁移 |
| 改核心链路 | 后端方案 §4 | 前端方案 §4 对应页面 | — |
| URL 拼参 / token 生命周期 | `20261127/URL拼参与取参风控整改报告.md` §四 §五 | 接口契约 §2 + 前端方案 §3.5 §7 | 风控报告 §七 验收用例 |
| 容量 / 限流 / 压测阈值 | 后端方案 §11 + `common/RateLimiter.java`、`common/RedisRateLimiter.java` | 风控报告 §六 | — |
| 发布 / 灰度 / 回滚 | 后端方案 §12 | 前端方案 §9 | — |
| 安全与合规 | 后端方案 §13 + 风控报告 §五 | 前端方案 §7 | — |
| 查待决项 / 未定口径 | 后端方案 §14 | 接口契约 §7 | — |
| 交付前自检 | 后端方案 §15 | `backend-L1.md` + 命中的 `backend-L2.md` 章节 | — |
| 方案 / 契约评审 | `.claude/skills/fullstack-boundary-review/SKILL.md` | `references/document-review-checklists.md` 后端与契约部分 | `references/boundary-checklist.md` 按编号 |
| 新项目选型 / 学通用知识 | `20261127/Java后端技术栈参考手册.md`（**通用资料，非本仓库现状**） | — | — |
| 缺依赖 / 查组件坐标 / 必要性分级 | `skills/java-backend-dependency-selection/SKILL.md`（查表用，**不授权引入**） | `skills/java-backend-dependency-selection/references/selection-workflow.md`（兼容闸门） | `references/dependency-catalog.md` 按组件名检索 |

## 四、事实冲突时的裁决

1. **源码 > 接口契约 > 技术方案 > 技术栈手册**。源码是现状事实，手册是通用参考。
2. 文档与源码不一致时**先报告**，禁止擅自按文档改代码，也禁止按代码改文档。
3. 技术方案是 v1.1 设计稿、部分口径带「待决」标记；引用待决项时必须连同「待决」状态一起说，禁止当成已定事实。
4. 风控报告里的 COE 链接为内网未访问，引用时标注「未复核」。
