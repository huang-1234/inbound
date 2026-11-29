# 前端组件库规则（Base UI + CSS Modules）

> **定位**：`src/ui/` 与 `styles/global.css` 的唯一真源。选型看 `frontend-transaction-standards.md`，写法看 `frontend-L1.md` / `frontend-L2.md`。
> **结论**：交互与表单原语统一用 **`@base-ui/react` 1.9.x**（unstyled），样式继续 **CSS Modules**（ADR-04 不变）；业务只认 `src/ui/` 出口。
> **版本时效**：2026-11-29。Base UI 约每月一个 minor，升级前跑体积与键盘回归。

## 一、分层（缺一层就会退化成 21 处散落样式）

- 业务组件（`components/`、`pages/`）→ 只 import `src/ui/`
- `src/ui/` → **唯一允许** import `@base-ui/react/*` 的地方，每个文件只包一个原语
- `@base-ui/react/*` → 行为、ARIA、焦点、键盘、定位（不带任何 CSS）
- 原生 DOM → 由原语渲染

- **FE-UI-01**：业务文件**禁止**直接 import `@base-ui/react/*`；只从 `src/ui` 导入。
- **FE-UI-02**：每一层只做一件事——Base UI 管行为，CSS Modules 管长相，`src/ui/` 管两者之间的契约（variant / size / loading / token）。

## 二、版本与依赖

- 已安装：`@base-ui/react@1.9.0`（2026-11-29），单包 + 子路径导入，tree-shaking 生效。
- 子路径一律 kebab-case：`/button`、`/input`、`/field`、`/select`、`/dialog`、`/alert-dialog`；**禁止**根入口全量引入。
- **禁止**与 `radix-ui` / `@radix-ui/*` 并存，也**禁止**同时引入 Ant Design / MUI（FE-L1-22）。
- `date-fns` / `@date-fns/tz` 只是 Base UI 的 **optional peer**：不安装、不 import；时间运算唯一走 `src/lib/date.ts`（dayjs）。每次升级用 `pnpm why date-fns` 复核。

### 落地状态（2026-11-29）

- 已完成：`ui/Button`（variant / size / block / 默认 `type="button"`）、`ui/Input`、`ui/Select`（含 Portal + Positioner）。
- 迁移结果：业务代码 `<button>` 0 处；文本输入全部走 `ui/Input`；`radio` / `checkbox` 仍是原生意义控件（未封）。
- 体积：首屏 gzip **110.77KB → 156.52KB（+45.7KB）→ 71.0KB**。压缩手段见 FE-L1-25（路由懒加载 + React 固定进 entry + 顶栏改原生 `select` + `qs` 换 `URLSearchParams`）。
- **`Select` 的使用边界**：`@base-ui/react/select` 单子路径 **44.5KB gzip**（含 floating-ui），
  **只许用于业务表单**（证件类型 / 国籍 / 签发国等需要键盘导航与 typeahead 的场景）。
  顶栏语言 / 时区这类**纯设置项用原生 `<select>`**——体积为 0，移动端直接调起系统 picker，体验不降反升。
  新增下拉前先算这笔账：业务表单要 Base UI，设置项不要。
- 未迁移：`CancelPage` 的确认弹层仍用 `Overlay`（它在翻译 root 内，换成 Base UI Dialog 需先解决 Portal 落在 root 外导致不翻译的问题），列为 P1。

## 三、`src/ui/` 清单（按需增，不一次铺齐）

- 已有原语：`Button`、`Input`、`Field`、`Select`、`Dialog`、`AlertDialog`、`Toast`、`Checkbox`、`Tabs`、`Tooltip`
- 无原语、纯 CSS Modules 自建：`Card`、`Tag`、`Skeleton`、`Stack`、`Divider`、`PriceCalendar`（日历仍用 dayjs 生成 6×7 格子，禁止 react-day-picker）
- 新增组件顺序：先看 Base UI 有没有原语 → 有就薄包一层 → 没有才自建。

## 四、八个高频写错点（CR 重点）

1. 组合用 **`render`** prop，不是 Radix 的 `asChild`。
2. 部件名：`Dialog.Popup`（不是 Content）、`Dialog.Backdrop`（不是 Overlay）；`Select` 必须带 `Positioner`。
3. 状态选择器是裸属性 `[data-open]` / `[data-closed]` / `[data-disabled]` / `[data-checked]`，不是 `data-state="open"`。
4. `Button` **必须**显式写 `type="submit"` 才是提交按钮（Base UI 不像原生 button 默认 submit）。
5. 链接**禁止**套 `Button`；要按钮样式就直接给 `<a>` 写 CSS。
6. 弹层的焦点陷阱、Esc、滚动锁定由库负责；业务**禁止**再写 focus trap，也**禁止**改回原生 `<dialog>`。
7. 漏 `#root { isolation: isolate }` 会导致 Portal 被局部 `z-index` 压住。
8. `className` 可传 `(state) => string`，需要按状态改样式时用它，不要在业务层拼 `data-*`。

## 五、样式边界

- `styles/global.css` **只允许**：
  - 中性 reset（`box-sizing` / `margin: 0` / `font: inherit` / 去默认边框）
  - `#root { isolation: isolate }`
  - `body { position: relative }`
- **禁止**任何带视觉决策的元素选择器，例如 `button { ... }`、`input { ... }`——它们已迁移到 `src/ui/*/*.module.css`。
- 设计 token 走 CSS 变量（`--radius-md`、`--color-primary`、`--space-*`），组件内用 `var(...)`。

## 六、迁移与验收

- 迁移顺序：Button → Input/Field → Select → Dialog/ConfirmDialog → Tag/Card/Skeleton/Toast。
- 验收口径：**改按钮圆角或加载态，只产生 `src/ui/Button/` 内 2 个文件 diff，业务页 0 diff**。
- 每次改动跑：`pnpm --filter inbound-h5 exec tsc --noEmit && pnpm test && pnpm build`，并记录首屏 gzip（≤ 200KB）。
- 键盘与 axe 回归：Dialog 焦点进入/循环/Esc/回到触发元素；Select 方向键与 typeahead。

## 七、来源

- 官方 Quick Start：https://base-ui.com/react/overview/quick-start
- 样式手册：https://base-ui.com/react/handbook/styling
- 文档索引（喂 AI）：https://base-ui.com/llms.txt
- 组件目录：https://base-ui.com/react/components/button 、`/dialog`、`/select`
- 注意：`docs.base.org` 是 Coinbase 的 Base 区块链文档，与本组件库无关。
