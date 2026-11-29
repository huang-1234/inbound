# 前端编码规范 · L1（强制底线，阻断合并）

> **定位**：本仓库前端**写法层**单一真源。选型看 `frontend-transaction-standards.md`，页面行为看 `inb-docs-20261128/frontend/inbound-hotel-booking-frontend-design.md`。
> **分级**：L1 = 阻断合并，违反即不合格；确需偏离必须 ADR + 负责人签字 + 补检查。L2 = 推荐默认，偏离在 PR 写一行理由。
> **技术栈口径**：按五维（用量最大 / 社区反馈最多 / 解法最多 / 包体最小 / 迭代最快）裁决。时间统一 **dayjs**，金额整数分 + `AmountLine`，HTTP 用原生 `fetch`，路由 `react-router-dom` 6，URL 参数 `qs`。
> **执行现状**：ESLint 9 flat 已接入（2026-11-29，`eslint.config.mjs` + husky pre-commit 跑 `pnpm run lint`，失败自动 `pnpm run fix`）。`no-floating-promises`、dayjs 引入限制（FE-L1-08）、`toFixed`/`toLocaleString` 提示（FE-L1-05）已由 ESLint 承担；其余仍以 `tsc --noEmit` + Vitest + grep 脚本 + CR 清单执行。标「欠账」的条目**不得新增违例**，触碰对应文件时必须补齐。

## 0. 元规则

- **FE-L1-00 编号与声明**：改动前**必须**声明命中的 `FE-L1-xx`；改动后**必须**执行 `pnpm build`（含 `tsc --noEmit`）与 `pnpm test` 并贴结果，禁止以「我认为通过」作为完成依据。
- **FE-L1-00b 欠账处理**：本项目标注「欠账」的规则是已知未达标项；不得扩大违例范围，改动涉及该文件时**必须**补齐。
- **FE-L1-00c 单一出处**：同一规则只在 L1 出现一次；L2 与选型文档只引用编号，不复制正文。

## A. 内容与文案

- **FE-L1-01 文案唯一源**：所有用户可见文案**必须**来自 `src/i18n/zh-CN.ts`；**禁止**组件内硬编码中文 / 英文。检查：`grep` 中文字符串 + CR。
- **FE-L1-02 错误码映射**：接口错误**必须**按 `code` 映射中文模板并用 `params` 插值；**禁止**直接展示后端 `message`；未知 code **必须**走通用错误。检查：`codeMap` 单测 + CR。
- **FE-L1-03 插值与不翻译**：整句**必须**用命名参数插值，**禁止**字符串拼接；金额、证件号、姓名、订单号、时间数字、条款定稿、酒店中文原文**必须**标记不翻译（`translate="no"` / `data-notranslate`）。检查：组件测试 + CR。

## B. 金额与时间

- **FE-L1-04 整数分**：金额 DTO **必须**为整数最小币种单位，**禁止**「元」浮点。检查：`api/types.ts` + 单测。
- **FE-L1-05 唯一金额出口**：金额渲染**必须**只经 `AmountLine`，格式固定「符号 + 固定小数位 + 空格 + 货币代码」；**禁止** `toFixed` / `toLocaleString` / 自拼符号。检查：`grep -rn 'toFixed\|toLocaleString' apps/h5/src`。
- **FE-L1-06 求和校验**：价格明细行项之和与服务端 `total` 不一致时**必须**报错并打点，**禁止**自动修正或静默取整。已由 `components/PriceBreakdown` 落地（2026-11-29），新增价格区**必须**复用它。检查：`price-breakdown.test`。
- **FE-L1-07 禁止前端算钱**：实退金额、手续费、优惠叠加结果**禁止**由前端计算并作为提交值；**必须**用服务端返回值。检查：CR。
- **FE-L1-08 时间入口**：新增日期运算**必须**用 **dayjs**，集中在 `src/lib/date.ts`（已创建，2026-11-29）统一注册 `utc` / `timezone` 插件后导出；业务文件**禁止**直接 `import dayjs` 或自行 `dayjs.extend()`。检查：`grep -rn "from 'dayjs" apps/h5/src | grep -v lib/date.ts` 应为空。
- **FE-L1-09 纯日期**：入住日 / 离店日 / 日历格**必须**用 `YYYY-MM-DD` 字符串表达，比较按 `'day'` 粒度；**禁止**用带时区的 `Date` 或时间戳表达「哪一天」。检查：单测（跨零点 + DST）。
- **FE-L1-10 时区与倒计时**：时间戳**必须** UTC ISO 8601 传输，展示按酒店 IANA 时区；倒计时**必须**以服务端 `serverTime` + `expireAt` + `performance.now()` 偏移计算，**禁止**把 `Date.now()` 当权威时钟，**禁止**「加 8 小时」式换算。检查：单测 + CR。

## C. 凭证与请求

- **FE-L1-11 token 单一来源**：token / 用户态**必须**只从 `getAuth()` 读取，**禁止**「URL 优先、用户态兜底」或反向双源；token **必须**只走 header。检查：CR。
- **FE-L1-12 敏感参数不进 URL**：凭证、证件号、订单号明文**必须**不进 URL；URL 拼接**必须**走 `appendQuery` / `parseQuery`（自动 encode、跳过空值、同键去重、hash 在 query 之后）。检查：`url.test` + CR。
- **FE-L1-13 请求唯一出口**：所有请求**必须**经 `src/api/client.ts`（错误契约、超时、幂等键注入）；**禁止**组件内直接 `fetch`。检查：`grep -rn 'fetch(' apps/h5/src --include='*.tsx'`。
- **FE-L1-14 写操作幂等**：写操作**必须**在进入页面时生成 `X-Idempotency-Key`（UUID v4），重试 / 超时 / 刷新后**必须**复用同一个键；**禁止**换新键自动重试，**禁止**只靠按钮 `disabled` 防重；超时（结果不确定）**必须**走查询确认路径。检查：单测 + CR。
- **FE-L1-14b 提交状态机**：提交态**必须**建模为 `idle → validating → submitting → success | failure(可重试) | unknown(需查询)`；`unknown` **必须**展示「结果确认中」并引导到订单详情，**禁止**展示「提交失败请重试」；成功后**必须**跳由服务端 ID 构造的详情页，**禁止**停留原页靠本地状态假装成功。检查：组件测试 + CR。

## D. 数据与状态

- **FE-L1-15 服务端状态归属**：订单、退款等接口数据**必须**只进 TanStack Query；**禁止**塞进任何全局 store 当缓存。检查：CR。
- **FE-L1-16 状态权威源**：订单 / 退款状态**唯一权威源是服务端**；操作入口**必须**由 `actionsFor(status)` 纯函数派生，**禁止**在 JSX 写 `status === 'PAID' && <Button/>`；不允许的动作**必须**用 `can()` 提前禁用。检查：`grep -rn "status ===" apps/h5/src/pages` + CR。
- **FE-L1-17 缓存必须显式**：所有查询**必须**显式设置 `staleTime`（订单详情 10s，字典 / 政策 5min）；写操作**必须**在 `onSettled` 精确 `invalidateQueries`，**禁止**整仓失效。检查：CR + 单测。

## E. 类型与异步

- **FE-L1-18 类型严格**：`tsconfig` **必须**保持 `strict`、`noUnusedLocals`、`noUnusedParameters`、`noFallthroughCasesInSwitch`；**禁止** `any` / `as any` / `@ts-ignore` / 无说明的 `@ts-expect-error`。例外**必须**行内注释写理由与 issue。检查：`tsc --noEmit` + CR。
- **FE-L1-19 禁悬空 Promise**：异步调用**必须** `await` 或显式 `.catch()`；`void promise` 仅在已处理错误时允许。检查：CR（ESLint 接入后 `no-floating-promises`）。
- **FE-L1-20 禁吞错误**：**禁止**空 `catch`、`catch {}` 后返回默认值；失败**必须**有独立错误码与打点。检查：`grep -n catch` + CR。
- **FE-L1-21 禁断言响应**：接口响应类型**必须**来自 `src/api/types.ts`（与契约同源）；**禁止** `as SomeType` 断言 JSON。检查：CR。

## F. 依赖与包体

- **FE-L1-22 禁用清单**：新代码**禁止**引入 `moment` / `moment-timezone` / `date-fns` / `@date-fns/tz` / `luxon` / `decimal.js` / `axios` / `ky` / 全量 `lodash` / 全量 `antd` / `@mui/*` / `react-day-picker` / `Dinero.js v2`；组件库**禁止** `radix-ui` / `@radix-ui/*` 与 Base UI 并存。检查：`package.json` diff + CR。
- **FE-L1-23 平台能力优先**：能用原生（`fetch`、`Intl`、`crypto.randomUUID`、CSS）解决的**禁止**引库；第三方库只补原生缺口。检查：CR。
- **FE-L1-24 新增依赖须过五维**：新增 / 替换依赖**必须**在 PR 附五维核对（周下载 / 社区反馈 / 解法密度 / gzip 体积 / 近 12 月发版）与体积评估；**禁止**以「更新、更优雅」为由换库。检查：PR 模板必填。
- **FE-L1-25 首屏预算**：首屏 JS（gzip）**必须** ≤ 200KB；重依赖**必须**按需 `import()`。检查：`pnpm build` 产物 + CR（`size-limit` 待接入）。
  - **口径**：首屏 = `index.html` 里 `modulepreload` + `script src` 引用到的全部 JS 的 gzip 合计（不含路由懒加载 chunk）。
  - **落地**（2026-11-29 实测，从 152.0KB 降到 71.0KB）：
    1. **路由级懒加载**：`App.tsx` 用 `React.lazy` 拆四个页面，`Suspense` 包住 `Routes`；
    2. **React 固定进 entry**：`vite.config.ts` 的 `manualChunks` 把 `node_modules/react` + `scheduler` 固定为 `react-vendor`，
       否则 Rollup 会把它切成异步 chunk，首屏反而多一轮网络往返；
    3. **顶层设置项用原生控件**：顶栏语言/时区是纯设置项，用原生 `<select>`（体积 0，移动端直接调起系统 picker），
       **不占用** Base UI `Select` 的 44.5KB gzip；Base UI `Select` 只留给业务表单（证件类型 / 国籍 / 签发国）；
    4. **URL 参数用原生 `URLSearchParams`**：`qs` 的 17.8KB gzip 换一个浏览器原生 API，不引 `nuqs`（存量口径不变）。
  - **禁止**：把重依赖留在 entry chunk 里「反正首屏用不到」——`Select` 一进 entry 就吃掉 44.5KB gzip。
- **FE-L1-25a 列表分页**：列表接口**必须**分页取数，**禁止**一次性拉全量再前端切片。
  - 游标**必须**用服务端给的 `nextOffset`，**禁止**前端按「已加载条数」自行推算——末页不满时会重复拉取或漏数据。
  - 筛选条件**必须**进 `queryKey`：条件一变 key 就变，分页自动归零，不会把上一页 offset 带到新结果上。
  - `totalCount` 与 facet 计数**必须**是全量命中数，不随分页变化；只有 `items` 是当前页。
  - 触底加载用 `IntersectionObserver` 哨兵，**禁止**用 `scroll` 事件轮询。

## G. 安全与隐私

- **FE-L1-26 结果只认服务端**：支付成功、取消成功、退款到账**必须**以后端查询或回调为准；**禁止**用前端回调、URL 回跳参数或 HTTP 200 判定。检查：CR + E2E（待补）。
- **FE-L1-27 敏感信息不落盘**：证件号、卡号、手机号、证件照片、精确定位**禁止**进入埋点、日志、URL、`localStorage`；草稿存 `sessionStorage` 时 TTL ≤ 24h 且**禁止**含上述明文。检查：`telemetry/events.ts` + CR。
- **FE-L1-28 浏览器无密钥**：`VITE_` 变量会内联进产物，**禁止**在其中放商户密钥、API secret、证书、`access_token`。检查：`grep -rn 'VITE_' .env*` + CR。

## H. 组件与可访问性

- **FE-L1-29 稳定 key**：列表 `key` **必须**用稳定业务 ID，**禁止**数组下标或随机值。检查：`grep -n 'key={'` + CR。
- **FE-L1-30 禁 HTML 注入**：**禁止** `dangerouslySetInnerHTML`；用户输入**必须**按纯文本渲染。检查：`grep -rn dangerouslySetInnerHTML`。
- **FE-L1-31 表单可访问性**：每个字段**必须**有可见 `<label>`、`aria-invalid`、`aria-describedby`；错误**必须**能被屏幕阅读器读出；核心流程键盘可达、对比度 ≥ 4.5:1。检查：组件测试 + CR。

## I. 交付

- **FE-L1-32 逻辑必须有测试**：金额、时间、状态派生、幂等、URL 解析的新增或修改**必须**有单测；测试**必须**有断言，禁止为凑数写空测试。检查：`pnpm test`。
- **FE-L1-33 交付门禁**：PR 前**必须**跑通 `pnpm build` 与 `pnpm test` 并贴结果；失败自行修复，不得原样交付。检查：CI / 人工核对。
- **FE-L1-34 受保护文件**：`api/client.ts`、`api/types.ts`、`components/AmountLine*`、`pageQuery.ts`、`i18n/zh-CN.ts`、`.claude/rules/` 的改动**必须**人工审批。检查：CODEOWNERS / CR。

## J. 组件库与样式

- **FE-L1-35 组件库唯一出口**：交互与表单原语**必须**走 `@base-ui/react`，且**只能**在 `src/ui/**` 内 import；业务文件（`pages` / `components`）**禁止**直接 import `@base-ui/react/*`，只从 `src/ui` 导入。细则见 `frontend-ui-baseui.md`。检查：`grep -rn "@base-ui/react" apps/h5/src | grep -v '^apps/h5/src/ui/'` 应为空。
- **FE-L1-36 全局样式白名单**：`styles/global.css` **只允许**中性 reset、`#root { isolation: isolate }`、`body { position: relative }`；**禁止** `button {}` / `input {}` 这类带视觉决策的元素选择器。检查：`grep -n` 元素选择器 + CR。
- **FE-L1-37 双语文案同步**：`zh-CN.ts` 新增 / 修改词条**必须**同步补 `en-US.ts`（`Record<TranslationKey, string>` 编译期强制全覆盖）；英文占位符 `{xxx}` 集合必须与中文一致（`test/i18n-en.test.ts` 双重校验）。翻译走 SDK 词条级链路（`translateKey`），**禁止**在组件里手写 `lang === 'en' ? ... : ...` 分支；展示语言经 localStorage 持久化（`display.lang`）。检查：`pnpm test` + CR。

## K. 与上游规则的关系

- 本文件只写「怎么写」；「选什么库」见 `frontend-transaction-standards.md`，「页面行为」见前端方案 §4。
- 冲突裁决：任务明确要求 > `coding-constraints.md` > 本文件 > L2 > 既有代码风格。
- 本文件**不得**被 L2 或选型文档放宽；确需例外走 ADR 并在 PR 标注。
