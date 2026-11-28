# 后端规则 · L1（无条件硬约束）

> **L1** = 任何后端任务都必须遵守，违反即不合格。只写「必须 / 禁止」，不写「建议 / 尽量」。
> 适用：本仓库 `servers/` 模块；基线 Java **17** / Spring Boot **3.2.5** / Maven（依据 `servers/pom.xml`，2026-11-27 核实）。
> 来源：原 `.claude/AGENTS.md`「必须 / 禁止」段（2026-11-27 拆分整理）。

## 版本与依赖

- **必须**以 Java 17 / Boot 3.2.5 / Maven 为准；**禁止**按 Java 25 / Boot 4 / Spring AI 2.x 的写法生成代码。
- **禁止**私自引入新依赖、改父 POM 版本或改命名空间；需要时先报告、由人决定。
- **禁止** `javax.*`（用 `jakarta.*`）、`RestTemplate` 与 Boot 2 写法。

## 分层与注入

- **必须**构造器注入，禁止 `@Autowired` 字段注入（现有 `OrderController` / `OrderService` 均为构造器注入）。
- Controller **必须**只做参数校验、路由与 Service 调用，禁止写业务逻辑或 SQL。
- 身份**必须**取 `RequestContext.get().getUserId()`，禁止信任请求里传入的 `userId`。
- 网关层**必须**只做路由 / 鉴权 / 限流 / 灰度，禁止写业务逻辑。

## 异常与返回

- 业务异常**必须** `throw new BizException(ErrorCode.X)` 或 `BizException.of(...)`，交给 `GlobalExceptionHandler` 统一转 `ApiResponse.fail(...)`；禁止 catch 后返回 `null`，禁止在 Service 里自己拼错误响应。
- 返回体**必须**统一用 `ApiResponse.ok / fail`；对外 ID **必须**用 `string`；金额**必须**用「分（minor）+ 币种」成对表示，禁止浮点金额。
- 字段**必须**区分三态（未传 / 空串 / 0），禁止用 `||` 吞掉 `0` / `false`；兜底用 `??` 与显式三态 schema。

## 凭证与身份

- token / 凭证**必须**只走 header，禁止进 URL 或 body；URL 只放短、非敏感、可枚举 ID。

## 幂等、状态与时间

- 写操作**必须**走 `IdempotencyService.execute(...)`；状态变更**必须**过 `OrderStateMachine` 的 CAS 迁移，禁止直接改状态字段。
- 时间**必须**只存绝对时间戳（epoch millis）；展示时区用 `displayTz`，响应带 `X-Server-Time`；禁止在服务端下发中文展示文案（条款除外，由法务定稿并按版本固化）。

## 代码风格

- 实体**必须**慎用 `@Data`，禁止魔法值散落代码。
- **必须**保持原文件风格，只改必要部分；禁止顺手重构、重排 import、改无关缩进、加未要求的日志或 metrics。

## 测试与交付

- 新增或修改 Service 方法**必须**补 JUnit 5 + Mockito 测试，覆盖正常与异常路径；存量代码不因本次任务补测，除非任务明确要求。
- 涉及并发幂等、状态机 CAS、退款尾差、金额校验的改动**必须**有对应断言，禁止只测 happy path。
- 交付前**必须**执行 `mvn -q -f servers/pom.xml compile && mvn -q -f servers/pom.xml test` 全绿；失败就自己修，禁止把失败原样交付。
- diff **必须**只含任务相关文件，禁止重排 import 或改无关行。
