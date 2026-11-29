# COE 判例库

以下事故描述与数字均引自用户提供的分析文本；COE 页面属内网，未访问验证。引用时保留「引自复盘」口径，不要当作已复核事实。

**两来源对照与检索顺序**

| 来源 | 本地位置 | 条数 | 口径 |
|---|---|---|---|
| COE 平台判例 | `case-library.md`（本文件） | 6 | 有 COE 链接，复盘相对完整；均属内网，本次未访问 |
| 团队《交易线上问题汇总》2026 W1–W43 | `incidents/trade-online-issues-2026.md` | 32 | 非 COE 平台归档，含未定级问题；部分条目信息不足 |

模式 B 的「相似判例」段落按 **先 `incidents/` 再 `case-library.md`** 的顺序检索，引用时注明来源是团队周报还是 COE。两边都没有时回答「暂无同型」，不得声称检索了更大范围的问题库或编造链接。

**维护约定**：COE 平台判例 → `cases/`（本地实现为本文件 `case-library.md`，当前 6 条）；非 COE 的团队问题 / 周报 → `incidents/`。用户后续提供的新链接先核实再补入对应文件；原文片段未给出逐条周次的不补写。

**已知缺口**：时区混算、三端 API 差异、分支 / 冲突流程在三份材料中均无同型判例，遇到相关问题时直接答「暂无同型」，并将新复盘补入 `incidents/`。

## 一、六条判例

### 263202 — 开票 webview 跳转失败

- **根因类型**：容量 / 通道。凭证（全量 token）拼进 URL，长度超限，微信识别失败。
- **归属**：变更在前端（拼全量 token），但「URL 传 token」是后端接口设计默许的契约 → 复盘判前端，根因有后端一份。
- **教训**：长度预算前置；token 不进 URL；小程序外层整体 `encodeURIComponent` 会再膨胀（约 3 倍为估算，待实测）。
- **链接**：https://coe.mws.sankuai.com/detail/263202

### 278048 — 综提单页 token 不一致导致下单失败

- **根因类型**：双源 / 真相源 + 账号态缓存。
- **事实（引自复盘）**：填单页接口的 token 从请求 URL 取（App 网络库自动加，正确），下单接口的 token 从 **body** 取，而 body 里是前置团详页缓存的旧 token。同一页面两条取值来源，176 笔错误订单、7.6 小时。
- **口径差异（待核实）**：另一份分析称「前置页缓存的 token 拼到提单页 URL」。两者对双源根因一致，对承载通道描述不一致，以 COE 复盘原文为准。
- **归属**：前端为主（缓存旧 token、引入变更），后端契约不一致为次；「用了旧 token 仍被接受」不能只甩后端——会话式 token 下新旧可能都有效，需前端不缓存 + 后端从 token 推导 userId 双保险。
- **链接**：https://coe.mws.sankuai.com/detail/278048

### 278570 — 商后台职伤详情白屏

- **根因类型**：手拼 query 不判空、不判重。iframe 上出现 `token=&token=xxx`，空值被 `.trim()` 抛出。
- **归属**：纯前端实现 bug，但暴露的是「鉴权参数用 URL 传递」的契约设计问题。
- **教训**：统一 `appendQuery`（encode / 跳过空值 / 同键去重）；空串不能当有效值。
- **链接**：https://coe.mws.sankuai.com/detail/278570

### 282670 — 催收平台 post 接口改造导致参数拼接错误

- **根因类型**：契约结构 / 字段层级。POST 入参从「URL 手拼 query」改成「query 对象交给 axios」，少包一层 `query` 字段 → 400。低频功能，上线 3 个月才被发现，灰度期间无人触发。
- **归属**：契约变更方；前端 / 后端都能防，但只有契约 owner 能在变更时触发评审。
- **教训**：服务端 schema 校验 + 前端 TS interface / 统一 request 封装；契约条款落成 contract test，让字段层级错误在 CI 暴露；契约变更强制复审。
- **链接**：https://coe.mws.sankuai.com/detail/282670

### 145661 — 开店宝切换账号后使用错误门店验券失败

- **根因类型**：账号维度缓存上下文未清理，切换账号后仍用上一个账号的数据。与 token 缓存同族。
- **归属**：端侧登录态所有者（Native / 账号 SDK）+ 消费方物料；物料团队不是账号切换事件的权威。
- **教训**：缓存绑定 userId + 过期时间；账号切换强制失效并重置 sessionId；业务订阅登录态变化事件。
- **链接**：https://coe.mws.sankuai.com/detail/145661

### 98103 — 生活费 MGM GET 接口携带风控参数链接过长 414

- **根因类型**：容量。GET 链接过长，与 263202 同类。
- **教训**：反向说明 body 确实能规避「链接过长」这一类，但不能规避 token 来源与生命周期问题。
- **链接**：https://coe.mws.sankuai.com/detail/98103

## 二、根因速查表

| 根因类型 | 对应 COE | 归属 | 首选防线 |
|---|---|---|---|
| 容量 / URL 过长 | 263202、98103 | 契约方默许 URL 传参 + 前端实现 | token 不进 URL；长度预算与降级 |
| 双源 / 真相源 | 278048 | 前端缓存为主 + 后端契约不一致为次 | `getAuth()` 单一来源；token 推导 userId |
| 手拼 query / 空值重复 key | 278570 | 前端实现 | 统一 `appendQuery`；空值不拼、同键去重 |
| 契约结构 / 字段层级 | 282670 | 契约变更方 | schema 校验 + contract test |
| 账号态缓存未失效 | 145661、278048 | 端侧登录态所有者 | 绑定 userId + TTL；账号切换强刷 |
| body 超长 | 保险截图 base64（补充风险） | 前端实现 | 上传前大小预算 + 压缩降级 + 错误码 |

## 三、本项目命中记录（引自用户分析，源码未复核）

源码路径 `/Users/huangsq/meituan/business/trade-hotel/duo-hotel-order-submit/material/packages/...` 在本机不存在，以下路径 / 行号均引自原文，未做代码级验证。

| 等级 | 位置 | 问题 |
|---|---|---|
| P0 | `hotel-submit-stay-gift/src/utils.ts:5-14`（`formatUrl`；调用点 `index.tsx:100`、`GiveGiftModal/index.tsx:23`） | `userid=${userId}&token=${token}` 手拼；未 encode、未判空、未判重、无长度控制；小程序外层再编码膨胀 |
| P0 | `hotel-submit-insurance-tying/src/utils/trace/report.ts:30-39` | token/userId/uuid 拼 query 未 encode；截图 base64 在 body；catch 静默返回 false；`ok` 用 message 判断 |
| P1 | `hotel-submit-insurance-tying/src/components/InsuredItem/index.tsx:81-96`（调用点 `index.tsx:325-339`） | `indexOf('?')` 不处理 hash；不判重；空 params 仍拼 `?`；`traceContext` 未传，H5 拿不到 sessionId |
| P1 | `hotel-submit-insurance-tying/src/index.tsx:77-79` | `useMemo(..., [__duo__])` 缓存用户态，账号切换不刷新 |
| P1 | `hotel-submit-lifecycle-logic/src/utils/payOrder.mrn.ts:19-56`、`src/utils.ts:138-174` | `split('=')` 截断 extra_data；hash 未处理；手拼未 encode；空 query 拼 `?` |
| P2 | `hotel-submit-room-detail/src/utils.ts:4-15`、`hotel-submit-preview-logic/src/report.ts:96-112` | 解析截断、`decodeURIComponent` 无 try-catch |
| 补充 | 保险截图上传 | PNG 全屏无压缩、无大小校验，413 丢材料 |

## 四、待核实项

- 原文提到的「2000 字符限制规则」未附规则文档链接，需确认阈值与适用端。
- 外层 `encodeURIComponent` 约 3 倍膨胀为估算，需按实际 URL 实测。
- H5「取第一个 token」的行为依赖其取参实现。
- 上报域名 / 网关是否接入统一鉴权；request 封装是否会剥离 token / userId 字段。
- 278048 的承载通道口径差异（见上）。
