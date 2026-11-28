# 依赖选型工作流与兼容闸门

> 来源：用户提供的《Java 后端开发技术栈 Rules 文档》（收录于 2026-11-28）；本项目基线来自 `servers/pom.xml`、`application.yml`（2026-11-28 核实）。
> 本文件只做决策辅助，**不构成引入授权**。

## 一、版本兼容闸门（先过这一关）

本项目基线：Java **17** / Spring Boot **3.2.5** / Maven / MySQL + Redis + Kafka。

| 检查项 | 本项目约束 | 判定动作 |
|---|---|---|
| Spring Boot 大版本 | 3.2.5，禁止升 4.x | 组件要求 Boot 3.4+ / 4.x → 标「不兼容」，禁止引入 |
| JDK | 17 | 要求 Java 21+ → 标「不兼容」 |
| 命名空间 | `jakarta.*` | 引入含 `javax.*` 的包 → 标「不兼容」 |
| Spring Security | 6.x 线 | 7.x → 标「不兼容」 |
| Jackson | 2.x 线 | 3.x → 标「不兼容」 |
| Spring AI | 未引入；1.0+ 需 Boot 3.4+ | 标「不兼容」，转 `rules/spring-ai.mdc` 第 0 节报告 |
| 父 POM | 由 Spring Boot parent 管版本 | 禁止手工改父 POM 或覆盖 dependencyManagement 版本 |

**步骤**：查组件官方 release notes 或 starter 文档 → 记录支持矩阵 → 判定兼容 / 不兼容 / 待核实 → 不兼容直接淘汰，待核实不得进入实现。

## 二、本项目已覆盖能力（禁止重复引入）

| 能力 | 现状 | 原文档候选（不要因分级高就装） |
|---|---|---|
| Web | Spring MVC | Undertow、WebFlux / Reactor Netty、gRPC、CXF |
| 持久化 | Spring JDBC + MySQL | MyBatis、MyBatis-Plus、JPA / Hibernate、MongoDB、ShardingSphere |
| 连接池 | HikariCP（Boot 默认） | Druid |
| 缓存 | Redis | Caffeine、Ehcache、Redisson |
| 消息 | Kafka + Outbox | RabbitMQ、RocketMQ、Spring Cloud Stream |
| 限流 | 自建 `RateLimiter` / `RedisRateLimiter` | Resilience4j、Sentinel |
| 异常返回 | `BizException` + `GlobalExceptionHandler` + `ApiResponse` | ProblemDetail（Boot 3 原生，但本项目未用） |
| 测试 | JUnit 5 + Mockito + H2 | AssertJ、Testcontainers、JaCoCo、REST Assured |
| 可观测 | Actuator + Micrometer + Prometheus 导出 | Grafana、Loki / ELK、SkyWalking、Zipkin |
| DDL 版本 | Flyway + `db/migration/` | Liquibase |
| 接口文档 | 接口契约 Markdown | springdoc-openapi、Knife4j |
| 工具 | — | Lombok、MapStruct（确需再评） |

## 三、原文档中待核实的条目

以下为原文档标注，但截至 2026-11-28 未经逐一验证；引用必须标「待核实」，不得直接当事实：

- `mockito-inline:5.12.0`：原文档自己注明 Spring Boot 3.2+ 已合并进 Mockito 核心，通常无需单独引入。
- `mapstruct 1.6.0.Beta2`：Beta 版本，引入前核对当期稳定版。
- `springdoc-openapi-starter-webmvc-ui:2.6.0`：需核对与 Boot 3.2.5 的兼容矩阵。
- `mybatis-plus-spring-boot3-starter:3.5.7`：Boot 3 线坐标，版本需核对当期 release notes。
- `sentinel-core:1.8.7`、`druid-spring-boot-starter:1.2.23`、`xxl-job-core:2.4.1`：版本号均来自原文档，未验证。
- 所有「典型大小」（jar / Docker 镜像）为原文档近似值，未在本机实测。
- Docker / apt / brew 命令未在 macOS 本地逐一执行，标「未在本机验证」。

## 四、三阶段选型清单（原文档附录，通用参考）

### MVP / 原型（P0）

Spring Boot Starter Web、数据库驱动、HikariCP（默认）、JUnit 5 + Mockito、Maven / Gradle、SLF4J + Logback、Actuator + Micrometer Prometheus、Git。

→ 本项目均已覆盖。

### 正式上线前（P1）

Flyway 或 Liquibase、Redis + Spring Data Redis、Kafka 或 RabbitMQ、SpringDoc OpenAPI、Docker + Compose、结构化日志、Resilience4j 或 Sentinel、Testcontainers、JaCoCo。

→ 本项目已覆盖 Flyway / Redis / Kafka；其余需先评审，不得自动补齐。

### 规模化运营（P2）

Elasticsearch / MongoDB、Nacos / Apollo、Nacos + Dubbo、SkyWalking / Zipkin、Seata、XXL-Job / Quartz、国密、GraphQL。

→ 全部未引入；仅在任务明确要求且过兼容闸门后进入评审。

## 五、选型结论输出模板

```
## 结论
（一句话：用 / 不用，理由）

## 候选对比
| 组件 | 必要性分级 | 兼容状态 | 引入代价 | 证据来源 |

## 本项目现状
（已有能力 / 重复引入风险，引用 servers/pom.xml 具体配置）

## 待人工决策
- 是否允许新增依赖：
- 版本与来源：
- 回滚方案：

## 待核实项
（版本号、体积、兼容性等，逐条标注来源与日期）
```

## 六、审计命令

```bash
mvn -q -f servers/pom.xml dependency:tree
mvn -q -f servers/pom.xml compile && mvn -q -f servers/pom.xml test
```

审计口径：发现冗余传递依赖只报告，禁止在选型任务里顺手删改 POM。

## 七、来源

- 通用清单来源：用户提供的《Java 后端开发技术栈 Rules 文档》（收录于 2026-11-28），完整内容见 `dependency-catalog.md`。
- 本项目基线来源：`servers/pom.xml`、`application.yml`（2026-11-28 核实）。
