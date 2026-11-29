> 存档说明：用户提供，Markdown 完整版（含参考链接）；原手册版本信息截至 2026 年 11 月。存档日期 2026-11-27。
> 用途：新项目选型、团队技术基线对齐、新人 onboarding；也可作为 AGENTS.md「技术栈」段落的素材。
> 注意：本文件是**通用参考资料**，不是本仓库的现状。本仓库真实版本与约束见 `.claude/AGENTS.md`。

# AI 时代 Java 后端服务常用技术栈清单

> 版本信息截至 **2026 年 11 月**。本文用于新项目选型、团队技术基线对齐与新人 onboarding，覆盖传统后端分层、云原生治理、AI 应用栈以及 AI 编码协作工具链。所有具体小版本以各项目官方 release notes 与仓库 README 为准。

---

## 一、文档目的与适用范围

本文档回答两个问题：

1. 用 Java 编写一个后端服务时，哪些技术栈是常用且值得优先掌握的；
2. 在 AI 时代，这些技术栈之上新增了哪些层。

清单按「运行与框架 → 数据 → 消息与治理 → 安全与接口 → 测试质量 → 可观测运维 → AI 应用 → AI 协作」自底向上组织，既可作为选型对照表，也可直接作为 `AGENTS.md` 中「技术栈」段落的素材。

**适用对象**：Java 后端初学者至中高级工程师、需要统一技术基线的团队、准备把大模型能力接入现有业务系统的开发者。

**不覆盖**：算法训练、前端与移动端技术栈。

---

## 二、版本基线与兼容性红线

技术栈清单必须先钉版本。Java 生态在 2022—2026 年间经历了命名空间、序列化、安全框架与观测体系的四轮切换，版本不匹配是老教程代码编译不过的首要原因。

| 项目 | 推荐（新项目） | 保守（存量 / 教学） | 说明 |
| --- | --- | --- | --- |
| JDK | Java 25 LTS | Java 21 LTS / Java 17 LTS | Java 25 于 2025-09 GA，为当前最新 LTS；虚拟线程 carrier pinning 修复（JEP 491）自 JDK 24 起生效 |
| Spring Boot | 4.x（Spring Framework 7） | 3.5.x | Boot 3.x 最低 Java 17；Boot 4.x 最低 Java 17、官方推荐 Java 25 |
| 构建工具 | Maven 3.9+ / Gradle 8+ | Maven | 企业后端与招聘市场仍以 Maven 为主；多模块与构建速度敏感场景可评估 Gradle |
| 命名空间 | `jakarta.*` | `jakarta.*` | Boot 3 起全面切换，`javax.*` 代码需迁移，这是 2.x → 3.x 最大的破坏性变更 |
| JSON 序列化 | Jackson 3（Boot 4 线） | Jackson 2 | 升级时需核对包名、类名与配置属性，不可照抄旧教程 |
| 安全框架 | Spring Security 7 | Spring Security 6 | 与 Boot 大版本对齐，OAuth2 / JWT 配置写法有差异 |
| 链路追踪 | Micrometer Tracing + OpenTelemetry | Micrometer Tracing | Spring Cloud Sleuth 已由 Micrometer Tracing 取代，手写 MDC 传 traceId 不再推荐 |
| AI 框架 | Spring AI 2.x / LangChain4j 1.x | Spring AI 1.x | 迭代极快，API 变化频繁，必须以当期官方文档为准 |

---

## 三、分层总览

| 层次 | 主要职责 | 常用组件 |
| --- | --- | --- |
| 运行与框架 | 语言运行时、依赖注入、Web 容器 | JDK、Spring Framework、Spring Boot、Maven / Gradle |
| Web 与接口 | HTTP 路由、校验、文档 | Spring MVC / WebFlux、Bean Validation、springdoc-openapi |
| 数据层 | 持久化、缓存、检索 | MySQL / PostgreSQL、MyBatis-Plus / JPA / jOOQ、Redis、Elasticsearch、向量库 |
| 消息与集成 | 异步解耦、削峰、事件驱动 | Kafka、RocketMQ、RabbitMQ、Spring Integration |
| 微服务治理 | 注册发现、网关、容错、事务 | Nacos、Spring Cloud Gateway、OpenFeign、Resilience4j / Sentinel、Seata |
| 安全与接口 | 认证授权、统一异常、对象映射 | Spring Security、OAuth2 / JWT、MapStruct、ProblemDetail |
| 测试与质量 | 自动化验证与静态检查 | JUnit 5、Mockito、AssertJ、Testcontainers、JaCoCo、SonarQube |
| 可观测与运维 | 指标、日志、追踪、交付 | Actuator、Micrometer、OpenTelemetry、Prometheus + Grafana、Docker / K8s |
| AI 应用 | 模型接入、RAG、Agent 编排 | Spring AI、LangChain4j、向量库、Ollama / vLLM、MCP |
| AI 协作 | 给编码 Agent 的上下文与约束 | AGENTS.md、`.mdc` rules、SKILL.md skills、MCP Server |

---

## 四、数据层

| 类别 | 常用选型 | 典型用途与备注 |
| --- | --- | --- |
| 关系数据库 | MySQL 8 / PostgreSQL | 业务主库；若计划用 pgvector 做 RAG，PostgreSQL 可少引入一套组件 |
| ORM / 持久层 | MyBatis-Plus、Spring Data JPA、jOOQ | 国内项目以 MyBatis-Plus 为主；复杂多表 SQL 建议写 XML，类型安全 SQL 可用 jOOQ |
| 数据库迁移 | Flyway、Liquibase | DDL 版本化并纳入 CI，禁止手工改生产库结构 |
| 连接池 | HikariCP | Spring Boot 默认实现，重点核对最大连接数与超时 |
| 缓存 | Redis（Spring Cache / Redisson） | 热点数据、分布式锁、网关限流计数、会话与对话记忆 |
| 搜索 | Elasticsearch / OpenSearch | 全文检索、商品搜索、日志检索 |
| 向量库 | pgvector、Milvus、Qdrant、Redis、Elasticsearch | RAG 检索；小规模优先 pgvector，避免过早引入独立向量数据库 |
| 对象存储 | MinIO、S3 兼容对象存储 | 图片、附件与 RAG 原始文档（PDF / Markdown） |

---

## 五、消息、微服务治理与安全

| 能力 | 常用组件 | 备注 |
| --- | --- | --- |
| 消息队列 | Kafka、RocketMQ、RabbitMQ | 事务消息选 RocketMQ；日志流与大数据管道选 Kafka；轻量解耦可用 RabbitMQ |
| 注册与配置 | Nacos | 国内主流，替代 Eureka + Spring Cloud Config + Bus 组合 |
| API 网关 | Spring Cloud Gateway（外层可加 Nginx） | 路由、鉴权、限流、灰度统一收口；网关层不写业务逻辑 |
| 服务调用 | OpenFeign + LoadBalancer / Dubbo | 内部高频、性能敏感调用可考虑 Dubbo 或 gRPC |
| 限流与熔断 | Resilience4j（新项目倾向）、Sentinel | Gateway 的 `RequestRateLimiter` 常基于 Redis 令牌桶，阈值必须由压测得出 |
| 分布式事务 | Seata、基于 MQ 的最终一致 | 优先最终一致；每服务独立 Schema，禁止跨库 JOIN |
| 定时任务 | XXL-JOB、SchedulerX | 分片广播、失败重试、可视化调度 |
| 认证授权 | Spring Security、OAuth2 / JWT、Spring Authorization Server | 与 Boot 大版本严格对齐，避免混用旧版配置写法 |
| 接口文档 | springdoc-openapi（OpenAPI 3）、Knife4j | Controller 注解即文档，配合 CI 校验 |
| 参数与异常 | Jakarta Bean Validation、`@RestControllerAdvice` / ProblemDetail | 统一返回体、统一错误码、禁止空 catch 后返回 null |
| 对象映射与工具 | MapStruct、Hutool、Guava、Lombok | 实体慎用 `@Data`；禁止魔法值散落代码 |

---

## 六、测试、可观测与交付

| 类别 | 常用选型 | 说明 |
| --- | --- | --- |
| 单元测试 | JUnit 5 + Mockito + AssertJ | 隔离外部依赖，覆盖正常与异常两条路径 |
| 集成测试 | Spring Boot Test + Testcontainers | 启动真实 MySQL / Redis / Kafka 容器，避免「本地 H2 通过、线上 PostgreSQL 失败」 |
| 接口测试 | MockMvc / WebTestClient、RestAssured | 覆盖参数校验、权限与错误响应 |
| 覆盖率与静态检查 | JaCoCo、Checkstyle、SpotBugs、PMD、SonarQube | 与 CI 阈值联动；规约可参考《阿里巴巴 Java 开发手册》/ P3C |
| 性能压测 | JMeter、Gatling | 为限流阈值与容量评估提供实测依据 |
| 日志 | SLF4J + Logback（JSON 结构化） | 结构化输出并携带 traceId / spanId |
| 指标 | Spring Boot Actuator + Micrometer | 指标门面，类比「SLF4J 之于日志」，可切 Prometheus / OTLP 等后端 |
| 追踪 | Micrometer Tracing / OpenTelemetry Java Agent → OTLP | 由 Collector 路由到 Tempo、Jaeger、SkyWalking 等 |
| 展示与告警 | Prometheus + Grafana、Loki / ELK | 指标、日志、链路三者关联排查 |
| 部署与 CI | Docker、Kubernetes + Helm、GitHub Actions / GitLab CI | 镜像、清单、流水线全部纳入版本控制 |
| 运行时优化 | 虚拟线程（`spring.threads.virtual`）、GraalVM Native Image | 启动时间与内存收益必须按自身应用实测，不采信无测量口径的宣传性数字 |

---

## 七、AI 时代新增的技术栈

这一层是 2023 年后才成型的。对 Java 后端而言，核心价值不是训练模型，而是把大模型能力以可治理、可观测、可回滚的方式接进现有业务系统——恰好是 Java 工程化能力的主场。

| 能力 | 常用选型 | 说明 |
| --- | --- | --- |
| LLM 编排框架 | Spring AI、LangChain4j | 二选一起步：重度 Spring 栈选 Spring AI；框架中立、需频繁换模型 / 向量库选 LangChain4j |
| Agent / 工作流 | Spring AI Alibaba、AgentScope Java、Solon-AI、Google ADK Java | 区分「预定义工作流编排」与「ReAct 自主智能体」两条路线；Solon-AI 兼容 JDK 8 起，适合老系统 |
| 模型服务 | OpenAI 兼容 API、通义千问 / DeepSeek、Ollama（本地）、vLLM | 密钥与 base-url 必须外置到配置；本地 Ollama 适合零成本起步 |
| RAG 链路 | 文档解析、EmbeddingModel、向量库、Rerank、ETL Pipeline | PDF / Markdown → 切分 → 向量化 → 检索 → 重排 → 上下文注入，是面试与实战最高频的一条链路 |
| Agent 能力 | `@Tool` / Tool Calling、MCP、A2A、ChatMemory、Graph 编排 | 工具权限控制、数据脱敏、Prompt 注入防护需自行实现，框架不代劳 |
| 结构化与流式 | `.entity(Class)` / AI Services、SSE / Flux | 结构化输出由框架生成 JSON Schema；对话类接口必须支持流式返回 |
| Prompt 管理 | `resources/prompts/*.st` 模板文件、版本化 Prompt | 禁止在 Java 代码里硬编码长 Prompt，模板与代码同仓同评审 |
| AI 可观测 | Micrometer、Token 消耗 / 延迟 / 召回命中率、Langfuse | 生产必需；与原有 Actuator + Prometheus 体系打通，不要另起一套 |
| 稳定性 | 重试、限流、降级、熔断、结果缓存 | 显式配置 `spring.ai.retry` 与 `temperature` 等参数，不依赖框架默认值 |

---

## 八、AI 编码协作工具链

这是「写服务的工具」而非「服务本身」，但在 AI 时代已属于团队技术栈的一部分。三层载体可跨 Cursor、Claude Code、Codex、Copilot 等工具复用。

| 载体 | 存放位置 | 作用 |
| --- | --- | --- |
| `AGENTS.md` | 仓库根目录（可子目录嵌套） | 开放格式，给编码 Agent 的项目上下文与硬约束；就近覆盖，随 Git 提交 |
| `.mdc` rules | `.cursor/rules/` | 按 globs（如 `**/*.java`）与 `alwaysApply` 自动生效，适合编码规范与安全红线 |
| `SKILL.md` skills | `.claude/skills/` 或 `~/.claude/skills/` | 一个文件夹一个技能，YAML frontmatter + 正文，任务匹配时按需加载 |
| MCP Server | 独立进程 / 服务 | 把内部系统、数据库与工具能力以标准协议暴露给 Agent |
| 生成后自检清单 | 写在 `AGENTS.md` 内 | 列出 `mvn -q compile`、`mvn -q test` 等命令，Agent 会主动执行并自修 |

**可直接复用的现成包**：`PatrickJS/awesome-cursorrules`（规则索引）、`WorkWork7mi/cursor-rules`（中文 Spring Boot 规则集）、`renhao-wan/ai-coding-prompt`（中文 Java 后端规范提示词）、`spring-ai-community/spring-testing-skills`（Spring 测试技能包）、`jabrena/plinth`（Java 企业级 skills / agents / commands 合集）。安装前先翻 `SKILL.md`，勿无脑全量安装。

---

## 九、三套推荐组合

| 组合 | 适用场景 | 技术栈配置 |
| --- | --- | --- |
| 起步 / 学习 | 个人项目、练手、教学 Demo | Java 21 + Spring Boot 3.5 + Maven + MySQL + MyBatis-Plus + Redis + Spring AI + Ollama + pgvector |
| 企业级微服务 | 团队生产系统、多服务协作 | Java 21 / 25 + Spring Boot 3.5 / 4 + Nacos + Gateway + Kafka / RocketMQ + Resilience4j + Micrometer / OTel + K8s + Testcontainers |
| AI 原生服务 | RAG 知识库、智能体平台、AI 中台 | 上述任一底座 + Spring AI / LangChain4j + 向量库 + MCP + 工作流编排 + Prompt 版本管理 + AI 可观测 + 工具权限与数据脱敏 |

组合之间是**叠加关系而非替换关系**：先把底座的工程化做扎实，AI 层才不会变成不可维护的 Demo。

---

## 十、选型结论与避坑建议

1. 把 JDK、Spring Boot、构建工具的确切版本写在 `AGENTS.md` 第一行，这是收益最高的一条约束；版本不钉死，AI 会热情生成不兼容的新 API。
2. 从 Boot 2.x 升级必须处理 `javax.*` → `jakarta.*`；从 Boot 3 升 4 需核对 Jackson 3、Spring Security 7 与测试注解包名变化。
3. 不要照抄半年前的博客代码：AI 框架与 Spring Boot 迭代极快，一律以当期官方 samples 与 README 为准。
4. AI 应用禁止 Controller 直接调用 `ChatClient`，必须封装为 Service；密钥、base-url 与 Prompt 模板一律外置。
5. 工具方法不返回 `Mono` / `Flux`；自定义 Advisor 必须调用 `chain.nextAroundCall()` 传递调用链，禁止吞掉请求。
6. 生产环境显式配置重试与模型参数（如 `temperature`），不要依赖框架默认值；同时补齐限流、降级与结果缓存。
7. RAG 起步优先用 pgvector 复用现有 PostgreSQL，向量库不是越早独立越好。
8. 测试环境用 Testcontainers 跑真实中间件，禁止长期依赖 H2 内存库代替生产数据库。
9. 可观测性统一走 Micrometer Observation / Tracing + OTLP，SkyWalking、ELK、Prometheus 只作为部署适配器。
10. AI 生成代码必须过 `mvn -q compile && mvn -q test` 全绿并人工终审；规范条文只写「必须 / 禁止」，删除「建议 / 尽量」。

---

## 十一、参考资源索引

| 类别 | 仓库 / 站点 |
| --- | --- |
| 知识体系与路线 | `github.com/SnailClimb/JavaGuide`、`github.com/itwanger/toBeBetterJavaer`、`github.com/doocs/advanced-java` |
| 官方示例 | `github.com/spring-projects/spring-ai`、`github.com/langchain4j/langchain4j-examples`、`github.com/spring-projects/spring-ai-samples` |
| 可运行教程 | `github.com/eugenp/tutorials`、`github.com/iluwatar/java-design-patterns`、`github.com/xkcoding/spring-boot-demo` |
| 完整业务项目 | `github.com/macrozheng/mall`、`github.com/newbee-ltd/newbee-mall`、`github.com/jeecgboot/JeecgBoot` |
| 规则与技能 | `github.com/PatrickJS/awesome-cursorrules`、`github.com/WorkWork7mi/cursor-rules`、`github.com/spring-ai-community/spring-testing-skills`、`github.com/jabrena/plinth` |
| 规范与格式 | `agents.md`、`github.com/anthropics/skills`、`github.com/alibaba/p3c` |
| AI 框架 | `github.com/alibaba/spring-ai-alibaba`、`github.com/agentscope-ai/agentscope-java`、`github.com/opensolon/solon-ai` |

> 说明：上述地址用于查阅与学习，均为公开开源资源；具体 star 数、版本与维护状态会随时间变化，使用前请以仓库当前页面为准。
