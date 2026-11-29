# 代码扫描反模式与命令

在可访问的代码根目录执行下列命令。命令只用于定位，命中不等于缺陷；需逐条阅读上下文后判定。源码不可访问时明确标注「未做代码级验证」，不得虚构路径或行号。

## 一、可直接执行的 rg 命令

```bash
# 1. 凭证进 URL / query
rg -n "token=|userid=|userId=|sessionId=|sessionid=" --glob '*.{ts,tsx,js,jsx}'

# 2. 手拼 query（字符串加 & 或 ?）
rg -n "\?.*\$|&\s*\$|\+\s*['\"]&|['\"]\?" --glob '*.{ts,tsx,js,jsx}'

# 3. split('=') 截断
rg -n "split\(['\"]=[\"']\)" --glob '*.{ts,tsx,js,jsx}'

# 4. decodeURIComponent 未包 try-catch（需人工确认上下文）
rg -n "decodeURIComponent" --glob '*.{ts,tsx,js,jsx}'

# 5. 用户态缓存 / useMemo 依赖容器引用
rg -n "useMemo\(.*getCommonParams|useMemo\(.*userInfo|\[__duo__\]" --glob '*.{ts,tsx,js,jsx}'

# 6. 静默 catch
rg -n -U "catch\s*\([^)]*\)\s*\{[^}]{0,200}return\s+false" --glob '*.{ts,tsx,js,jsx}'

# 7. || 兜底吞掉 0 / false
rg -n "\|\|\s*\d+| insuranceType\s*\|\||bizLine\s*\|\|" --glob '*.{ts,tsx,js,jsx}'

# 8. indexOf('?') 判断 query（不处理 hash）
rg -n "indexOf\(['\"]\?['\"]\)|lastIndexOf\(['\"]\?['\"]\)" --glob '*.{ts,tsx,js,jsx}'

# 9. 裸问号 / 空 params 仍拼分隔符
rg -n "\?\$\{|\?['\"]\+|\+\s*['\"]\?" --glob '*.{ts,tsx,js,jsx}'

# 10. base64 / 截图进 body 且无大小校验
rg -n "base64|toDataURL|screenshot|capture" --glob '*.{ts,tsx,js,jsx}'
```

## 二、10 类反模式

### 1. 手拼 query

```ts
const url = `${base}?userid=${userId}&token=${token}`;
```
风险：特殊字符错位、空值拼出 `token=undefined`、重复 key、无长度控制。修法：统一 `appendQuery`（encode、跳过空值、同键去重、hash 在 query 之前）。

### 2. 凭证进 URL

```ts
url = appendQuery(url, { token });  // 即使 encode 了也不该进 URL
```
风险：access log / Referer / 分享链接泄露、链接过长（263202）、被重放。修法：token 走 header，URL 只放短 ID 或一次性 code。

### 3. `split('=')` 截断

```ts
const extra = query.split('=')[1];  // base64 含 = 被截断
```
风险：`extra_data` 为 JSON / base64 时截断，`JSON.parse` 抛错。修法：`indexOf('=')` + `slice`，按首个 `=` 切分。

### 4. `decodeURIComponent` 无 try-catch

```ts
const value = decodeURIComponent(raw);  // 孤立 % 抛 URIError
```
风险：解析中断整个逻辑。修法：包 try-catch，失败保留原值并打点。

### 5. 用户态缓存绑定容器引用

```tsx
const userInfo = useMemo(() => __duo__.getCommonParams().userInfo, [__duo__]);
```
风险：账号切换后容器引用不变则不重算（278048 / 145661 同族）。修法：缓存绑定 userId + TTL，账号切换事件强刷；异步桥场景用 state + 订阅。

### 6. 静默 catch

```ts
catch (e) { return false; }
```
风险：合规材料 / 上报丢失无法感知（282670 式长期无人发现）。修法：区分 401 / 403 / 400 / 413 / 超时，独立 error code + 打点 + 有限重试。

### 7. `||` 兜底吞掉 falsy

```ts
const type = insuranceType || 168;  // insuranceType=0 也被兜底
```
风险：空值语义与默认值语义混淆。修法：用 `??`，并在 schema 中区分未传 / 传空 / 传 0。

### 8. `indexOf('?')` 不处理 hash

```ts
const sep = url.indexOf('?') >= 0 ? '&' : '?';
```
风险：`#/page` 路由下参数落进 hash，H5 取不到。修法：拆分 hash，参数插在 `#` 之前。

### 9. 空 params 仍拼分隔符

```ts
const finalUrl = url + (params.length ? '' : '?') + queryString;
```
风险：`url?` 裸问号（保险须知 H5 当前 `traceContext` 未传即属此类）。修法：queryString 为空则不拼分隔符。

### 10. 截图 base64 无预算

```ts
body: { image: canvas.toDataURL('image/png') }
```
风险：PNG 全屏无压缩、无大小校验 → 413 丢材料；是「263202 超长」的 body 版本。修法：上传前压缩 / 裁剪，校验单张与总 body 体积，超限降级并打点。

## 三、扫描结果分级

- **P0**：直接影响主链路（小程序 / MRN 跳转、下单、支付回跳）或合规静默丢数据。
- **P1**：特定场景失效（账号切换、hash 路由、双 key）或潜在串号。
- **P2**：通用工具缺陷（解析截断、解码异常），影响面广但通常不直接阻断主流程。
