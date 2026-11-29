# 三条 COE 复盘与 URL 拼参 / 取参风控整改报告

> 日期：2026-11-27
> 事实来源：用户提供的分析文本（含三条内网 COE 链接）。本次未访问内网 COE 页面，未读取源码；行号与问题描述均引自原文。证据边界见文末。

---

## 一、结论摘要

三条 COE 指向同一类根因：**URL 被当作凭证 / 用户态的搬运通道，且缺少统一的拼参与取参约束**。

- 当前工程命中 **7 处**（P0 × 2、P1 × 3、P2 × 2），另有 1 项补充风险（保险截图 base64 走 POST body）。
- 最高优先级：**`formatUrl`**（直接影响小程序 WebView 跳转）与 **`report.ts`**（合规链路静默丢数据）。
- 整改主线：凭证不进 URL → 统一拼参 / 取参工具 → 长度预算前置 → 解析容错 → 参数单一数据源 → 缓存可失效 → 失败不静默。
- **POST 专项补充**：把 token 从 URL 挪进 body 只能规避通道类风险，**规避不了 token 来源 / 生命周期 / 结构问题，且失败更难观测**（详见第四章）。

---

## 二、三条 COE 的共性

| COE | 事故 | 根因类型 |
|---|---|---|
| [263202](https://coe.mws.sankuai.com/detail/263202) | 开票 webview 跳转失败 | 凭证（全量 token）拼进 URL，长度超限，微信识别失败 |
| [278048](https://coe.mws.sankuai.com/detail/278048) | 综提单页「优惠校验失败」，176 笔错误订单 | 前置页缓存的 token 拼到提单页 URL，与当前登录态不一致；页面接口与下单接口取值来源不同 |
| [278570](https://coe.mws.sankuai.com/detail/278570) | 商后台职伤详情白屏 | 手拼 query，iframe 上出现 `token=&token=xxx`，空值被 `.trim()` 抛出 |

归纳为三类问题：

1. **URL 过长**：全量凭证进入 URL，超出外部容器（微信）限制。
2. **凭证 / 用户态进 URL 且双源**：缓存态与当前态并存，页面接口与下单接口取值不一致。
3. **手拼 query 不判空、不判重、不 encode**：双 key、空值、特殊字符错位。

---

## 三、当前工程命中项明细

### P0-1 `formatUrl` 手拼全量 token（关联 263202 / 278570）

- **位置**：`material/packages/hotel-submit-stay-gift/src/utils.ts:5-14`（`formatUrl`）；调用点 `index.tsx:100`、`components/GiveGiftModal/index.tsx:23`
- **机理**：`userid=${userId}&token=${token}` 手拼；token 未 encode（含 `+` / `=` 会错位）、未判空（可拼出 `token=undefined`）、未判重（URL 已带 token 则出现两个 token）、无长度控制。微信小程序跳转时外层还会整体 `encodeURIComponent` 再包一层，长度约膨胀 3 倍（估算值，待核实）；`couponListJumpUrl` 本身较长时即为 263202 的复现路径。MRN 端 WebView 走同一函数。
- **影响**：跳转失败；鉴权失败；H5 可能取到空 token（取决于 H5 取参实现，待核实）。
- **建议动作**：移除 URL 中的全量 token，改一次性 code / header / cookie；接入统一 `appendQuery`；拼接前做长度预算，超限降级并打点；空值跳过、同键去重。

### P0-2 回溯上报拼参未 encode 且失败静默（关联 263202 型）

- **位置**：`material/packages/hotel-submit-insurance-tying/src/utils/trace/report.ts:30-39`
- **机理**：上报 URL query 拼 `token/userId/uuid` 未 encode；token 含 `+` / `&` 时鉴权静默失败；`catch` 直接 `return false`，无打点、无重试；`ok: !!response?.data?.message` 用 `message` 判成功不可靠。
- **影响**：合规材料丢失且无法感知。
- **建议动作**：凭证改 header，query 只用短 ID；统一 encode；成功判定改用 code / status；失败独立打点 + error code + 有限重试。

### P1-1 `InsuranceItem` 拼参缺陷 + `traceContext` 未传（关联 278570）

- **位置**：`material/packages/hotel-submit-insurance-tying/src/components/InsuredItem/index.tsx:81-96`；调用点 `index.tsx:325-339`
- **机理**：用 `url.indexOf('?')` 判断，不处理 hash 路由（`#/page` 场景参数会落进 hash）；不判重（后端模板已带同名字段则变双 key）；`params` 为空时仍拼分隔符。且当前 `index.tsx` 根本未给 `InsuranceItem` 传 `traceContext`，实际输出为 `url?`（裸问号），H5 拿不到 `sessionId`。
- **影响**：hash 路由下参数失效；双 key；双通道同 `uniqueId` 设计未生效。
- **建议动作**：补传 `traceContext`；统一 `appendQuery`（hash 在 query 之后）；空参数不拼分隔符。

### P1-2 用户态缓存绑定在 `__duo__` 引用上（关联 278048）

- **位置**：`material/packages/hotel-submit-insurance-tying/src/index.tsx:77-79`
- **机理**：`useMemo(() => __duo__.getCommonParams().userInfo, [__duo__])`：token 被缓存，多账号切换后若 `__duo__` 引用不变（框架实例复用）就不重算。
- **影响**：轻则 401 丢材料；重则截图（含姓名、证件号）记到别人名下。
- **建议动作**：缓存绑定 `userId` + 过期时间；账号切换事件强刷；token 只允许一个来源，禁止「URL 优先、用户态兜底」。

### P1-3 支付回跳解析 / 拼参缺陷

- **位置**：`material/packages/hotel-submit-lifecycle-logic/src/utils/payOrder.mrn.ts:19-56`、`material/packages/hotel-submit-lifecycle-logic/src/utils.ts:138-174`
- **机理**：`queryParse` 用 `split('=')` 只取第一段，`extra_data` 为 JSON / base64 含 `=` 会被截断，后续 `JSON.parse(extra_data)` 抛错；`parseUrl` 不处理 hash；`transBizData` 手拼 `key=value` 未 encode，值含 `&` / `#` 污染后续参数；query 为空时拼出 `baseUrl?`。
- **影响**：回跳解析失败、参数污染、业务中断。
- **建议动作**：统一 `parseQuery` / `appendQuery`：按首个 `=` 切分（`indexOf` + `slice`），`decodeURIComponent` 包 try-catch，hash 在 query 之后处理。

### P2 通用工具同样存在截断与解码异常

- **位置**：`material/packages/hotel-submit-room-detail/src/utils.ts:4-15`、`material/packages/hotel-submit-preview-logic/src/report.ts:96-112`
- **机理**：`split('=')` 截断；`decodeURIComponent` 无 try-catch，遇 `%` 抛 `URIError` 中断逻辑。
- **影响**：room-detail 用其取 `goods_id / shop_id` 决定打开哪个房型，解析错即业务错误。
- **建议动作**：收敛到统一工具，禁止各包自行实现。

### 补充风险：截图 base64 走 POST body

保险截图 base64 放在 POST body，PNG 全屏无压缩、无大小校验，是「263202 超长」的 body 版本——会以 413 形式丢材料。建议在上传前压缩并设大小上限，超限走独立错误码与打点。

---

## 四、POST 入参与 token 生命周期专项

> 补充判断：POST body 能规避「链接过长、URL 日志、`+` / `=` 编码」这几类通道问题，但**规避不了 token 本身的来源、生命周期和结构问题，而且更难被发现**。历史 COE 中恰好有一条就是 body 取 token 造成的。

### 4.1 风险迁移表

| URL 传参的风险 | POST body 是否规避 | 说明 |
|---|---|---|
| 链接过长（微信识别失败、414） | ✅ 规避 | 改受 body size 限制（通常 2MB / 10MB，需确认网关实际配置），超限变 413 |
| token 进 access log / Referer / 分享链接 | ✅ 规避 | 但会被请求体日志、APM、错误上报采集，泄露面只是换了地方 |
| `+`、`&`、`=` 未 encode 导致解析错位 | ✅ 规避 | JSON 结构化传输，但要防「字符串里再套一层 query」 |
| 空值 / 重复 key（`token=&token=`） | ✅ 规避 | 结构化字段不会重复，除非服务端做了 URL 兜底 |
| **token 来源不一致（双源）** | ❌ 不规避 | 这是 COE 278048 的根因 |
| **缓存旧 token / 账号切换未刷新** | ❌ 不规避 | 145661 同族 |
| **入参结构 / 字段层级错** | ❌ 不规避，且更隐蔽 | URL 里能肉眼看出来，body 只能抓包 |
| **失败更难观测** | ❌ 恶化 | 400 / 401 不会抛 JS error，前端监控无感 |

### 4.2 历史 COE 证据

| COE | 与 POST 入参的关系 |
|---|---|
| [278048 综提单页 token 不一致导致下单失败](https://coe.mws.sankuai.com/detail/278048) | **最直接**。复盘中写明：填单页接口的 token 从请求 URL 取（App 网络库自动加，正确），下单接口的 token 从 **body** 取，而 body 里是前置团详页缓存的旧 token（错误）。同一页面两条取值来源，176 笔错误订单、7.6 小时 |
| [282670 催收平台 post 接口改造导致接口参数拼接错误](https://coe.mws.sankuai.com/detail/282670) | POST 入参从「URL 手拼 query」改成「query 对象交给 axios」，少包一层 `query` 字段 → 400。低频功能，**上线 3 个月才被发现**，灰度期间无人触发 |
| [145661 开店宝切换账号后使用错误门店验券失败](https://coe.mws.sankuai.com/detail/145661) | 账号维度的缓存上下文未清理，切换账号后仍用上一个账号的数据。与 token 缓存同族 |
| [98103 生活费 MGM GET 接口携带风控参数链接过长 414](https://coe.mws.sankuai.com/detail/98103) | GET 链接过长，与 263202 同类（反向说明 body 确实能规避这一类） |

**结论**：POST 不会重演 263202 / 278570，但**会重演 278048**——因为 278048 的问题不在传输通道，而在「token 从哪来、什么时候刷新、各接口取的是不是同一份」。

> **口径提醒（待核实）**：上一版分析称 278048 是「前置页缓存的 token 拼到提单页 URL」，本节称「页面接口从 URL 取（正确）、下单接口从 body 取旧 token」。两者对**双源根因**一致，但对**承载通道**的描述不一致；具体以 COE 复盘原文为准。

### 4.3 当前项目的混合模式判断

当前回溯上报 `report.ts:30-39` 是**混合模式**，两头的风险都占了：

- `token/userId/uuid` 在 **URL query**（未 encode）→ 263202 / 278570 的通道问题；
- 截图 base64 在 **body** → 413、请求体可能进日志；
- token 来自 `__duo__.getCommonParams().userInfo` 的 `useMemo` 缓存 → **278048 / 145661 的取值问题**；
- 失败 `catch` 直接返回 false，无 error code 打点 → 282670 式的「长期无人发现」。

也就是说：即使把 token 从 query 挪到 body，当前实现仍有两处会重演 278048（**token 缓存不刷新、无失败观测**）。

### 4.4 POST / token 生命周期规矩

1. **token 只走 header**（`Authorization` / `X-Token`），query 和 body 都不放；body 只放业务数据。
2. **单一取值来源**：所有接口（查询、截图上报、下单）统一调 `getAuth()` 取当前用户态，禁止「URL 优先、body 兜底」或反过来的双源。
3. **缓存绑定身份**：token / 用户态缓存必须绑定 `userId` + 过期时间，账号切换强制失效，`sessionId` 一并重置。
4. **入参用类型约束**：POST 入参要求服务端 schema 校验，前端用 TS interface + 统一 request 封装，避免 282670 那种「少包一层」。
5. **失败可观测**：区分 401 / 403 / 400 / 413 / 超时，打独立 error code；body 不进日志，但必须能追溯 token 是否过期。
6. **大小预算**：截图上传前校验单张与总 body 体积，超限先降级（压缩 / 裁剪）再发。

## 五、要立的七条规矩

1. **凭证不进 URL**：token 只走 header / cookie / 一次性 code；URL 只放短、非敏感、可枚举的 ID。确需传递时用 code 换 token。
2. **禁止手拼 query**：统一一个 `appendQuery / parseQuery`（URL API 或 URLSearchParams），自动 encode、跳过空值、处理 hash 在 query 之后、同键去重。
3. **长度预算前置**：拼接前算总长，超阈值打点告警并降级（如小程序端只带 `sessionId` 不带 `uuid`）；跳转前调用内部 URL 校验（原文称已有 2000 字符限制规则，**规则文档链接待补**）。
4. **解析必须容错**：按第一个 `=` 切分（`indexOf` + `slice`），`decodeURIComponent` 包 try-catch，支持 `#/route?x=1`。
5. **参数单一数据源**：同一语义参数只允许一个来源（token 只从用户态取，禁止「URL 优先、用户态兜底」双源），查询 / 下单 / 上报取同一份。
6. **缓存必须可失效**：token / 用户态缓存绑定 `userId` + 过期时间，账号切换强刷；禁止跨页面用 URL 搬运用户态。
7. **空值不拼、失败不静默**：空 / undefined 一律不拼参数；拼接失败、长度超限、鉴权失败要有独立打点和 error code。

---

## 六、优先级与验收要点

| 阶段 | 改造项 | 核心交付物 | 验收要点 |
|---|---|---|---|
| P0 | `formatUrl` 移除 token 进 URL | 新 `appendQuery` + `formatUrl` 调用方改造 | 小程序 / MRN 跳转成功；URL 无全量 token；超长降级并打点 |
| P0 | `report.ts` encode + 失败可观测 | encode、成功判定、打点 / 重试 | 含 `+` `&` token 可鉴权；失败有 error code 与打点 |
| P0 | `report.ts` token 挪 header + 去 `useMemo` 缓存 | `getAuth()` 单一来源、header 透传 | query / body 均无 token；账号切换后取当前态 |
| P0 | 上报失败分类打点 | 401 / 403 / 400 / 413 / 超时独立 error code | 失败有告警，不再长期静默 |
| P1 | `InsuranceItem` 补 `traceContext` + 统一拼参 | 调用点传参、`appendQuery` 处理 hash / 去重 | H5 收到 `sessionId`；hash 路由正确；无 `url?` 裸问号 |
| P1 | 用户态缓存可失效 | 绑定 `userId` + TTL + 账号切换强刷 | 多账号切换后 token 与截图归属正确 |
| P1 | 支付回跳解析收敛 | `parseQuery` / `appendQuery` | `extra_data` 含 `=` 完整解析；无 `baseUrl?` |
| P2 | 通用解析工具收敛 | 统一工具替换各包实现 | 非法 `%` 不抛错；`goods_id / shop_id` 解析正确 |
| 补充 | 截图上传压缩与大小校验 | 上传前单张 / 总 body 体积预算 + 降级 + 错误码 | 超限压缩 / 裁剪后再发，无 413 静默丢失 |
| 补充 | POST 入参结构约束 | 服务端 schema 校验 + 前端 TS interface / 统一 request 封装 | 字段层级错误被拦截并返回明确 400 错误码 |

---

## 七、建议验收用例

| # | 输入 | 期望 |
|---|---|---|
| 1 | token 含 `+` `=` `&` | encode 后可正确取回，无参数错位 |
| 2 | URL 已带 token，再拼一次 | 仅一个 token 键，新值覆盖 |
| 3 | token 为 `undefined` / 空串 | 不拼该参数，不出现 `token=` |
| 4 | URL 带 hash：`#/page?x=1` | 新参数插在 `#` 之前 |
| 5 | `couponListJumpUrl` 较长 + 小程序外层编码 | 总长在预算内；超限降级并打点 |
| 6 | 多账号切换 | `userInfo` / token 刷新，材料归属正确 |
| 7 | `extra_data` 为含 `=` 的 base64 | 解析完整，`JSON.parse` 成功 |
| 8 | query 含孤立 `%` | 解码不抛 `URIError`，保留原值 |
| 9 | 上报鉴权失败 | 有打点、error code、有限重试 |
| 10 | `params` 为空 | 不产生裸 `?` |
| 11 | 截图 PNG 超过上限 | 压缩或拒绝，有独立错误码与提示 |
| 12 | 检查上报请求的 token 位置 | 只在 header，query 与 body 均无 |
| 13 | 账号切换后立即上报 | 取到新账号 token，`sessionId` 同步重置 |
| 14 | 查询 / 上报 / 下单各接口取 token | 都走 `getAuth()`，值一致 |
| 15 | POST 入参层级错误（如少包一层 query） | 服务端 schema 拦截，返回明确 400 错误码与打点 |
| 16 | 413 / 401 / 超时 | 各有独立 error code 与打点，不静默 |

---

## 八、证据与边界

- **事实来源**：用户提供的两份分析文本，共六条 COE 链接（263202 / 278048 / 278570 / 282670 / 145661 / 98103；均属 `coe.mws.sankuai.com` 内网，本次未访问）。其中 176 笔错误订单、7.6 小时、上线 3 个月才被发现等数字均引自原文。
- **源码未复核**：`/Users/huangsq/meituan/...` 路径在本机不存在，本报告中的文件路径、行号与缺陷描述均引自原文，未做代码级验证。
- **待核实项**：
  - 原文提到的「2000 字符限制规则」未附规则文档链接，实施前需确认具体阈值与适用端。
  - `encodeURIComponent` 外层再编码约 3 倍膨胀为估算，需按实际 URL 实测。
  - H5「取第一个 token」的行为依赖其取参实现，待核实。
  - **278048 的通道口径不一致**：第一份分析称旧 token 被拼到提单页 URL，第二份分析称页面接口从 URL 取（正确）、下单接口从 body 取旧 token（错误）。两者对「双源」根因一致，对承载通道描述不一致，以 COE 复盘原文为准。
  - POST body 的「通常 2MB / 10MB」为原文概述，需确认实际网关 / 框架配置。
- **建议性质**：第四章专项判断、第五章规矩、第六至七章优先级与验收用例为工程建议，非已验证结论。
