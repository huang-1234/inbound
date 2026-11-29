# 服务端技术栈与阅读规则（场景路由）

> 这是**路由规则**，不是硬约束清单：告诉 Agent 遇到某类任务时，用哪种技术栈、读哪份文档的哪一章。硬约束仍以 `backend-L1.md` / `backend-L2.md` 为准。
> 版本前提：Java **17** / Spring Boot **3.2.5** / Maven（`servers/pom.xml`，2026-11-27）。手册推荐值只作学习对照，**不构成选型授权**。

## 一、阅读方式定义

- 精读
  - 含义：逐条核对章节内每一条约束，改动必须落在其边界内
  - 算读完：能逐条说出哪些约束影响本次改动
- 对照读
  - 含义：同一字段 / 行为必须前后端两侧同时读，单边读完不算
  - 算读完：能说明该字段在两端的语义一致
- 查表读
  - 含义：按 key 定位到枚举 / 错误码 / 字段表，不必通读全文
  - 算读完：找到对应条目并确认语义

## 二、场景 → 技术栈（现状优先）

- HTTP 路由与参数校验
  - 本项目用：Spring MVC + Jakarta Bean Validation
  - 手册对应（仅参考，未引入）：WebFlux、springdoc-openapi、Knife4j
  - 顺手核对：`controller/OrderController.java`、`dto/Dtos.java`
- 业务主库持久化
  - 本项目用：Spring JDBC + MySQL（**无 ORM**）、Flyway 管 DDL
  - 手册对应：MyBatis-Plus / JPA / jOOQ
  - 顺手核对：`repository/TradeRepository.java`、`db/migration/*.sql`
- 缓存与限流
  - 本项目用：Redis + 自建 `RateLimiter` / `RedisRateLimiter`
  - 手册对应：Redisson、Resilience4j、Sentinel
  - 顺手核对：`common/RateLimiter.java`、`application.yml`
- 异步消息与一致性
  - 本项目用：Kafka + Outbox（`OutboxProcessor`）
  - 手册对应：RocketMQ 事务消息
  - 顺手核对：`gateway/MessagePublisher.java`、`service/OutboxProcessor.java`
- 统一异常与返回
  - 本项目用：`BizException` + `GlobalExceptionHandler` + `ApiResponse`
  - 手册对应：ProblemDetail
  - 顺手核对：`common/GlobalExceptionHandler.java`
- 身份与请求上下文
  - 本项目用：`RequestContextFilter` + `RequestContext`
  - 手册对应：Spring Security 6 / 7
  - 顺手核对：`common/RequestContextFilter.java`
- 测试
  - 本项目用：JUnit 5 + Mockito + H2
  - 手册对应：AssertJ、Testcontainers、JaCoCo
  - 顺手核对：精读 `backend-L1.md` 测试节
- 日志
  - 本项目用：SLF4J + Logback
  - 手册对应：JSON 结构化 + traceId
  - 顺手核对：沿用同目录既有写法
- 可观测
  - 本项目用：Actuator + Micrometer（Prometheus 导出，自定义计数在 `common/TradeMetrics.java`）
  - 手册对应：OTel / Grafana 看板
  - 顺手核对：`common/TradeMetrics.java`、`service/MetricsSnapshotTask.java`
- AI 能力
  - 本项目用：**未引入**
  - 手册对应：Spring AI 2.x / LangChain4j 1.x
  - 顺手核对：先读 `spring-ai.mdc` 第 0 节版本闸门

**禁止**因为「手册对应」列看起来更先进就替换「本项目用」；引入新组件必须先报告、由人决定。

## 三、场景 → 阅读清单

路径均相对仓库根。

- 改接口字段 / 参数位置 / 必填
  - 精读：`inb-docs-20261128/backend/inbound-hotel-booking-api-contract.md` §1 §2 §5 §7
  - 对照读：`inb-docs-20261128/frontend/inbound-hotel-booking-frontend-design.md` §3 §4
  - 查表读：同文档 §3 枚举、§4 错误码
- 改幂等 / 状态机 / 并发
  - 精读：`inb-docs-20261128/backend/inbound-hotel-booking-backend-design.md` §5 + `service/IdempotencyService.java`、`domain/OrderStateMachine.java`
  - 对照读：接口契约 §5 幂等字段
- 改金额 / 汇率 / 退款
  - 精读：后端方案 §7
  - 对照读：接口契约 §5 金额字段 + 前端方案 §4.1 `AmountLine`
- 改时间 / 时区 / 倒计时
  - 精读：后端方案 §6
  - 对照读：接口契约 §2 §5 + 前端方案 §3.1 `DateTimeDual`
- 改条款版本
  - 精读：后端方案 §8 + `service/TermsService.java`
  - 对照读：接口契约 §5 条款接口
- 改领域模型 / 表结构
  - 精读：后端方案 §2 §3
  - 对照读：接口契约 §5 字段层级
  - 查表读：`db/migration/` 下最新迁移
- 改核心链路
  - 精读：后端方案 §4
  - 对照读：前端方案 §4 对应页面
- URL 拼参 / token 生命周期
  - 精读：`inb-docs-20261128/url-query-params-risk-fix-report.md` §四 §五
  - 对照读：接口契约 §2 + 前端方案 §3.5 §7
  - 查表读：风控报告 §七 验收用例
- 容量 / 限流 / 压测阈值
  - 精读：后端方案 §11 + `common/RateLimiter.java`、`common/RedisRateLimiter.java`
  - 对照读：风控报告 §六
- 发布 / 灰度 / 回滚
  - 精读：后端方案 §12
  - 对照读：前端方案 §9
- 安全与合规
  - 精读：后端方案 §13 + 风控报告 §五
  - 对照读：前端方案 §7
- 查待决项 / 未定口径
  - 精读：后端方案 §14
  - 对照读：接口契约 §7
- 交付前自检
  - 精读：后端方案 §15
  - 对照读：`backend-L1.md` + 命中的 `backend-L2.md` 章节
- 方案 / 契约评审
  - 精读：`.claude/skills/fullstack-boundary-review/SKILL.md`
  - 对照读：`references/document-review-checklists.md` 后端与契约部分
  - 查表读：`references/boundary-checklist.md` 按编号
- 新项目选型 / 学通用知识
  - 精读：`inb-docs-20261128/java-backend-stack-reference.md`（**通用资料，非本仓库现状**）
- 缺依赖 / 查组件坐标 / 必要性分级
  - 精读：`skills/java-backend-dependency-selection/SKILL.md`（查表用，**不授权引入**）
  - 对照读：`skills/java-backend-dependency-selection/references/selection-workflow.md`（兼容闸门）
  - 查表读：`references/dependency-catalog.md` 按组件名检索

## 四、事实冲突时的裁决

- **源码 > 接口契约 > 技术方案 > 技术栈手册**：源码是现状事实，手册是通用参考
- 文档与源码不一致时**先报告**，禁止擅自按文档改代码，也禁止按代码改文档
- 技术方案是 v1.1 设计稿、部分口径带「待决」标记；引用待决项时必须连同「待决」状态一起说，禁止当成已定事实
- 风控报告里的 COE 链接为内网未访问，引用时标注「未复核」
