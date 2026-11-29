---
name: java-backend-dependency-selection
description: 用于 Java 后端技术选型与服务端开发缺少依赖时的查表参考。当需要判断「这个能力该用哪个库 / 中间件」「加什么 Maven / Gradle 坐标」「P0 / P1 / P2 必要性分级」「容器怎么起」「依赖体积与传递依赖审计」，或评估 inbound-trade-service 中新增依赖是否合规时使用。提供 10 类 50+ 组件的坐标、分级、体积与安装方式，以及版本兼容闸门与选型输出模板。触发词：技术选型、选型、加依赖、引入依赖、缺依赖、用什么库、Maven 坐标、Gradle 依赖、P0/P1/P2、依赖体积、dependency:tree、Docker 起中间件、依赖必要性评审。
agent_created: true
---

# Java Backend Dependency Selection

## Overview

把通用 Java 后端技术栈清单转成可查表、可审计的选型参考：按场景定位候选组件，核对必要性与版本兼容，再输出带证据的选型结论。

**本 skill 是参考资料，不是引入授权。** 查到的坐标、分级、Docker 命令只用于评估和沟通；真正修改 `servers/pom.xml` 前必须走 AGENTS.md 与 `rules/backend-L1.md` 的依赖闸门。

## 何时使用

- **技术选型**：新项目 / 新模块确定 Web、ORM、缓存、消息、治理、可观测、测试等组件。
- **开发缺依赖**：实现某能力时判断「已有能力够不够」「该加哪个库」。
- **依赖审计**：核对必要性分级、传递依赖体积、`mvn dependency:tree`。
- **中间件本地起环境**：查 Docker / 包管理器命令。

## 何时不用（分工）

| 需求 | 使用 |
|---|---|
| 查本项目该读哪份方案文档 / 哪章 | `rules/backend-stack-reading.md` |
| 查本项目的硬约束（必须 / 禁止） | `rules/backend-L1.md` / `rules/backend-L2.md` |
| 引入 Spring AI | `rules/spring-ai.mdc` 第 0 节版本闸门 |
| 评审方案 / 契约文档 | `skills/fullstack-boundary-review/SKILL.md` |
| 查外部生态组件与安装坐标 | **本 skill** |

## 硬红线（先读）

1. 原文档的 P0 / P1 / P2 是**通用必要性分级**，不代表本项目要装。本项目现状以 `servers/pom.xml` 为准。
2. **禁止**私自引入新依赖、改父 POM 版本或改命名空间；需要时先报告、由人决定。
3. **禁止**直接把 `references/dependency-catalog.md` 的坐标粘进 POM 就提交；必须先过版本兼容闸门（见 `references/selection-workflow.md`）。
4. 原文档所列版本与体积来自用户提供的资料（收录于 2026-11-28），**未经 Maven Central / 官方 release notes 逐一验证**；引用具体版本号必须标「待核实」或先联网核对。
5. 本项目已有等价能力时禁止重复引入：Spring JDBC（无 ORM）、Redis + 自建限流、Kafka + Outbox、Actuator + Micrometer、Flyway、JUnit 5 + Mockito + H2。先查 `servers/pom.xml` 与 `application.yml`。
6. 服务端组件优先 Docker（原文档口径），但本项目本地环境口径以 `inb-docs-20261128/backend/local-environment-setup-and-startup.md` 为准。

## 使用流程

### Step 1 — 判场景

区分「新项目选型」与「现有项目补依赖」。现有项目默认走最小改动：先确认已有能力，再谈新增。

### Step 2 — 查表定位候选

在 `references/dependency-catalog.md` 按类别或组件名检索（路径均相对仓库根）：

```bash
grep -n "缓存\|Redis\|Caffeine" .claude/skills/java-backend-dependency-selection/references/dependency-catalog.md
```

按 P0 → P1 → P2 顺序筛候选；每类只保留 1–2 个进入下一步。

### Step 3 — 过兼容闸门

加载 `references/selection-workflow.md`：核对本项目版本基线、已覆盖能力、已知过时条目，标出「兼容 / 不兼容 / 待核实」。

### Step 4 — 输出选型结论

按模板输出（见 `references/selection-workflow.md`）：候选组件 / 必要性分级 / 本项目现状 / 兼容状态 / 引入代价 / 待核实项 / 是否需人工决策。结论只输出选型意见，禁止改文件、禁止改 POM。

## 资源索引

- `references/dependency-catalog.md` — 10 类组件完整清单，含必要性分级、典型大小、Maven / Gradle 坐标与安装命令。
- `references/selection-workflow.md` — 版本兼容闸门、本项目已覆盖能力、过时条目清单、选型输出模板与审计命令。

## 事实与口径纪律

- 事实与推测分开写；关键数字带来源与日期，拿不准标「待核实」。
- 不虚构版本号、体积、star 数或兼容性结论；原文档未写的标「文档未说明」。
- 原文档的安装命令未在 macOS 本地逐一执行，引用时标「未在本机验证」。
