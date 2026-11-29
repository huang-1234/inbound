# 入境游酒店提单 / 订单详情 / 取消链路 前端技术方案

> 版本：v1.0　日期：2026-11-27　状态：设计稿（待评审）
> 场景：移动端 H5，海外游客在中国内地旅游，供给为内地酒店。
> 核心口径：**中文是唯一内容源，翻译发生在渲染层**。服务端只下发 code + 结构化参数，条款接口除外。
> 配套文档：`../backend/inbound-hotel-booking-backend-design.md`、`../backend/inbound-hotel-booking-api-contract.md`

---

## 0. 原则

1. 中文文案表是唯一内容源，SDK 只做渲染层翻译。
2. **后端不提供展示文案**，前端按 code 映射到中文模板；未知 code 走通用错误，不直接展示原始字符串。
3. 金额、证件号、姓名、订单号、时间数字、条款定稿文本、酒店中文原文一律不翻译。
4. 所有整句用命名参数插值，禁止字符串拼接（翻译后语序会变）。
5. 写操作不自动重试；重试必须复用同一个幂等 key。

---

## 1. 技术栈与目录

| 项 | 选择 | 理由 |
|---|---|---|
| 框架 | React 18 + TypeScript | 与翻译 SDK 的 DOM 冲突需要 hooks 精细控制 |
| 构建 | Vite | 构建期生成首屏预翻译产物 |
| 数据请求 | TanStack Query + fetch 封装 | ETag / 缓存 / 失效策略统一 |
| 路由 | React Router | 三页面 |
| 样式 | CSS Modules + 逻辑属性 | 为 RTL 预留，不用物理方向硬编码 |
| 翻译 | 本地 SDK（离线包）+ React 适配层 | 见 §2 |

**端范围**：v1 仅 H5，App / 小程序不复用本方案；后续复用时差异逻辑按端隔离、分别灰度观测，禁止「一端需要、全端生效」。
**最低支持版本**：`h5.3.0.0`；更老的 bundle 缺少条款勾选字段，降级为拒绝提交并引导升级。

```
src/
├─ i18n/
│  ├─ zh-CN.ts              # 唯一文案源
│  ├─ codeMap.ts            # code → 文案 key
│  ├─ translateAdapter.tsx  # SDK 集成：MutationObserver / 重扫 / 白名单
│  ├─ cache.ts              # 预翻译缓存
│  └─ pseudoLocale.ts       # 视觉回归用最长语言
├─ api/
│  ├─ client.ts             # header 注入 / 错误映射 / 幂等 key
│  ├─ orders.ts             # 接口封装
│  └─ types.ts              # 与契约文档一一对应
├─ pages/
│  ├─ CheckoutPage.tsx
│  ├─ OrderDetailPage.tsx
│  └─ CancelPage.tsx
├─ components/
│  ├─ AmountLine.tsx        # notranslate 金额组件
│  ├─ DateTimeDual.tsx      # 双时区时间组件
│  ├─ GuestForm.tsx
│  ├─ CancelPolicy.tsx
│  └─ TermsBlock.tsx
└─ telemetry/
   └─ events.ts
```

---

## 2. 多语言架构（核心）

### 2.1 渲染链路

```
接口响应 code + params + 数值/时间戳
        ↓ codeMap.ts
zh-CN.ts 中文模板（命名参数插值）
        ↓ <Trans> 叶子文本节点
SDK 在渲染层翻译 DOM 文本节点
        ↓
用户看到目标语言
```

**关键约束**：服务端返回的 `nameOriginal` / `addressOriginal` 是数据（中文原文），不是文案，允许被 SDK 翻译，但必须同时保留中文原文区块供到店出示。

### 2.2 SDK 与 React 的 DOM 冲突及解法

问题：SDK 直接改 DOM 文本节点，React 的 virtual DOM 仍认为节点内容是中文；下一次 `setState` 或 diff 会把译文覆盖回中文，或出现「翻译回来又变中文」的闪烁。

采用**组合方案**：

| 手段 | 做法 | 适用 |
|---|---|---|
| 叶子节点隔离 | 每条可翻译文案包在独立 `<span data-translate>` 内，节点内不含子元素、不含条件分支 | 所有静态文案 |
| 官方 React 适配层 | 若 SDK 提供组件/指令，优先用 `<T>` 组件形式，由适配层管理生命周期 | 首选 |
| `useLayoutEffect` 重扫 | 组件更新后同步触发翻译，避免 paint 后闪烁 | 条件渲染区域（状态、错误提示） |
| `MutationObserver` 增量 | `childList + subtree + characterData`，防抖 50ms，只处理新增/变更节点 | Toast、弹窗、动态插入 |
| 高频区域禁用 | 倒计时、价格、支付进度百分比不加 `data-translate`，用预设数值/代码渲染 | 每秒更新区域 |

**防循环**：记录 SDK 修改过的节点集合，observer 回调里跳过这些节点，避免「SDK 改 DOM → observer 触发 → 再翻译」的死循环。

**稳定 key**：条件切换的文案节点使用稳定 key，避免因 key 变化重新挂载后重复翻译。

```tsx
// translateAdapter.tsx 关键片段
useEffect(() => {
  const obs = new MutationObserver((records) => {
    const dirty = records
      .flatMap(r => [...r.addedNodes, ...(r.target instanceof Text ? [r.target] : [])])
      .filter(isEligible)          // 排除 notranslate 子树、SDK 自己改的节点
    if (dirty.length) scheduleTranslate(dirty)   // 50ms 防抖
  })
  obs.observe(root, { childList: true, subtree: true, characterData: true })
  return () => obs.disconnect()
}, [lang])
```

### 2.3 首屏中文闪现（FOUC）

1. 首屏用骨架屏，骨架高度按英文文案预留（英文通常是中文 1.5~2 倍，德语/俄语更长）。
2. **构建期预翻译产物**：对首屏 3~5 条关键文案（提单按钮、标题、取消政策提示），在构建时生成目标语言结果，随版本发布。这不是第二内容源，是中文源的构建产物。
3. 预翻译缓存：`key = hash(文案 + lang + 文案表版本)`，存 localStorage / IndexedDB；文案表版本变更自动失效。
4. 关键 CTA 在翻译完成前用预翻译结果直接渲染，不做「先中文后替换」。

### 2.4 不翻译白名单

以下节点必须加 `translate="no"` / `class="notranslate"`，并确认 SDK 真正支持该标记（部分基于 OCR 或整页截图的方案不认 DOM 标记，需在选型阶段验证）：

- 金额数字与货币代码（`¥1,234.56 CNY`）—— 用 `AmountLine` 组件统一处理
- 日期与时间的数字部分、倒计时
- 证件号、护照姓名、订单号、手机号、邮箱
- 酒店中文名/地址原文区块（`nameOriginal` / `addressOriginal`）
- 条款定稿文本（`terms.content`）
- 法律主体名称、公司名
- 表单 `input` / `textarea` 的 value（用户输入不翻译）

**金额展示红线**：禁止 `toLocaleString`。浏览器 locale 或 SDK 会把 `1,234.56` 改成 `1.234,56`（德语），数字没被「翻译」但含义变了。金额格式固定为「符号 + 固定小数位 + 空格 + 货币代码」，由 `AmountLine` 统一输出。

### 2.5 动态内容覆盖

- Toast、弹窗、表单校验提示：由 `MutationObserver` 覆盖；Portal 挂到 body 时确保在观察的 root 内。
- 前端硬编码校验提示：写进 `zh-CN.ts`，纳入翻译范围，不散落在组件里。
- 接口错误：按 `code` 映射中文模板，`params` 插值；**绝不直接展示后端返回字符串**（后端契约也不下发文案）。

### 2.6 文案插值规则

```ts
// zh-CN.ts
export const zh = {
  CANCEL_FEE_FIXED: '取消费 {amount} {currency}',
  CANCEL_FREE_DEADLINE: '{date} {time}（酒店当地时间）前可免费取消',
  REFUND_ETA: '预计 {days} 个工作日到账',
  AMOUNT_WITH_RATE: '{amount} {currency}，按 {time} 汇率锁定',
} as const;
```

错误示例：`'取消费' + amount + '元'`——翻译后语序变化会破碎。整句作为一个文本节点，参数用命名占位符。

---

## 3. 请求层设计

### 3.1 Header 注入

```ts
client.interceptors.request.use((cfg) => {
  cfg.headers['X-Display-Lang'] = lang          // 用户选定，如 en-US
  cfg.headers['X-Display-Tz'] = displayTz       // 用户显式选择，IANA
  cfg.headers['X-Client-Version'] = APP_VERSION
  cfg.headers['Authorization'] = `Bearer ${token}`
  if (isWrite(cfg)) {
    cfg.headers['X-Idempotency-Key'] = getOrCreateKey(cfg)  // 事件发生时生成，重试复用
  }
})
```

- `X-Display-Tz` 不让浏览器自动推断：代理/VPN 会改时区，用户也可能在第三国。页面提供时区选择器，默认取订单里的 `displayTz`。
- 时间在前端只从绝对时间戳转换，不做「加 8 小时」的业务计算；DST 由 IANA tzdb 处理。
- 倒计时用响应中的 `serverTime` 与本地接收时刻算偏移量校准，不直接用设备时间；偏移量每次成功响应刷新。

### 3.2 幂等 key 生命周期

1. 用户点击「提交订单 / 确认取消」瞬间生成 UUID v4，存组件 ref。
2. 同一动作的重试、断网恢复、页面返回再进入（同一次业务意图）复用该 key。
3. 请求成功后清除 ref；用户修改表单后重新生成。

### 3.3 重试与错误映射

| 场景 | 策略 |
|---|---|
| 读接口超时 | 自动重试 1 次（幂等读） |
| 写接口超时 | **不自动重试**；保持按钮禁用，提示用户用同一 key 重试 |
| `PENALTY_CHANGED` | 中断流程，回到试算页重新确认 |
| `QUOTE_EXPIRED` / `PRICE_CHANGED` | 回到询价，展示新价格 |
| `TERMS_VERSION_EXPIRED` | 重新拉条款，用户重新勾选 |
| 未知 code | 通用错误页 + `requestId` |
| 413 / 414 | 缩短输入或参数，不重试 |
| 503 / 504 | 展示重试按钮，不自动重试；写操作复用同一幂等 key |

### 3.4 缓存

- 详情页用 TanStack Query，`staleTime` 10s；上送 `If-None-Match`，304 直接用缓存。
- 退款进度轮询 5s，10 分钟后停轮询改手动刷新。
- 缓存 key 包含 `orderId + lang + displayTz`，切语言/时区时失效。

### 3.5 取值来源与 URL 拼装

- 唯一鉴权取值入口 `getAuth()`：token / 用户态只从此处读取，**禁止「URL 优先、用户态兜底」或反向双源**。
- 缓存绑定 `userId + 过期时间`；账号切换时强制失效并重置订单缓存，组件内不自行持仓。
- 401 处理链路：标记失效 → 尝试刷新 token → 有限重试 1 次 → 仍失败跳登录；不在页面里推断 token 有效性。
- 统一 `appendQuery` / `parseQuery`：自动 encode、跳过空值与 `undefined`、同键去重、hash 在 query 之前；解析按首个 `=` 切分，`decodeURIComponent` 包 try-catch，支持 `#/route?x=1`。
- 空 params 不拼裸 `?`；拼接前做长度预算（URL 上限 2 KB），超阈值打点并降级。
- **凭证、证件号、订单号明文不进 URL**；条款接口只传 `scene` / `lang` 短参数。

### 3.6 时序、乱序与卸载

- 写状态前校验 `requestId` / 订单 `version`；乱序响应直接丢弃，不覆盖较新的状态。
- 切页或参数变化时 `abort` 旧请求；组件卸载后到达的响应不写状态。
- 快速重复提交：前端防抖只是体验层，真正的防护是复用同一 `X-Idempotency-Key` 依赖后端幂等。
- 写请求超时后走**确认路径**：按 `orderId` 查详情或按幂等 key 查结果，不直接提示「失败」。
- 可选字段缺失局部降级（隐藏该区块），不整块不渲染；禁止空 `catch` 与静默 `return false`，所有失败有独立错误码与打点。

---

## 4. 页面方案

### 4.1 提单页 CheckoutPage

**表单结构**

- 联系人：`email`、`phoneIntl`（带国际区号）。
- 入住人卡片（可多张）：
  - `givenName` / `surname` **显式分栏**，各配预设文案说明，不依赖翻译后的语义猜测。
  - `docType` 选择后切换校验分支：`PASSPORT` / `HKMO_PERMIT` / `TW_PERMIT`。
  - `docNo`：`notranslate`，不做 ASCII 过滤、不自动大写、不转写；保留 `ü / ñ / Ø` 等原始字符。
  - `docExpireAt`、`nationality`、`issuingCountry`。
  - 必须填齐全部入住人（内地公安要求）。
- 所有字段校验提示走 `zh-CN.ts`。

**价格明细**

- `AmountLine` 输出：数字 + 货币代码 + 固定小数位；CNY 结算金额与 displayCurrency 展示金额并列。
- 展示汇率快照时点（时间戳），不展示「约」「大概」等翻译后易生歧义的词。
- 金额行独占整行，不与 label 同行，避免英文换行导致截断。

**取消政策与条款**

- 用 `cancelPolicy.rules` + `freeCancelDeadlineAt` 渲染：免费取消截止时间同时给出酒店当地时间（UTC+8）与用户时区时间。
- 条款定稿文本 `TermsBlock`：`notranslate`，来自服务端已审核版本；同时提供中文原文入口。
- 勾选动作记录 `version + lang`，随下单请求上送。

**重复提交防护**

- 提交后立即禁用按钮 + loading；`X-Idempotency-Key` 复用。
- `QUOTE_EXPIRED` / `PRICE_CHANGED` 不自动重试，回到询价。
- `TERMS_VERSION_EXPIRED` 重新拉条款并让用户重新确认。

### 4.2 订单详情页 OrderDetailPage

- **头部**：酒店中文名原文区块（`notranslate`）+ 可复制按钮（给前台/司机看）；若有 `nameEn` 则并列展示译名。
- **状态**：`orderStatus` → `codeMap` → 中文模板 → SDK，三级映射；不展示后端中文状态串。
- **时间**：`DateTimeDual` 组件同时展示酒店当地时间（标注 UTC+8）与用户时区时间；入住/离店各自成对展示，避免跨时区显示成不同日期引发误解。
- **金额明细**：`AmountLine`，不翻译。
- **时间线**：`timeline[].eventCode` 映射预设文案；参数插值。
- **退款降级**：`refundUnavailable = true` 时展示降级态，不影响订单主体展示。
- **客服**：`serviceLanguage.languages` / `hoursCode` 映射预设文案，明确服务语言与时段。
- **条款快照**：展示用户下单时确认的语言版本与条款版本，可查看定稿原文。

### 4.3 取消页 CancelPage

流程：`取消试算 → 二次确认 → 提交 → 退款进度`

**试算**

- 进入页面先调 `GET /orders/{id}/cancel-preview`。
- 展示罚金数字（`AmountLine`）、退款金额、免费取消截止时间（双时区）、退款到账周期 code 映射。
- 明确展示 `fxMode = ORIGINAL_AMOUNT` 的规则：原币种同额原路退回。
- 明确展示「取消后不可恢复」。

**原因与确认**

- 取消原因用前端预设枚举 code；`OTHER` 允许自填，该文本 `notranslate`。
- 二次确认弹窗必须包含三件事：不可恢复、预计到账周期、退款币种规则。
- 提交时带上 `expectedPenalty`，防止试算后跨过截止时间产生罚金变化。

**冲突处理**

- `PENALTY_CHANGED`：中断，回到试算页重新展示新罚金并重新确认，**绝不自动重试提交**。
- `REFUND_IN_PROGRESS`：跳退款进度页。
- `ORDER_STATUS_CONFLICT`：刷新详情，说明订单状态已被其他操作改变。

**退款进度**

- `GET /refunds/{id}` 轮询；`events[].eventCode` 映射预设文案。
- 到账周期按 code 展示，不写死中文句子。

---

## 5. 排版与视觉回归

| 问题 | 处理 |
|---|---|
| 英文比中文长 1.5~2 倍，德语/俄语更长 | 按钮 `min-width` + 自适应 padding，不固定宽度 |
| label 截断 | 允许换行，禁止 `text-overflow: ellipsis` 的关键字段 |
| 价格行溢出 | 金额独占整行，货币代码单独 span 且不换行 |
| Tab / 筛选项 | 横向滚动，不强制等宽 |
| 多语言回归 | 用 `pseudoLocale`（德语长文案 / 俄语西里尔）跑视觉快照，每个迭代必过 |
| RTL 预留 | 样式用 `margin-inline-start` 等逻辑属性；v1 不承诺阿拉伯语，但结构不堵死 |

---

## 6. 观测与埋点

| 事件 | 用途 |
|---|---|
| `translation_applied_duration` | 首屏翻译耗时，目标 P95 < 300ms |
| `fouc_ms` | 中文闪现时长，目标 0 |
| `untranslated_node_count` | 扫描后仍为中文的节点数，突增即查 SDK |
| `translate_error` | SDK 报错，带 lang / SDK 版本 |
| `order_submit_code` | 提交结果 code 分布，监控重复提交 |
| `penalty_changed_count` | 罚金变化次数，验证试算链路 |
| `idempotency_key_reuse_count` | 同 key 重试次数，定位网络问题 |

所有埋点不含证件号、姓名、订单金额明文。

---

## 7. 安全

1. token 存内存，refresh token 走 httpOnly cookie；不落 localStorage。
2. 前端不传 `userId`、不传价格；价格由后端询价给出。
3. 用户输入按纯文本渲染，不 `dangerouslySetInnerHTML`。
4. 证件号、护照姓名仅在表单中明文，离开表单后展示脱敏串。
5. 条款确认勾选对应服务端版本，前端不能自行跳过或伪造。
6. 错误页展示 `requestId`，不展示堆栈或原始报文。
7. 所有上报走统一网关，直连独立域名时由网关注入凭证，前端不自行拼接 token。
8. 线下 / 预发 / 线上能力差异（code 换 token、缓存清理、条款版本）逐项列出；不一致处提供兜底，不允许「只在预发可用」。

---

## 8. 测试策略

- **单测**：`codeMap` 完整性——所有后端枚举 code 必须有对应中文模板；未知 code 有兜底。
- **组件测试**：`AmountLine` 格式固定；`DateTimeDual` 在 DST 切换日正确；`notranslate` 节点不被 SDK 改写。
- **E2E**：
  - 连续点击提交 5 次，只产生 1 笔订单 / 1 笔退款。
  - 断网恢复后用同一 key 重试，返回同一订单号。
  - 取消试算跨过截止时间，返回 `PENALTY_CHANGED` 且回到试算页。
  - 姓名含 `ü / ñ / Ø` 可成功提交并原样展示。
- **多语言回归**：en-US 为主，德语伪语言做最长文案回归；确认金额、证件号未被翻译。
- **验收必过用例**：空值三态（未传 / 空串 / 0）、特殊字符姓名、重复 key、长 URL（> 2 KB）、账号切换、乱序响应、超时确认、401 刷新。
- **无障碍**：label 与 input 关联，错误提示 `aria-describedby`。

---

## 9. 灰度与回滚

- 翻译 SDK 版本与 `zh-CN.ts` 文案表版本绑定发布，一起灰度。
- 新链路挂 Horn 开关，按用户维度 1% → 10% → 100%。
- 回滚时保留上一个版本的 `codeMap`（旧客户端可能仍在用），未知 code 走通用错误兜底。
- SDK 异常时的降级：关闭自动翻译，展示中文原文 + 提示用户使用浏览器翻译；交易流程不受影响。

---

## 10. 交付检查清单

> **后端新增接口（2026-11-28）**：`GET /api/v1/orders`（当前用户订单列表，契约 §5.9）已上线到本地服务；v1 前端只有提单/详情/取消三个页面，**不消费该接口**。后续若增加订单列表页，必须重新评审分页游标、字段裁剪与文案映射，不得直接复用详情接口。

- [ ] 接口响应中无任何中文展示文案被直接渲染（条款接口除外）。
- [ ] 金额、证件号、姓名、订单号、时间数字均已加 `notranslate`。
- [ ] 金额未使用 `toLocaleString`，格式在德语 locale 下不变。
- [ ] 首屏无中文闪现；预翻译缓存命中时直接展示目标语言。
- [ ] 动态插入的 Toast / 弹窗 / 校验提示能被翻译覆盖。
- [ ] 写请求超时不自动重试，幂等 key 复用逻辑有单测。
- [ ] `PENALTY_CHANGED` 中断流程并回到试算页。
- [ ] 姓名含非 ASCII 字符可提交且原样展示。
- [ ] 双时区展示正确，DST 切换日不差一小时。
- [ ] 德语伪语言视觉回归通过，按钮与价格行无溢出。
- [ ] 埋点上报不含证件号、姓名、金额明文。
