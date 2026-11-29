# 前端交易页面 · 技术栈基线与增量规范

> **定位**：只写 `frontend-L1.md` / `frontend-L2.md` **尚未覆盖**的交易页增量——选型判据、选型基线、领域结构、组件契约、门槛。「代码怎么写」以 `frontend-L1.md` / `frontend-L2.md`（FE-L1-xx / FE-L2-xx 编号）为唯一真源。
> **不重复原则**：L1/L2 已有的规则一律**引用不复述**；新增条目句末标 `[新增]`，引用条目标 `[L1]` / `[L2]`。同一规则在本文件出现第二遍视为规则缺陷。
> **优先级**：任务明确要求 > `coding-constraints.md` > L1 > L2 > 本文件 > 参考材料。本文件**不得放宽**任何上游规则。
> **技术边界**：Vite + React + TypeScript 纯 CSR SPA；排除 Next.js / SSR / SSG / RN / Flutter / uni-app / 小程序。
> **版本时效**：用量数据核对日 **2026-11-29**；现状取自 `apps/h5/package.json`、`tsconfig.json`。版本号必须查官方 release。

## 〇、去重对照（先看本节，命中即去对应文件）

- 金额唯一出口 / 禁 `toLocaleString` / 固定格式 → 出处 FE-L1-05；本文件不复述
- 整数分 / 求和校验 / 禁前端算钱 → 出处 FE-L1-04 / 06 / 07；不复述
- 时间入口 / 纯日期 / 时区与倒计时 → 出处 FE-L1-08 / 09 / 10；不复述
- 写操作幂等 / 提交状态机 → 出处 FE-L1-14 / 14b；只补读接口重试口径
- 401 / 乱序 / ETag 304 / 轮询 / 缓存 key → 出处 FE-L2-14 / 15 / 16；不复述
- 错误码分支（`PENALTY_CHANGED` 等） → 出处 FE-L2-18；不复述
- 文案唯一源 / 命名参数 / 不翻译白名单 → 出处 FE-L1-01~03、FE-L2-08~11；不复述
- 逻辑属性 / 按钮自适应 / `pseudoLocale` → 出处 FE-L2-12 / 13；不复述
- 凭证与订单号不进 URL / 禁 `dangerouslySetInnerHTML` → 出处 FE-L1-11~13、30；不复述
- 最小改动 / 反过度抽象 / 反过度防御 → 出处 `coding-constraints.md`；不复述
- 目录 / pnpm 命令 / 自检命令 → 出处 `AGENTS.md`；只给交易页专属 grep
- 五页行为细则 / 验收用例 → 出处前端方案 §4 / §8 / §10；不复述

## 一、交易页的选型前提

### 1.1 五页共同特征

- 写操作密集、字段强校验、金额敏感
- 状态由后端裁决、弱网与重复提交高发
- 页面间靠 `orderId` / `refundId` 串联，刷新后必须可恢复
- 选型第一目标是**金额精度、状态权威源、写幂等、失败可恢复**，不是组件丰不丰富 `[新增]`

### 1.2 页面定位（行为细则见前端方案 §4）

- 提单页：主操作创建订单；重心大表单、金额试算、锁价倒计时、幂等提交；不做 SEO、不缓存价格与库存
- 订单详情页：主操作读 + 动作入口；重心快照一致性、状态派生按钮、时间轴；不用轮询判定支付成功
- 取消页：主操作写（不可逆）；重心政策展示、扣费试算、二次确认；不在前端算实退金额
- 退款申请页：主操作写 + 上传；重心金额输入、凭证上传；不落证件 / 银行卡明文
- 退款详情页：主操作读 + 重试入口；重心状态时间轴、金额拆分；不用前端回调判定到账

### 1.3 边界

- **禁止** Next.js / SSR / `@vitejs/plugin-ssr` `[新增]`
- **禁止**把订单数据写进 `index.html` 或构建期注入 `[新增]`

## 二、选型判据（选任何库都先过这一节）

### 2.1 五条判据与仲裁顺序

- 使用量：npm 周下载量同数量级优先；差一个数量级直接淘汰
- 社区反馈：issue 平均响应、GitHub 讨论与问答平台答案量
- 方案沉淀：能搜到现成解法与踩坑记录，而不是只有官方文档
- 包体：gzip 更小、支持按需 `import()`
- 迭代：近 12 个月发版频率，以及对 breaking change 的处理方式
- 仲裁：先用量筛掉冷门，再用包体与迭代定胜负；**单一指标不得作为选型理由**
- 数据口径：`api.npmjs.org/downloads/point/last-week/{pkg}`，每季度复验一次并写入 ADR；禁止凭印象报下载量

### 2.2 实测周下载量（2026-11-21 ~ 2026-11-27）

- 时间与格式化：date-fns 114.6M / dayjs 107.7M / luxon 56.4M / moment 48.4M
- 请求与 URL 状态：qs 261.1M / nuqs 7.6M
- 路由：react-router-dom 55.4M / @tanstack/react-router 28.1M
- 数据与客户端状态：zustand 89.3M / @tanstack/react-query 84.7M
- 表单与校验：zod 438.5M / react-hook-form 61.5M
- 测试：vitest 179.2M / @playwright/test 131.4M / jest 58.0M / msw 33.4M
- 金额运算：decimal.js 137.5M / big.js 40.5M

### 2.3 按判据得出的结论

- 时间用 **dayjs**：与 date-fns 同数量级（107.7M vs 114.6M，差约 6%），但单包 + `utc`/`timezone` 插件即覆盖格式化与时区，包体小于 `date-fns` + `@date-fns/tz` 组合
- URL 参数保持 **qs**：261.1M，比 nuqs（7.6M）高两个数量级
- 路由保持 **react-router-dom 6**：55.4M 高于 TanStack Router（28.1M），且已在用
- 查询保持 **TanStack Query**：同类别 84.7M，生态与答案量最大
- 测试保持 **Vitest**：179.2M 已反超 Jest（58.0M），且与 Vite 同源
- 本地十进制运算选 **big.js**：包体约 6KB，是 decimal.js（约 30KB）的 1/5；本仓库只需四则运算，API 足够
- 用量口径冲突：我方实测 decimal.js 137.5M > big.js 40.5M，参考材料为 big.js 35M > decimal.js 10M；因**当前不引入**，按体积优先选 big.js，真实需要时按 D-07 复核并留 ADR
- **不选** luxon（56.4M，包体显著大于 dayjs）
- **不选** moment（48.4M，已停止演进）
- **不选** nuqs / TanStack Router：用量不足以支撑「方案最多」

## 三、版本基线：现状 vs 参考目标

- 读法：`保持` = 现状即规范；`待迁移` = 需人工拍板后升级；`禁止` = 任何情况不引入

### 3.1 框架与工具链

- Node：已锁定 **22.22.2**（`.nvmrc` / `.node-version` / `.tool-versions` + 根 `engines` + `volta`）；包管理器 pnpm **12.15.0**（`packageManager`），yarn 仅锁定 **1.22.22** 作兼容占位、禁止产出 `yarn.lock`；裁决 **采用 Node 22.22.2 + pnpm 12.15.0**（2026-11-29）
- 框架：现状 React 18.3.1；目标 19.3.x；裁决 保持 18（ADR-01）
- 语言：现状 TS 5.7.2 `strict`；目标 5.9+ 加 `noUncheckedIndexedAccess`、`exactOptionalPropertyTypes`；裁决 待迁移，先补 flag 修类型
- 构建：现状 Vite 6.0.5 + `@vitejs/plugin-react` 4.3.4；目标 Vite 8.3–8.4 + plugin 6.x；裁决 保持 6（Vite 8 换 Rolldown，`build.rollupOptions` 改为 `build.rolldownOptions`，单独立项）
- 包管理：现状 pnpm workspace + 已提交 `pnpm-lock.yaml`；裁决 保持，禁止引入 npm / yarn 锁文件
- Lint：已接入 **ESLint 9 flat**（根 `eslint.config.mjs`）+ husky pre-commit（`pnpm run lint` → 失败则 `pnpm run fix` → 仍失败阻断提交）；Prettier 未接入；裁决 采用 ESLint 9 flat（2026-11-29），Prettier 待补（P1）

### 3.2 路由、状态与 URL

- 路由：现状 `react-router-dom` 6.28（Declarative）；目标 RR 8 或 TanStack Router 1.x；裁决 保持 6（ADR-02），禁止同仓混用 RR8
- URL 参数：现状 `src/pageQuery.ts`（`qs` 6.17 封装）；目标 nuqs v2 / `validateSearch`；裁决 以 pageQuery 为准（ADR-03），禁止组件内裸 `URLSearchParams`
- 服务端状态：现状 TanStack Query 5.62；裁决 一致，禁止 v6 pre-release
- 客户端状态：现状无全局 store（`useState`）；裁决 保持，订单与退款数据**禁止**进 store `[新增]`

### 3.3 时间、样式、金额与表单

- 时间库：现状 **dayjs 1.11.23** 已落地，入口 `src/lib/date.ts`（`utc` / `timezone` / `customParseFormat` 集中注册），`DateTimeDual` 已迁移；裁决 采用 dayjs（ADR-06）
- 时间库约束：时区必须传 IANA 名称（`dayjs.tz(ts, 'Asia/Shanghai')`），禁止 `utcOffset(8)` 固定偏移；入住 / 离店纯日期用 `YYYY-MM-DD` 字符串比较
- 样式：现状 CSS Modules；目标 Tailwind 4 + shadcn/ui；裁决 保持（ADR-04），禁止全量 Ant Design / MUI
- 金额出口：现状 `AmountLine`（固定格式，禁 `toLocaleString`）；目标 `Money` + `Intl`；裁决 以 AmountLine 为准（ADR-05）
- 表单：现状手写受控（`GuestForm`）；目标 RHF 7 + Zod 4（61.5M / 438.5M）；裁决 待迁移，触发条件见 FE-L2-21
- 契约类型：现状 `src/api/types.ts` 手写；目标 OpenAPI → `openapi-typescript` + Zod；裁决 待迁移，后端出 OpenAPI 后再替换

### 3.4 测试

- 现状 Vitest 3.2.7 + RTL；目标 Vitest 5 + MSW 3 + Playwright + Storybook；裁决 保持，MSW 与 Playwright（五条主链路 E2E）待补

### 3.5 升级闸门

- `待迁移` 项**禁止**在业务需求里顺手升级 `[新增]`
- 流程：提 issue → 评估破坏面与包体 → ADR → 独立 PR → 单独灰度

## 四、交易域增量（域结构与组件契约）

规则正文见 `frontend-L1.md` / `frontend-L2.md`，本节只保留 L1/L2 未覆盖的结构性约定。

### 4.1 目录与领域纯度

- 目录清单见 `AGENTS.md`；交易页组件按 `src/pages/` 组织，新增领域逻辑放 `src/domain/`
- `src/domain/` **禁止** import React / `window` / `fetch` / `import.meta`，只导出纯函数且被单测覆盖（测试要求见 FE-L1-32）`[新增]`
- 页面内联逻辑在同一页出现第 3 次才抽到 `components/` `[引用 coding-constraints]`

### 4.2 组件契约（只约束交易域组件）

- `PriceBreakdown`：契约 `lines[]` + `total` + `currency` 且校验求和；现状已抽离（2026-11-29），含 `ERROR_AMOUNT_MISMATCH` 兜底与脱敏打点
- `StatusBadge` / `StatusTimeline`：契约只读，吃服务端 `status` / `events[]`；现状页面内联待抽
- `CountdownTimer`：契约以 `serverTime` + `expireAt` 为基准，到期回调重新取数；现状缺（提单页锁价倒计时未做）
- `IdempotentButton`：契约 `scope` + `onSubmit(key)`，pending 期间禁用；现状 `CheckoutPage` 内联
- `ConfirmDialog`：契约取消 / 退款必经，文案含金额与不可逆提示；现状 `CancelPage` 内联
- `FormField`：契约统一 label / 错误 / `aria-*`；现状部分内联
- `MoneyInput`：契约输入存字符串、输出整数分、上限取 `maxRefundable`；现状缺
- `FileUploader` / `EvidencePreview`：契约压缩、类型与大小校验、进度、重试、删除、`revokeObjectURL`；现状缺
- `AsyncBoundary`：契约 Skeleton + 失败态带重试按钮，禁止只用 toast（失败态口径见 FE-L1-31）；现状骨架屏 + `ErrorBanner`
- `ActionBar` / `SafeAreaFooter`：契约只消费 `actionsFor(status)` 并处理 iOS safe-area；现状 `sticky-action` 两条均未达标

### 4.3 请求口径（唯一与参考材料的差异）

- 读接口重试**保持现状 1 次**（`api/client.ts` 的 `readRetried`）；参考规则「3 次封顶」**不采纳** `[新增]`

## 五、门槛

- 首屏 JS（gzip）：门槛 ≤ 200KB 超限 CI 失败；现状 101.49KB（2026-11-29 build）通过 `[新增]`
- 页面切换：门槛路由懒加载 + 缓存命中不闪 loading；现状 3 页同包未懒加载
- LCP / INP / CLS（p75 移动端）：门槛 ≤ 2.5s / ≤ 200ms / ≤ 0.1；现状未接 RUM，无数据 `[新增]`
- 长任务：门槛 > 50ms 必须拆分；现状未监控
- 图片：门槛显式宽高，首屏图不 lazy 且 `fetchpriority="high"`；现状暂无图片资源
- a11y：门槛键盘可达、焦点可见、对比度 ≥ 4.5:1、错误可被读出；现状表单已做 `aria-*`，未做键盘全链路 `[新增]`
- 验收口径：以 RUM 字段数据为准，**禁止**用一次 Lighthouse 跑分宣告达标；FID 已由 INP 取代，不得再作口径
- 重依赖（`big.js`、`xstate`、`browser-image-compression`）：**必须**按需 `import()`，禁止进首屏主包

## 六、交易页专属禁止（其余见 FE-L1 / FE-L2）

1. 在业务需求里顺手升级 React / Vite / 路由大版本 `[新增]`
2. `localStorage` 缓存价格、库存、订单状态、退款金额 `[新增]`

## 七、自检（命令见 AGENTS.md，这里只列交易页专属）

- [ ] 金额展示全走 `AmountLine`：`grep -rn 'toFixed\|toLocaleString' apps/h5/src`
- [ ] 操作按钮由 `actionsFor()` 派生：`grep -rn "status ===" apps/h5/src/pages`
- [ ] 金额行项求和与 `total` 有校验断言（已由 `PriceBreakdown` 实现，`price-breakdown.test` 覆盖）
- [ ] 首屏 gzip 未超 200KB，新依赖已按需加载

> 其余自检项（文案版本、埋点脱敏、类型与单测）见 L1 / L2 与 AGENTS.md。

## 八、待决项（需人工拍板，Agent 不得自行实施）

- D-01 升级 React 19.3：现状 18.3.1；建议等 `useActionState` 有明确收益再评估
- D-02 升级 Vite 8 / Rolldown：现状 6.0.5；建议与大版本窗口合并，单独立项
- D-03 引入 RHF + Zod 4：现状手写表单；建议提单 / 退款表单重构时引入，不全局改
- D-04 引入 Tailwind + shadcn/ui：现状 CSS Modules；建议维持现状，交易页定制多、迁移收益低
- D-05 引入 nuqs / TanStack Router：现状 `pageQuery.ts`（qs）；建议维持，先补运行时 schema 校验
- D-06 落地 `domain/`：现状无；建议先迁「状态派生 + 金额求和」两处
- D-07 引入十进制库：现状无（只展示服务端金额）；需要时优先 **big.js**（约 6KB），用量口径冲突见 §2.3，落库前先复核

## 九、ADR（对参考材料的显式偏离）

- ADR-01 React 18：现有 3 页按 18 实现，升级收益不抵回归面；`useActionState` / `useFormStatus` / `useOptimistic` 不可用，提交态自管
- ADR-02 React Router 6：页面参数已全部走 query（`pageQuery.ts`），升级会同时牵动路由与参数两套代码
- ADR-03 qs 替代 nuqs：`pageQuery.ts` 满足「禁止裸 `URLSearchParams`」，qs 用量 261.1M 对 7.6M；缺运行时 schema 校验，列为待补
- ADR-04 CSS Modules 替代 Tailwind：移动端交易页逻辑属性与多语言长文案适配已成型；同时禁止反向引入 AntD / MUI
- ADR-05 AmountLine 替代 Money + Intl：L1 明确固定格式且禁 `toLocaleString`（避免 ICU 版本漂移），`AmountLine` 即本项目 `Money` 实现
- ADR-06 dayjs 替代 date-fns 4 + `@date-fns/tz`：两者周下载同数量级（107.7M vs 114.6M），dayjs 单包 + 插件即覆盖格式化与时区，包体更小、答案更多；时区仍走 IANA，DST 由 tzdb 处理
- ADR-07 big.js 替代 decimal.js：本仓库只需加减乘除，big.js 约 6KB、decimal.js 约 30KB；用量维度存在口径冲突（我方实测 decimal.js 更高），因当前不引入、按包体优先，需要时按 D-07 复核

## 十、规则该写在哪（防止再次重复）

- 对所有前端任务成立 → `frontend-L1.md`
- 只在某场景触发（多语言 / 401 / 缓存 / 排版） → `frontend-L2.md`
- 仅交易页成立的选型、结构、门槛 → 本文件，并标 `[新增]`
- 仅本仓库的目录 / 命令 / 工具链 → `AGENTS.md`
- 通用编码取舍（抽象 / 防御 / 最小改动） → `coding-constraints.md`
- 判定口诀：一条规则若在 L1/L2 能站得住，就**不要**写进本文件

## 十一、来源

- 参考材料：《交易页面前端技术栈参考规则（Vite + React + TS）》，核对日 2026-11-29
- 用量数据：`api.npmjs.org/downloads/point/last-week`，区间 2026-11-21 ~ 2026-11-27
- 项目现状：`apps/h5/package.json`、`tsconfig.json`、`src/`（2026-11-29 核实）
- 上游：`inb-docs-20261128/frontend/inbound-hotel-booking-frontend-design.md`、`inb-docs-20261128/backend/inbound-hotel-booking-api-contract.md`、`frontend-L1.md`、`frontend-L2.md`
- 参考材料中的版本断言附外部链接，引用前必须重核官方 release；本文件只采纳规则形态，不转抄版本结论
