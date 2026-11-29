# 前端技术栈与阅读规则（场景路由）

> 这是**路由规则**，不是硬约束清单：告诉 Agent 遇到某类任务时，用哪种技术栈、读哪份文档的哪一章。硬约束仍以 `frontend-L1.md` / `frontend-L2.md` 为准。
> 端基线：v1 仅 **H5**，React 18 + TypeScript + Vite + TanStack Query + React Router + CSS Modules + 本地翻译 SDK；最低支持版本 `h5.3.0.0`（前端方案 v1.0，2026-11-27，状态：设计稿待评审）。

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

## 二、场景 → 技术栈

### 边界声明

- 通用《Java 后端技术栈参考手册》明确**不覆盖前端与移动端**
- 前端技术栈的权威来源只有 `inb-docs-20261128/frontend/inbound-hotel-booking-frontend-design.md` 与接口契约文档
- **禁止**拿后端手册给前端选型

### 场景对照

- 数据请求与缓存
  - 本项目用：TanStack Query + fetch 封装
  - 关键约束：ETag / 304 直接用缓存；`staleTime` 10s；退款轮询 10 分钟后停
- 路由
  - 本项目用：React Router
  - 关键约束：四页面；切页 abort 旧请求
- 酒店列表
  - 本项目用：`useHotels` + `HotelListPage`
  - 关键约束：只读；`staleTime` 5min；总价取服务端 `total`，禁止前端乘算
- 样式与 RTL
  - 本项目用：CSS Modules + 逻辑属性
  - 关键约束：`margin-inline-start` 等，禁止物理方向硬编码
- 多语言
  - 本项目用：本地翻译 SDK + React 适配层 + `zh-CN.ts`（中文单源）+ `en-US.ts`（英文语言包，已落地 2026-11-29）
  - 关键约束：中文是唯一内容源；翻译只发生在渲染层；SDK 按 i18n key 查语言包同步直出（零 FOUC），缺词降级中文；`setTranslationSdk(createLocalTranslationSdk({ 'en-US': en }))` 在 `main.tsx` 注入
- 金额展示
  - 本项目用：`AmountLine`
  - 关键约束：固定「符号 + 小数位 + 空格 + 货币代码」，禁止 `toLocaleString`
- 双时区时间
  - 本项目用：`DateTimeDual`
  - 关键约束：只从绝对时间戳转换，IANA tzdb 处理 DST；新增日期计算用 dayjs（IANA 时区名，禁固定偏移）
- 写操作幂等
  - 本项目用：`X-Idempotency-Key`
  - 关键约束：同一业务意图复用；写请求禁止自动重试
- 动态内容翻译
  - 本项目用：`MutationObserver` + `useLayoutEffect` 重扫
  - 关键约束：高频区域禁用 `data-translate`；必须防死循环
- 埋点
  - 本项目用：`telemetry/events.ts`
  - 关键约束：不含证件号、姓名、金额明文
- 交易页选型 / 组件契约 / 金额与状态规范
  - 本项目用：`frontend-transaction-standards.md`
  - 关键约束：只写 L1/L2 未覆盖的增量，已覆盖项只引用；大版本升级须人工拍板

### 端范围

- v1 仅 H5；App / 小程序 / MRN / 鸿蒙不复用本方案
- 后续复用时差异逻辑按端隔离、分别灰度观测
- **禁止**「一端需要、全端生效」

## 三、场景 → 阅读清单

路径均相对仓库根。

- 改翻译链路 / 文案表 / SDK
  - 精读：前端方案 §2（多语言架构，核心）
  - 对照读：接口契约 §6 文案映射约定 + 后端方案 §8（条款例外）
- 改 header 注入 / 请求封装 / 幂等 key
  - 精读：前端方案 §3
  - 对照读：接口契约 §2 §5 + `inb-docs-20261128/url-query-params-risk-fix-report.md` §四
- 改取值来源 / 缓存 / 账号切换
  - 精读：前端方案 §3.5
  - 对照读：风控报告 §三 §五
  - 查表读：前端方案 §8 验收用例
- 改页面行为
  - 精读：前端方案 §4（对应页面）
  - 对照读：接口契约 §5 对应接口
  - 查表读：接口契约 §3 枚举、§4 错误码
- 改排版 / 多语言视觉回归
  - 精读：前端方案 §5
  - 查表读：前端方案 §10 交付检查清单
- 改埋点
  - 精读：前端方案 §6
- 改安全
  - 精读：前端方案 §7 + 风控报告 §五
  - 对照读：后端方案 §13
- 改测试
  - 精读：前端方案 §8
  - 查表读：前端方案 §10
- 灰度 / 回滚
  - 精读：前端方案 §9
  - 对照读：后端方案 §12
- 跨端契约变更
  - 精读：接口契约 §1 §2 §5 §7
  - 对照读：后端方案 §2 §4 + `.claude/skills/fullstack-boundary-review/SKILL.md`
- 交付前自检
  - 精读：前端方案 §10
  - 对照读：`frontend-L1.md` + 命中的 `frontend-L2.md` 章节
- 新增交易页 / 退款两页 / 抽交易组件
  - 精读：`frontend-transaction-standards.md` §4.1 §4.2
  - 对照读：前端方案 §4 对应页面 + 接口契约 §5
  - 查表读：`frontend-transaction-standards.md` §4.2 组件契约
- 改金额 / 价格明细 / 退款试算
  - 精读：`frontend-L1.md` FE-L1-04~07
  - 对照读：接口契约 §3.5 金额明细 + 前端方案 §4
- 改状态派生 / 操作按钮显隐
  - 精读：`frontend-L1.md` FE-L1-16
  - 对照读：接口契约 §3.3 订单状态、§4 错误码
- 改包体 / 性能 / a11y
  - 精读：`frontend-transaction-standards.md` §五
  - 对照读：前端方案 §10
- 边界归属争议 / 单点归因
  - 精读：`.claude/skills/fullstack-boundary-review/SKILL.md` 模式 B
  - 对照读：`references/incidents/`、`references/case-library.md`
  - 查表读：`references/boundary-checklist.md` 按编号

## 四、事实冲突时的裁决

- 接口契约 > 前端方案 > 后端技术方案；前端方案与接口契约矛盾时，按契约实现并报告矛盾
- 前端方案状态为「设计稿待评审」，引用其中的数值（`staleTime` 10s、URL 2 KB、轮询 10 分钟）必须标注来源为该方案，禁止当成线上既定事实
- 风控报告中的 COE 链接为内网未访问，引用时标注「未复核」；报告里对同一事故的通道描述不一致处已标「待核实」，禁止替用户选版本
- 前端没有源码可核对时明确标注「未做代码级验证」，禁止虚构文件路径或行号
- `frontend-transaction-standards.md` 中的「参考目标」不是本项目现状：与 L1 / L2 冲突时以 L1 > L2 > 该文件为准，且不得以「参考规则这么写」为由升级依赖
