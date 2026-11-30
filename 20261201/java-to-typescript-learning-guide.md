# Java → TypeScript 对比学习指南（基于 inbound-trade-service 真实代码）

> 生成时间：2026-12-01
> 数据来源：`/Users/huangshuiqing/code/mac-mini-m6/java-code/inbound/servers/src` 下 **54 个 Java 文件**（main 39 + test 15）、8047 行代码。
> 统计方法：带词边界的正则计数；所有 Java 示例均取自真实代码并标注 `文件:行号`。
> 适用对象：熟悉 JavaScript / TypeScript 的前端工程师，想按「自己已知的概念」快速读懂并写出这个 Java 项目。
> 配套文档：`java-api-mapping-cheatsheet.md`（API 对照速查）、`ide-config-cheatsheet.md`（IDEA / VSCode 配色、补全、diff、跳转）

---

## 0. 怎么读这份文档

按「学习阶段」从上往下读。每个阶段包含：

1. **Java 写法**：项目里的真实代码（带出处）
2. **TS / JS 对应写法**：你熟悉的形式
3. **差异与坑**：前端最容易按 JS 直觉写错的地方

文中标注的出现次数是**本项目实际使用频次**，用来判断哪些是重点。频次为 0 的 Java 语法（如 `while` 仅 3 次、`instanceof` 0 次）说明项目几乎不用，可以后学。

配套速查表：`java-api-mapping-cheatsheet.md`（String / 集合 / 日期 / 正则的方法对照，纯表格，写码时查）。

---

## 阶段 1：程序骨架与心智模型

### 1.1 编译与运行

| 维度 | Java（本项目） | TypeScript / JavaScript |
|---|---|---|
| 执行方式 | 源码 → 编译成 `.class` → JVM 运行 | 源码 → 浏览器 / Node 直接执行（TS 需先编译类型） |
| 入口 | `public static void main(String[] args)` | ES module 顶层代码 / 框架入口 |
| 项目出处 | `InboundTradeApplication.java:9` | — |

```java
// InboundTradeApplication.java:7-11
@SpringBootApplication
@EnableScheduling
public class InboundTradeApplication {
    public static void main(String[] args) {
        SpringApplication.run(InboundTradeApplication.class, args);
    }
}
```

**心智差异**：Java 里「类」是组织代码的最小单位，**所有可执行代码都必须在类里**（除包级声明）；JS 可以裸写函数。Java 的 `static` 方法≈挂在类上的工具函数，不能访问实例字段。

### 1.2 包与导入

| Java | TS / JS | 出处 |
|---|---|---|
| `package com.workbuddy.inbound.common;` | 目录结构 + `import` | 每个文件第 1 行 |
| `import java.util.Map;` | `import ... from '...'` | 全项目 683 次 |
| `import static ...`（本项目未用） | — | 0 次 |

Java 的 `package` 必须和目录路径严格一致；TS 的 `import` 路径是相对的或别名。

---

## 阶段 2：变量、基本类型与包装类型

### 2.1 基本类型对照

| Java 类型 | 出现次数 | TS / JS 对应 | 关键差异 |
|---|---:|---|---|
| `String` | 910 | `string` | Java String 不可变；TS string 也不可变（原语） |
| `long` | 328 | `number` / `bigint` | **Java long 是精确 64 位整数；JS number 只有 53 位安全整数** |
| `int` | 104 | `number` | Java int 32 位，溢出会回绕 |
| `boolean` | 41 | `boolean` | 一致 |
| `double` | 1 | `number` | 项目刻意不用 double 存金额 |
| `Integer` / `Long` / `Boolean` | 32 / 52 / 4 | `number \| null` 等 | 包装类型**可以为 null**，基本类型不能 |

**项目实践（重点）**：`Model.java:19-26` 明确规定——金额一律 `long`（单位分），时间一律 `long`（epoch 毫秒），对外 ID 一律 `String`。原因正是 JS 侧整数精度问题：超过 `2^53` 的 ID 在 JS 里会丢精度，所以契约要求后端下发字符串 ID。

```java
// Model.java:521-522 —— 包装类型表达「可空时间点」
private Long paidAt;   // null 表示尚未支付（唯一判据）
```

对应 TS：

```ts
interface Order {
  paidAt: number | null   // 不能用 undefined 代替 null：契约区分三态
}
```

### 2.2 final / static / var

| Java | 出现次数 | TS 对应 | 出处 |
|---|---:|---|---|
| `final` 修饰变量 | 164 | `const` | `Common.java:86-87` |
| `final` 修饰类/方法 | — | 无直接对应（禁止继承） | `Common.java:121` `public static final class Money` |
| `static` | 222 | `static` 类成员 / 模块级函数 | `Common.java:27` `public static <T> ApiResponse<T> ok(T data)` |
| `var`（局部变量类型推断） | 2 | `let` / `const` | 项目极少用 |
| `private` / `public` | — | TS `private` / `public` | `Common.java:20-22` |

**坑**：Java 的 `static final Pattern LANG`（`Common.java:177`）是「类级别的常量 + 单例」；JS 里写成模块级 `const LANG = /.../` 即可，不需要每次调用重建正则。

### 2.3 装箱 / 拆箱

```java
// HotelQueryService.java:292
starSel.contains(Integer.valueOf(o.getOptionCode()));   // String -> Integer（装箱）
```

```ts
starSel.contains(Number(o.optionCode))
```

Java 的 `Integer.valueOf()` / `Long.parseLong()`（`RequestContextFilter.java:103`）对应 JS 的 `Number()` / `parseInt()`。反向 `String.valueOf()`（项目 43 次）对应 `String(x)` 或模板字符串。

---

## 阶段 3：流程控制与运算符

| Java | 出现次数 | TS 对应 | 项目出处 |
|---|---:|---|---|
| `if / else` | 177 / 2 | `if / else` | 遍布全项目 |
| `for`（增强 for 占多数） | 41 | `for...of` | `OutboxProcessor.java:54` |
| `switch` 语句 | 7 | `switch` | `HotelQueryService.java:278` |
| `switch` 表达式（箭头语法） | 含在上面 | 无完全等价（TS switch 是语句） | `OrderStatus.java:61-71` |
| `while` | 3 | `while` | `RateLimiter.java:14` |
| `try / catch / finally` | 32 / 31 / 4 | `try / catch / finally` | `Common.java:188-189` |
| `throw` | 104 | `throw` | 全项目 |
| `continue` | 1 | `continue` | — |
| `?:` 三元 | — | `?:` | `Common.java:39` |
| `instanceof` | **0** | `instanceof` | 项目不用 |
| `??`（空合并） | **不存在于 Java** | `??` | Java 只能用三元 + null 判断 |

### 3.1 switch 表达式（Java 14+，前端最陌生）

```java
// OrderStatus.java:61-71 —— 注意是「表达式」，有返回值
public boolean canTransitionTo(OrderStatus next) {
    return switch (this) {
        case CREATED -> next == PENDING_PAY || next == CLOSED;
        case PENDING_PAY -> PENDING_PAY_NEXT.contains(next);
        default -> false;
    };
}
```

TS 里最接近的写法是对象查表（不用 switch，因为 Java 版是表达式）：

```ts
canTransitionTo(next: OrderStatus): boolean {
  return ({
    CREATED: () => next === 'PENDING_PAY' || next === 'CLOSED',
    PENDING_PAY: () => pendingPayNext.has(next),
  } as Record<string, () => boolean>)[this]?.() ?? false
}
```

**注意**：Java `switch` 表达式必须穷尽所有分支（有 `default` 或枚举全覆盖），漏掉编译不过；JS `switch` 漏掉只是走 default 或 undefined。

### 3.2 增强 for

```java
// OutboxProcessor.java:54 附近
for (Map<String, Object> event : events) { ... }
```

```ts
for (const event of events) { ... }
```

---

## 阶段 4：String（项目最高频，910 次）

Java String 方法 → JS/TS 一一映射。所有示例都有项目出处。

| Java 方法 | 次数 | JS / TS 等价 | 差异 | 项目出处 |
|---|---:|---|---|---|
| `length()` | 39 | `.length`（属性，不是方法） | **Java 是方法，JS 是属性** | `RequestContextFilter.java:140` |
| `equals(s)` | 30 | `=== s` | Java 用方法比内容，JS 用 `===` 比值；**Java `==` 比引用** | `Common.java:181` |
| `isEmpty()` | 28 | `.length === 0` | JS 无 isEmpty | `TradeRepository.java:94` |
| `isBlank()` | 21 | `.trim().length === 0` | Java 11+，判「全空白」 | `RequestContextFilter.java:113` |
| `contains(s)` | 25 | `.includes(s)` | 名称不同 | `Common.java:181` |
| `startsWith(s)` | 14 | `.startsWith(s)` | 一致 | `RequestContextFilter.java:101` |
| `matches(regex)` | 9 | `regex.test(s)` | **Java 是全串匹配**，JS `test` 是子串匹配（要加 `^...$`） | `OrderRefResolver.java:50` |
| `trim()` | 8 | `.trim()` | 一致 | `Common.java:193` |
| `substring(a, b)` | 7 | `.slice(a, b)` | Java 第二参数是**结束下标**，JS slice 同；但 Java 单参 `substring(a)` 是「从 a 到末尾」 | `Common.java:136` |
| `format(fmt, args)` | 7 | 模板字符串 / `printf` 库 | JS 无内置 | `Common.java:137` |
| `parseLong(s)` | 7 | `Number(s)` / `BigInt(s)` | 注意精度 | `RequestContextFilter.java:103` |
| `join(sep, arr)` | 6 | `arr.join(sep)` | **调用方相反**：Java 是 `String.join`，JS 是数组方法 | `Common.java:135` |
| `toUpperCase()` | 4 | `.toUpperCase()` | 一致 | — |
| `repeat(n)` | 4 | `.repeat(n)` | 一致 | `Common.java:136` 用 replace 替代 |
| `parseInt(s)` | 4 | `parseInt(s)` | 一致 | `CancelPolicyEngine.java:90` |
| `split(regex)` | 3 | `.split(regex)` | Java 参数是正则；**Java 丢弃尾部空串，JS 保留** | `RequestContextFilter.java:140` |
| `replace(a, b)` | 3 | `.replaceAll(a, b)` | **Java replace 替换全部字面量；JS replace 只替换第一个** | `Common.java:135` |
| `toLowerCase()` | 3 | `.toLowerCase()` | 一致 | — |
| `replaceAll(regex, b)` | 2 | `.replace(regex, b)` | JS 的 `replace` 才接正则且全局 | `RequestContextFilter.java:140` |
| `valueOf(x)` | 43 | `String(x)` | 静态 vs 全局函数 | `OutboxProcessor.java:61` |
| `charAt(i)` | 0（项目未用） | `[i]` | — | — |
| `indexOf(s)` | 0（项目未用） | `.indexOf(s)` | 用户提到的「index」在 Java 是 `indexOf` | — |
| `find` | **Java String 没有** | — | Java 要「找子串」用 `contains`；「找元素」用 Stream `filter().findFirst()` | — |

### 4.1 用户举例的「include / index / find」在 Java 里叫什么

| 你想要的操作（JS 直觉） | Java 真实写法 | 项目出处 |
|---|---|---|
| `str.includes('x')` | `str.contains("x")` | `Common.java:181` |
| `str.indexOf('x')` | `str.indexOf("x")`（本项目未用） | — |
| `arr.find(pred)` | `list.stream().filter(pred).findFirst().orElse(null)` | `CancelPolicyEngine.java:150-153` |
| `str.replace(a,b)`（全部） | `str.replace(a,b)`（字面量全部替换） | `Common.java:135` |
| `str.replace(/re/g,b)` | `str.replaceAll(re,b)` | `RequestContextFilter.java:140` |

### 4.2 真实片段：脱敏函数

```java
// OrderService.java:217
return docNo.substring(0, 3) + "****" + docNo.substring(docNo.length() - 2);
```

```ts
return docNo.slice(0, 3) + '****' + docNo.slice(-2)
```

---

## 阶段 5：数组与集合框架

Java 集合 → JS/TS 对照（出现次数为本项目统计）。

| Java | 次数 | JS / TS 对应 | 出处 |
|---|---:|---|---|
| `List<T>` 接口 | 123 | `T[]` / `readonly T[]` | `Model.java:57` |
| `ArrayList<T>` | 45 | `[]` | `Model.java:232` |
| `Map<K,V>` 接口 | 247 | `Map<K,V>` 或 `Record<K,V>` | `Common.java:23` |
| `HashMap<K,V>` | 76 | `new Map()` / `{}` | `Common.java:39` |
| `LinkedHashMap` | 16 | JS `Map`（**保序**） | 项目用于 JSON 字段顺序 |
| `TreeMap` | 2 | 无内置（需自己排序） | — |
| `ConcurrentHashMap` | 4 | 无对应（JS 单线程） | `RateLimiter.java:7` |
| `Set<T>` | 13 | `Set<T>` | `OrderStatus.java:44` |
| `HashSet` / `LinkedHashSet` | 6 / 6 | `new Set()` | — |
| `TreeSet` | 4 | `new Set([...].sort())` | — |
| `Deque<T>` | 2 | 数组 + `shift/push` | `RateLimiter.java:7` |
| `BigDecimal` | 34 | **无内置**，需 `decimal.js` | `Model.java:67` |
| `AtomicLong` / `AtomicInteger` | 13 / 5 | 无对应（JS 单线程） | `TradeMetrics.java` |
| `ThreadLocal<T>` | 2 | Node 用 `AsyncLocalStorage` | `Common.java:142` |

### 5.1 List 方法映射

| Java | JS / TS | 出处 |
|---|---|---|
| `list.add(x)` | `arr.push(x)` | 全项目 |
| `list.get(i)` | `arr[i]` | — |
| `list.size()` | `arr.length` | — |
| `list.isEmpty()` | `arr.length === 0` | — |
| `list.contains(x)` | `arr.includes(x)` | `OrderStatus.java:64` |
| `list.set(i, x)` | `arr[i] = x` | — |
| `Arrays.asList(a,b,c)` | `[a,b,c]` | `OrderStatus.java:44` |
| `Collections.emptyList()` | `[]` | — |
| `Collections.unmodifiableList(list)` | `Object.freeze(list)`（浅） | — |

### 5.2 Map 方法映射（重点：computeIfAbsent）

| Java | JS / TS | 出处 |
|---|---|---|
| `map.get(k)` | `map.get(k)` / `obj[k]` | 全项目 |
| `map.put(k, v)` | `map.set(k, v)` / `obj[k] = v` | 全项目 |
| `map.containsKey(k)` | `map.has(k)` / `k in obj` | — |
| `map.getOrDefault(k, d)` | `map.get(k) ?? d` | — |
| `map.computeIfAbsent(k, fn)` | `map.has(k) ? map.get(k) : (map.set(k, fn()), map.get(k))` | `RateLimiter.java:12` |
| `map.remove(k)` | `map.delete(k)` | — |
| `map.entrySet()` | `map.entries()` / `Object.entries(obj)` | — |

```java
// RateLimiter.java:12 —— 按 key 懒初始化一个滑动窗口
java.util.Deque<Long> dq = windows.computeIfAbsent(key, k -> new ConcurrentLinkedDeque<>());
```

```ts
let dq = windows.get(key)
if (!dq) { dq = []; windows.set(key, dq) }
```

### 5.3 Deque 当队列用

```java
// RateLimiter.java:13-15
synchronized (dq) {
    while (!dq.isEmpty() && now - dq.peekFirst() >= windowMillis) dq.pollFirst();
    if (dq.size() >= max) return false;
```

```ts
while (dq.length && now - dq[0] >= windowMillis) dq.shift()
if (dq.length >= max) return false
```

`peekFirst()` → `dq[0]`，`pollFirst()` → `dq.shift()`，`offerLast()` → `dq.push()`。

### 5.4 泛型

```java
// Common.java:19-23
public static class ApiResponse<T> {
    private T data;
    private Map<String, Object> params;
}
public static <T> ApiResponse<T> ok(T data) { ... }
```

```ts
interface ApiResponse<T> {
  code: string
  requestId: string
  data: T
  params: Record<string, unknown>
}
const ok = <T>(data: T): ApiResponse<T> => ({ ... })
```

**差异**：Java 泛型是**编译期擦除**（运行时拿不到 `T` 的类型）；TS 泛型同样运行时消失。两者都不能 `new T()`。Java 用 `Class<T>` 传类型令牌（本项目未用）。

---

## 阶段 6：Lambda、Comparator 与 Stream

`->` 出现 102 次 —— 这是项目里函数式写法的核心。

### 6.1 Lambda 与方法引用

| Java | TS / JS | 出处 |
|---|---|---|
| `(a, b) -> a - b` | `(a, b) => a - b` | 全项目 |
| `String::trim` | `s => s.trim()` | `HotelQueryService.java:86` |
| `Model.PolicyRule::getFeeMinor` | `r => r.feeMinor` | `CancelPolicyEngine.java:167` |
| `zoneSel::add` | `z => zoneSel.add(z)` | `HotelQueryService.java:86` |
| `Objects::nonNull` | `x => x != null` | `HotelQueryService.java:89` |
| `或者`Supplier` 无参数 lambda` | `() => value` | `CancelPolicyEngine.java:153` |

**关键差异**：Java 的 `::` 方法引用**没有 JS 等价语法**，必须展开成箭头函数。Java lambda 只能用于**函数式接口**（单抽象方法的接口），TS 里任何函数类型都行。

### 6.2 Stream 映射表

Java Stream → JS 数组链式调用（一一对应，语义几乎相同）：

| Java Stream | JS 数组方法 | 项目出处 |
|---|---|---|
| `list.stream()` | `arr`（直接用数组） | `CancelPolicyEngine.java:99` |
| `.filter(pred)` | `.filter(pred)` | `CancelPolicyEngine.java:151` |
| `.map(fn)` | `.map(fn)` | `HotelQueryService.java:86` |
| `.mapToInt(fn)` | `.map(fn)`（JS 无区分） | `CancelPolicyEngine.java:100` |
| `.forEach(fn)` | `.forEach(fn)` | `HotelQueryService.java:86` |
| `.findFirst()` | `.find()` | `CancelPolicyEngine.java:152` |
| `.max(cmp)` | `.reduce((a,b) => cmp(a,b) > 0 ? a : b)` | `CancelPolicyEngine.java:167` |
| `.min(cmp)` | 类似 max | — |
| `.anyMatch(pred)` | `.some(pred)` | — |
| `.allMatch(pred)` | `.every(pred)` | — |
| `.collect(Collectors.toList())` | 不需要（本身就是数组） | — |
| `.distinct()` | `[...new Set(arr)]` | — |
| `.sorted()` | `.sort()`（**JS 默认按字符串排**） | — |
| `.limit(n)` | `.slice(0, n)` | — |
| `.skip(n)` | `.slice(n)` | — |
| `.count()` | `.length` | — |
| `.reduce(identity, fn)` | `.reduce(fn, identity)`（**参数顺序相反**） | — |

### 6.3 真实片段：Stream + Optional

```java
// CancelPolicyEngine.java:99-101
int hours = policy.getRules().stream()
        .mapToInt(Model.PolicyRule::getBeforeHours)
        .max().orElse(-1);
```

```ts
const hours = Math.max(-1, ...policy.rules.map(r => r.beforeHours))
```

```java
// CancelPolicyEngine.java:150-162 —— findFirst + orElseGet 懒加载兜底
return policy.getRules().stream()
        .filter(r -> "FREE".equals(r.getPenaltyType()))
        .findFirst()
        .orElseGet(() -> { /* 合成一条 0 罚金规则 */ });
```

```ts
return policy.rules.find(r => r.penaltyType === 'FREE') ?? createZeroRule()
```

**Optional 映射**：Java `Optional<T>`（本项目通过 `.max()/.findFirst()` 间接使用）对应 JS 的 `?.` 和 `??`。`orElse(x)` → `?? x`，`orElseGet(fn)` → `?? fn()`（**Java 两者区别是懒/急求值，JS `??` 天然懒求值**）。

### 6.4 Comparator（前端少见）

```java
// HotelQueryService.java:300-301
Comparator<Model.HotelInfo> byPriceAsc =
        Comparator.comparingLong(Model.HotelInfo::getNightlyMinor)
                  .thenComparing(Model.HotelInfo::getHotelId);
```

```ts
const byPriceAsc = (a: HotelInfo, b: HotelInfo) =>
  a.nightlyMinor - b.nightlyMinor || a.hotelId.localeCompare(b.hotelId)
```

`Comparator.comparingLong(getter)` → `(a,b) => getter(a) - getter(b)`。
`.thenComparing(...)` → `||` 连接。
`.reversed()` → `(a,b) => comparator(b,a)`。

---

## 阶段 7：类、接口、record、enum

### 7.1 POJO / JavaBean

```java
// Model.java:489-502 —— 典型的贫血模型
public static class Order {
    private long id;
    private String orderNo;
    public long getId() { return id; }
    public void setId(long id) { this.id = id; }
}
```

```ts
interface Order {
  id: number
  orderNo: string
}
```

**差异**：Java 靠 getter/setter 控制访问（字段 `private`）；TS `interface` 只是类型契约，运行时字段全公开。Java 里 `isXxx()` 是 boolean 的 getter（`Model.java:103` `isAcceptsForeignGuest()`），TS 直接属性访问。

### 7.2 record（Java 16+，最接近 TS 的写法）

项目里 9 个 record，全部在 `Dtos.java`（外requests）和 `DetailService.java:137`（内部值对象）。

```java
// Dtos.java:15-20
public record QuoteRequest(
        @NotBlank String hotelId,
        @NotBlank String roomTypeId,
        @NotNull Long checkInAt,
        @NotNull Long checkOutAt,
        @NotNull @Min(1) Integer guestCount
) {}
```

```ts
interface QuoteRequest {
  hotelId: string
  roomTypeId: string
  checkInAt: number
  checkOutAt: number
  guestCount: number
}
// 或使用 readonly 类型表达不可变
type QuoteRequest = Readonly<{ ... }>
```

**record 自带**：不可变字段、构造器、`equals/hashCode/toString`、访问器（`hotelId()` 而非 `getHotelId()`）。TS 需要 `readonly` + 自己实现比较。

### 7.3 enum（3 个：`ErrorCode`、`OrderStatus`、`RefundStatus`）

```java
// OrderStatus.java:20-36 —— enum 可以有字段、方法、构造器
public enum OrderStatus {
    CREATED, PENDING_PAY, PAID, CONFIRMED, CANCELLING, CANCELLED, REFUND_FAILED, CLOSED;

    public boolean canTransitionTo(OrderStatus next) { ... }
}
```

TS 最接近的写法：

```ts
const OrderStatus = {
  CREATED: 'CREATED', PENDING_PAY: 'PENDING_PAY', /* ... */
} as const
type OrderStatus = typeof OrderStatus[keyof typeof OrderStatus]

function canTransitionTo(self: OrderStatus, next: OrderStatus): boolean { ... }
```

**Enum vs 字符串常量**：Java enum 是**类型安全的单例**，不能凭空造一个不存在的值；TS 的 union type 只在编译期约束，运行时字符串随便传。项目 `OrderStatus.java:45` 用 `OrderStatus.valueOf(order.getStatus())` 解析库里的字符串并 catch 异常——这是 TS 里不需要的防御。

### 7.4 interface / implements

```java
// GatewayConfig.java 等
public class DbSupplyGateway implements SupplyGateway { ... }
```

```ts
class DbSupplyGateway implements SupplyGateway { ... }
```

TS 的 `implements` 语义相同（编译期检查）。Java 的 `@Override` 注解（项目 16 次）在 TS 里是可选的（`noImplicitOverride` 才强制）。

---

## 阶段 8：异常体系（前端差异最大的一块）

### 8.1 项目自定义异常

```java
// Common.java:94-113
public static class BizException extends RuntimeException {
    private final ErrorCode errorCode;
    private final Map<String, Object> params;
    public static BizException of(ErrorCode code, String key, Object value) { ... }
}
```

出现 **158 次** —— 这是项目最重要的语法设施。

```ts
class BizException extends Error {
  constructor(public code: string, public params: Record<string, unknown> = {}) {
    super(code)
  }
}
throw new BizException('ORDER_STATUS_CONFLICT', { currentStatus })
```

### 8.2 受检异常 vs 非受检异常

| Java | 次数 | TS 对应 |
|---|---:|---|
| `throws` 声明 | 84 | **无对应**（TS 无受检异常） |
| `throw new BizException(...)` | 158 | `throw new Error(...)` |
| `try { } catch (RuntimeException e) { }` | 31 | `try { } catch (e) { }` |
| `finally` | 4 | `finally` 一致 |
| `RuntimeException` | 11 | `Error` |

**关键差异**：Java 的 checked exception（编译期强制你 catch 或 throws）在 TS 里完全不存在；TS 里任何函数都可以抛异常，类型系统不管。所以 Java 代码里大量 `throws` 声明在 TS 里要删掉。

### 8.3 真实片段：catch 后转成业务异常

```java
// Common.java:186-190
public static void timezone(String value) {
    if (value == null) throw BizException.of(ErrorCode.INVALID_PARAM, "field", "X-Display-Tz");
    try { ZoneId.of(value); }
    catch (RuntimeException e) { throw BizException.of(ErrorCode.INVALID_PARAM, "field", "X-Display-Tz"); }
}
```

TS 里通常不需要 try/catch——直接校验字符串格式或用库函数返回 boolean。

---

## 阶段 9：日期与时间

### 9.1 项目口径（重要）

项目**不用 `Date` 对象存业务时间**，一律 `long` epoch 毫秒（`Model.java:21-22`）。`java.time` 只在「需要把时间点解释成某时区的某一天」时用。

| Java | 次数 | JS / TS 对应 | 出处 |
|---|---:|---|---|
| `System.currentTimeMillis()` | 49 | `Date.now()` | `Common.java` 等 |
| `Instant.now()` | 5 | `new Date()` | `Common.java:137` |
| `Instant.ofEpochMilli(ms)` | 1 | `new Date(ms)` | `CancelPolicyEngine.java:95` |
| `instant.toEpochMilli()` | 5 | `date.getTime()` | `CancelPolicyEngine.java:96` |
| `ZoneId.of("Asia/Shanghai")` | 9 | `'Asia/Shanghai'` 字符串 | `Common.java:133` |
| `LocalDate` | 2 | 无直接对应（用 `Date` + Intl） | `CancelPolicyEngine.java:95` |
| `LocalDateTime` | 5 | 无直接对应 | — |
| `DateTimeFormatter.ofPattern(...)` | 3 | `Intl.DateTimeFormat(...)` | `Common.java:132` |
| `Duration` | 2 | 毫秒数 / `dayjs` | — |
| `TimeUnit.MINUTES.toMillis(n)` | 3 | `n * 60_000` | — |

### 9.2 真实片段：时区换算

```java
// CancelPolicyEngine.java:92-96
ZoneId zone = ZoneId.of(policy.getTimezone() == null ? "Asia/Shanghai" : policy.getTimezone());
LocalDate date = Instant.ofEpochMilli(checkInAt).atZone(zone).toLocalDate();
return date.atTime(hour, minute).atZone(zone).toInstant().toEpochMilli();
```

语义：epoch 毫秒 → 按酒店时区落到「哪一天」→ 该天 18:00 → 再换回 epoch 毫秒。

TS + `date-fns-tz` 等价写法：

```ts
const date = fromEpochMilli(checkInAt, { timeZone: zone })
const deadline = zonedTimeToUtc(`${date} 18:00`, zone).getTime()
```

**坑**：JS `new Date(ms)` 始终按运行环境的本地时区展示，不携带时区信息。要复刻 Java `ZonedDateTime` 必须显式带时区库。

### 9.3 格式化

```java
// Common.java:132-137
private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyyMMddHHmmss")
        .withZone(ZoneId.of("Asia/Shanghai"));
public static String orderNo(long seq) {
    return "INB" + TS.format(Instant.now()) + String.format("%06d", seq % 1000000);
}
```

TS 里没有 `yyyyMMdd` 原生格式，用 `Intl.DateTimeFormat('zh-CN', { timeZone: 'Asia/Shanghai', ... })` 拆分再拼接，或用 dayjs 插件。

---

## 阶段 10：正则、加密与数值精度

### 10.1 Pattern / Matcher → RegExp

| Java | 次数 | JS / TS | 出处 |
|---|---:|---|---|
| `Pattern.compile(re)` | 6 | `new RegExp(re)` | `Common.java:177` |
| `matcher(s).matches()` | 7 | `regex.test(s)`（注意 Java 全匹配） | `Common.java:181` |
| `m.group(1)` | — | `match[1]` | `CancelPolicyEngine.java:90` |
| `str.matches(re)` | 9 | `/^re$/.test(str)` | `OrderRefResolver.java:50` |

```java
// Common.java:177
private static final Pattern LANG = Pattern.compile("^[a-zA-Z]{2,3}(-[a-zA-Z0-9]{2,8})*$");
// Common.java:181
if (value == null || !LANG.matcher(value).matches()) { ... }
```

```ts
const LANG = /^[a-zA-Z]{2,3}(-[a-zA-Z0-9]{2,8})*$/
if (!value || !LANG.test(value)) { ... }
```

### 10.2 Base64 / HMAC / AES

| Java | 次数 | JS / TS（浏览器 / Node） | 出处 |
|---|---:|---|---|
| `Base64.getDecoder().decode(s)` | 3 | `atob(s)` → Uint8Array | `DocCipher.java:29` |
| `Base64.getEncoder().encodeToString(bytes)` | — | `btoa(String.fromCharCode(...bytes))` | `DocCipher.java:53` |
| `MessageDigest.isEqual(a, b)` | 1 | `crypto.timingSafeEqual` (Node) | `PaySignature.java:51` |
| `Mac.getInstance("HmacSHA256")` | 3 | `crypto.subtle.sign('HMAC', key, data)` | `PaySignature.java:38` |
| `Cipher.getInstance("AES/GCM/NoPadding")` | 1 | WebCrypto `AES-GCM` | `DocCipher.java:40` |
| `SecureRandom` | 3 | `crypto.getRandomValues` | `DocCipher.java:26` |
| `StandardCharsets.UTF_8` | — | `TextEncoder` (JS 字符串默认 UTF-16) | `DocCipher.java:42` |

**坑**：JS 字符串是 UTF-16，Java `String.getBytes(UTF_8)` 是 UTF-8。凡是涉及签名的「规范化字节」，TS 里必须显式 `new TextEncoder().encode(s)`，否则中文/emoji 签名对不上。

### 10.3 BigDecimal vs JS number

项目 34 次使用 `BigDecimal`，但**只用于评分**（`Model.java:67` 的 `score`），金额一律用 `long` 分。

```java
// HotelQueryService.java:311-314
int cmp = sb.compareTo(sa);   // BigDecimal 用 compareTo，不用 equals
```

TS 里金额用「整数分」建模即可（`number` 安全范围内）；需要小数精确运算时用 `decimal.js`：

```ts
import Decimal from 'decimal.js'
const cmp = new Decimal(b).comparedTo(new Decimal(a))
```

**坑**：Java `BigDecimal.equals()` 比较标度（`1.0 ≠ 1.00`），`compareTo` 才比值；JS 没有这个概念。

---

## 阶段 11：并发与上下文（Java 独有）

| Java | 次数 | JS / TS 对应 | 出处 |
|---|---:|---|---|
| `ThreadLocal<T>` | 2 | Node `AsyncLocalStorage`（浏览器无对应） | `Common.java:142` |
| `synchronized` | 1 | 无对应（JS 单线程） | `RateLimiter.java:13` |
| `volatile` | 2 | 无对应 | `TradeMetrics.java` |
| `ConcurrentHashMap` | 4 | 无对应 | `RateLimiter.java:7` |
| `@EnableScheduling` 定时任务 | — | `setInterval` / cron 库 | `InboundTradeApplication.java:8` |

```java
// Common.java:141-152 —— 每个请求线程独享一份 Context
public static final class RequestContext {
    private static final ThreadLocal<Context> LOCAL = new ThreadLocal<>();
    public static void set(Context c) { LOCAL.set(c); }
    public static Context get() { ... }
    public static void clear() { LOCAL.remove(); }
}
```

Node 里对应：

```ts
const als = new AsyncLocalStorage<Context>()
als.run(ctx, () => handler())   // 等价于 set + 自动清理
```

**重点理解**：Java 是多线程，`ThreadLocal` 靠「线程隔离」避免加锁；JS 是单线程事件循环，靠「闭包 / async context」传递请求上下文。不要试图在前端找 `ThreadLocal` 的等价物。

---

## 附录 A：项目语法频次总表（精确统计）

扫描 54 个 Java 文件、8047 行，词边界正则统计（2026-12-01）：

**关键字**：`String` 910、`return` 468、`new` 344、`long` 328、`null` 326、`void` 314、`this` 223、`static` 222、`if` 177、`final` 164、`class` 149、`int` 104、`throw` 104、`throws` 84、`Long` 52、`for` 41、`boolean` 41、`Integer` 32、`try` 32、`catch` 31、`case` 24、`implements` 10、`record` 9、`interface` 8、`switch` 7、`finally` 4、`while` 3、`enum` 3、`volatile` 2、`var` 2、`synchronized` 1、`double` 1。

**集合**：`Map` 247、`List` 123、`HashMap` 76、`ArrayList` 45、`BigDecimal` 34、`LinkedHashMap` 16、`Set` 13、`AtomicLong` 13、`Arrays` 10、`LinkedHashSet` 6、`AtomicInteger` 5、`ConcurrentHashMap` 4、`TreeSet` 4、`TreeMap` 2、`Deque` 2、`ThreadLocal` 2。

**String**：`valueOf` 43、`length` 39、`equals` 30、`isEmpty` 28、`contains` 25、`isBlank` 21、`startsWith` 14、`matches` 9、`trim` 8、`substring` 7、`format` 7、`parseLong` 7、`join` 6、`toUpperCase` 4、`repeat` 4、`parseInt` 4、`split` 3、`replace` 3、`toLowerCase` 3、`replaceAll` 2。

**时间**：`currentTimeMillis` 49、`ZoneId` 9、`Instant` 5、`LocalDateTime` 5、`toEpochMilli` 5、`DateTimeFormatter` 3、`TimeUnit` 3、`LocalDate` 2、`Duration` 2。

**函数式**：lambda `->` 102、`Comparator` 7、`Predicate` 7、`filter` 6、`Supplier` 6、`stream` 5、`sorted` 4、`forEach` 3、`Consumer` 2、`map` 1、`findFirst` 1。

**异常与加密**：`BizException` 158、`Exception` 92、`RuntimeException` 11、`Pattern` 16、`MessageDigest` 7、`Base64` 6、`Cipher` 4、`Mac` 3、`SecureRandom` 3。

> 注：`limit` / `count` / `max` / `min` 的高频命中主要来自 SQL 字符串和变量名，**不是** Stream API 调用；Stream 真实使用集中在这 3 个文件：`CancelPolicyEngine.java`、`HotelQueryService.java`、`ApiContractConformanceTest.java`。

---

## 附录 B：按「读懂项目」的最小学习清单

如果只想尽快读懂代码，按这个顺序（约 12 个概念）：

1. `class` + `private` 字段 + getter/setter → 看 `Model.java`
2. `long` 表示金额分和时间戳 → 看 `Model.java:19-26`
3. `static final` 常量 → 看 `Common.java:132`
4. `record` → 看 `Dtos.java:15`
5. `enum` + switch 表达式 → 看 `OrderStatus.java:20,61`
6. `if / for each / 三元` → 看 `RequestContextFilter.java`
7. `throw new BizException` → 看 `Common.java:94`
8. `try / catch` → 看 `Common.java:186`
9. `Map` + `List` + `computeIfAbsent` → 看 `RateLimiter.java`
10. `String` 的 `isBlank / contains / substring` → 看 `OrderService.java:217`
11. `stream().filter().findFirst().orElseGet()` → 看 `CancelPolicyEngine.java:150`
12. `Pattern` + `matcher().matches()` → 看 `Common.java:177`

剩下的加密、时区、并发是「用到再查」，不必一开始啃。
