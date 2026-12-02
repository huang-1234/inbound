# Java 语法速成 · 写给 TypeScript 工程师

> **范围**：`servers/` 下全部 54 个 `.java`（主代码 39 个文件约 4.8k 行、测试 15 个文件约 3.2k 行），Java 17 + Spring Boot 3.2.5。
> **写法**：每个语法点都标了本项目出处（`文件:行`），可以边读边对照真实代码。
> **体例**：`△` 表示本项目未使用，但读别的 Java 代码一定会遇到；其余均为本项目真实出现的语法。
> **读者的起点**：熟悉 TS/JS 的类型系统、数组方法、Promise、ESM；不需要任何 Java 基础。

## 一、先建立五个心智模型

这五条决定了你读 Java 时 80% 的困惑。

1. **类型在编译期，运行时被擦除。** 和 TS 一样，`List<String>` 里的 `String` 在字节码里不存在。区别是 Java 没有 `any`：类型不匹配直接编译失败，不是运行时才发现。
2. **一切皆对象，除了 8 种基本类型。** `int`、`long`、`boolean`、`byte` 等不是对象，没有方法、不能为 `null`；它们的包装类 `Integer`、`Long`、`Boolean` 才是对象。业务代码里"可能为空"的字段一律用包装类（本项目 `Model.HotelInfo.star` 是 `Integer` 而不是 `int`）。
3. **没有 `undefined`，只有 `null`。** 未初始化的对象字段默认是 `null`，不是 `undefined`；`int` 默认是 `0`，`boolean` 默认是 `false`——这个默认值经常掩盖 bug。
4. **对象是引用传递（按值传引用）。** 方法里改 `order.setStatus(...)` 会影响调用方；但把参数重新赋值 `order = new Order()` 不会。和 JS 对象语义一致。
5. **单继承、多接口、无原型链。** 类只能 `extends` 一个父类，但可以 `implements` 多个接口。没有原型链，`Object` 是唯一的根类。

## 二、学习路线：12 个阶段

按"读代码需要的顺序"排，不是按教材章节排。前 6 个阶段读完就能看懂本项目 90% 的代码。

- **阶段 0 · 工程骨架**：`package`、`import`、目录约定、Maven —— 先知道文件在哪、为什么这么放
- **阶段 1 · 值与变量**：基本类型 vs 包装类型、`String` 不可变、`BigDecimal`、`final`、`var` —— 一切的地基
- **阶段 2 · 流程控制**：`if`、`switch` 语句与 `switch` 表达式、三种 `for`、`try/catch`、`==` vs `.equals()` —— 语法差异最大的地方
- **阶段 3 · 方法与类**：构造器、重载、`static`、访问修饰符、嵌套类、匿名类 —— 从"写函数"切换到"写类"
- **阶段 4 · 继承与接口**：`extends`、`implements`、`@Override`、多态 —— Spring 依赖注入能看懂的前提
- **阶段 5 · 集合与数据结构**：`List`/`Set`/`Map`/`Deque`、实现类怎么选、不可变集合 —— 对应 JS 的 Array/Set/Object
- **阶段 6 · 泛型**：`List<Map<String, Object>>`、泛型方法 `<T> T`、类型擦除 —— Java 比 TS 更啰嗦但更严格
- **阶段 7 · 函数式与 Stream**：lambda、方法引用 `::`、`Predicate`/`Supplier`、Stream 流水线 —— 对应 `arr.filter().map()`
- **阶段 8 · 枚举与 record**：带字段的 `enum`、`record` 自动生成 getter/equals —— TS 里没有真正等价物
- **阶段 9 · 注解**：`@Service`、`@Valid`、`@Scheduled` —— 相当于 TS 装饰器 + 元数据
- **阶段 10 · 异常体系**：checked vs unchecked、自定义异常、全局兜底 —— TS 里完全没有 checked exception
- **阶段 11 · 时间与金额口径**：epoch 毫秒、`java.time`、金额用 `long` 分 —— 本项目最容易写错的地方
- **阶段 12 · 并发与工程化**：`ThreadLocal`、`synchronized`、`AtomicLong`、JUnit/Mockito —— 最后补

## 三、阶段详解

### 阶段 0 · 工程骨架

Java 的源文件有硬性约束，比 ESM 严格得多：

- **一个文件一个 public 顶级类**，文件名必须等于 public 类名：`Model.java` 里只能有一个 `public` 顶级类型 `Model`（`Model.java:32`）。
- **`package` 声明必须与目录结构一致**：`package com.workbuddy.inbound.domain;` 就必须在 `src/main/java/com/workbuddy/inbound/domain/` 下。
- **`import` 必须精确到类**，没有 `import *`：`import java.util.List;`。唯一的例外是 `import static`，用于导入静态成员（测试里 `import static org.junit.jupiter.api.Assertions.assertEquals;`，`ApiContractConformanceTest.java:33`）。
- **Maven 目录约定**：`src/main/java` 放业务代码，`src/test/java` 放测试，`src/main/resources` 放配置。`pom.xml` 里的 `<java.version>17</java.version>` 决定语言特性可用范围（`pom.xml:21`）。

TS 对照：`package` ≈ 目录命名空间（但没有 `export` 关键字，靠 `public` 修饰符控制可见性）；`import` ≈ ESM 具名导入；`pom.xml` ≈ `package.json` + `tsconfig.json` 的合体。

为什么先讲这个：Java 里"文件放错目录"是编译错误，不是风格问题。

### 阶段 1 · 值与变量

#### 1.1 基本类型与包装类型

本项目实际用到的类型：

- `boolean` —— 真值，只有 `true`/`false`，**没有 truthy/falsy**。`if (count)` 编译不过，必须 `if (count > 0)`。
- `int` —— 32 位整数，用于数量、状态码、版本号。
- `long` —— 64 位整数，用于时间戳和金额（`long totalAmountMinor`，`Model.java:514`）。
- `byte` —— 8 位有符号，只出现在加密/摘要/二进制场景（`byte[] digest`，`PaySignature.java:40`）。
- `Integer` / `Long` / `Boolean` —— 包装类，**可以为 `null`**。数据库可空列、可选入参一律用它。

选型规则在本项目里非常明确（`Model.java:17-27` 的注释就是团队规范）：

- 金额 → `long`，单位"分"，字段名带 `Minor` 后缀，禁止 `double`
- 时间 → `long`，单位 epoch 毫秒，字段名带 `At` 后缀
- 可能缺失的数值 → 包装类（`Integer star`、`Long deleteTotalMinor`、`Long paidAt`）

TS 对照：`int`/`long`/`double` 统统是 `number`；`Integer`/`Long` 是 `number | null`；`boolean` 一致；`byte[]` 是 `Uint8Array`。最大的差异是**Java 的整数有范围**：`int` 超过 21 亿会静默溢出回绕，`long` 超过 2^63 同理；而 JS 的 `number` 是 float64，范围大但超过 2^53 会丢精度。

#### 1.2 String 不可变

`String` 是不可变对象，任何"修改"都返回新串：

```java
String masked = docNo.substring(0, 3) + "****" + docNo.substring(docNo.length() - 2);
```

（`OrderService.java:217`）这里 `docNo` 本身没变。TS 字符串同样不可变，语义一致。

#### 1.3 BigDecimal：定点小数

金额和评分不用 `double`，用 `java.math.BigDecimal`：

```java
BigDecimal min = BigDecimal.valueOf(opt.getMinValue()).movePointLeft(1);  // 95 -> 9.5
if (min != null && score.compareTo(min) < 0) return false;
```

（`HotelQueryService.java:262-264`）

要点：**`BigDecimal` 不能用 `<`、`==` 比较**，必须 `compareTo`；`movePointLeft(1)` 是小数点左移一位（9.5 → 95 的反向操作）。

TS 对照：没有内置等价物。`0.1 + 0.2 !== 0.3` 就是因为 JS 只有 float64。本项目前端的做法是**金额一律用"分"的整数**（见 `apps/h5/src/components/AmountLine.tsx`），完全绕开浮点；真要定点计算得上 `decimal.js`/`big.js`。

#### 1.4 final 与常量

- `final` 变量只能赋值一次 ≈ TS 的 `const`
- `static final` 字段 ≈ 模块级常量，命名全大写：`private static final int MAX_LIMIT = 50;`（`HotelQueryService.java:45`）
- `final` 类不能被继承：`public final class Model`（`Model.java:32`）；`public final class Common`（`Common.java:16`）

注意 `final` 只锁引用不锁内容：`private final List<String> items` 仍然可以 `items.add(...)`。TS 的 `readonly` 数组（`readonly T[]`）才锁内容。

#### 1.5 var：局部变量类型推断

```java
var names = request.getHeaderNames();
var values = request.getHeaders(name);
```

（`RequestContextFilter.java:79,83`）只在局部变量可用，等价于 TS 的 `const x = ...` 让编译器推类型。本项目只在拿 Servlet API 的枚举类型时用了两次，业务代码一律显式写类型——这是团队风格，不是语言限制。

#### 1.6 数字字面量的可读性写法

```java
long days = (checkOutAt - checkInAt) / 86_400_000L;   // HotelQueryService.java:355
long ttlMs = ttlDays * 24 * 3600_000L;                // IdempotencyService.java:32
```

下划线是纯视觉分隔，`L` 后缀表示 `long`（不写 `L` 会被当 `int`，超过 21 亿就编译报错）。

### 阶段 2 · 流程控制

#### 2.1 条件与三元

和 TS 基本一致，唯一硬差异：**条件必须是 `boolean`**，没有隐式转换。

```java
boolean hasMore = page.size() > pageSize;
String price = priceCode == null || priceCode.isBlank() ? null : priceCode;
```

（`HotelQueryService.java:159,169`）

#### 2.2 switch 语句（传统写法）

```java
switch (groupCode) {
    case "ZONE": return o.getOptionCode().equals(h.getZoneCode());
    case "STAR": return h.getStar() != null && o.getOptionCode().equals(String.valueOf(h.getStar()));
    case "PRICE": return inPrice(h.getNightlyMinor(), o);
    case "SCORE": return inScore(h.getScore(), o);
    default: return false;
}
```

（`HotelQueryService.java:278-284`）冒号式 `case` **会贯穿（fallthrough）**，忘记 `break`/`return` 就会继续执行下一个分支。TS 的 `switch` 同样贯穿，这一点两边一致。

#### 2.3 switch 表达式（Java 14+）

```java
public boolean canTransitionTo(OrderStatus next) {
    return switch (this) {
        case CREATED -> next == PENDING_PAY || next == CLOSED;
        case PENDING_PAY -> PENDING_PAY_NEXT.contains(next);
        case PAID -> PAID_NEXT.contains(next);
        default -> false;
    };
}
```

（`OrderStatus.java:61-71`）箭头式 `case` **不贯穿**，且整体是表达式、有返回值。TS 没有语法级等价物，只能用对象映射或 `if/else` 链。这是 Java 比 TS 顺手的地方之一。

#### 2.4 三种 for

```java
// ① 经典 for：需要下标时
for (int i = 0; i < requests.size(); i++) { ... }          // OrderService.java:179

// ② 增强 for（for-each）：只遍历值，对应 TS 的 for...of
for (Model.HotelInfo hotel : page) items.add(item(hotel, nights));   // HotelQueryService.java:164
for (byte b : bytes) sb.append(String.format("%02x", b));            // IdempotencyService.java:41

// ③ while：读流式/枚举式数据
var names = request.getHeaderNames();
while (names.hasMoreElements()) { ... }                      // RequestContextFilter.java:80
```

注意 Java 的 `for (X x : list)` 对应 TS 的 `for (const x of arr)`，**不是** `for...in`（`for...in` 遍历的是 key）。

#### 2.5 try / catch / finally

```java
try {
    validateSize(request);
    Context ctx = buildContext(request);
    RequestContext.set(ctx);
    response.setHeader("X-Trace-Id", ctx.getTraceId());
    chain.doFilter(request, response);
} catch (BizException e) {
    RequestContext.clear();
    resolver.resolveException(request, response, null, e);
} finally {
    RequestContext.clear();   // 无论如何都要清理线程局部变量
}
```

（`RequestContextFilter.java:60-72`）语法与 TS 的 `try/catch/finally` 完全一致。差异在异常类型（见阶段 10）。

#### 2.6 `==` 与 `.equals()`：头号陷阱

```java
if (requestHash.equals(savedHash)) { ... }        // IdempotencyService.java:60  正确
if ("STAR".equals(o.getGroupCode())) { ... }      // HotelQueryService.java:94  正确（常量在前防 NPE）
```

规则：

- `==` 比较**引用地址**（基本类型除外，基本类型比较值）
- 字符串、包装类比较内容必须用 `.equals()`
- 常量写在前面 `"X".equals(x)` 是惯用法，避免 `x` 为 `null` 时抛 NPE——TS 里 `x === 'X'` 天然安全，不需要这招

包装类的 `==` 更阴险：`Integer` 在 -128~127 之间有缓存，`a == b` 有时 `true` 有时 `false`，取决于值。本项目规避这个问题的办法是**把这类字段全定义成基本类型**（`Model.Order.userId`、`Model.Order.version` 都是 `long`/`int`），比较时天然按值：

```java
if (order.getUserId() != userId) throw new BizException(ErrorCode.FORBIDDEN);   // 两侧都是 long，安全
```

（`TradeRepository.java:305`）只有真正可能为 null 的列才用 `Long`（如 `paidAt`），这时比较前必须先判空。

TS 对照：`===` 永远是值比较（对象按引用），没有这个分裂。

#### 2.7 整数除法会截断

```java
long nights = (quote.getCheckOutAt() - quote.getCheckInAt()) / 86_400_000L;
```

（`OrderService.java:91`）两个 `long` 相除结果还是 `long`，小数部分直接丢弃（向零截断）。TS 里 `/` 永远返回浮点数，所以要写 `Math.floor(...)`。这是从 TS 迁到 Java 时**最容易静默算错**的一处。

### 阶段 3 · 方法与类

#### 3.1 方法签名：返回类型在名字前面

```java
public Model.HotelInfo findHotel(String hotelId) { ... }   // TradeRepository.java:38
private String json(Object o) { ... }                      // TradeRepository.java:31
```

对应 TS：`function findHotel(hotelId: string): HotelInfo`。参数必须写类型，没有可选参数语法（用重载或包装类）。

#### 3.2 构造器与重载

```java
public static class BizException extends RuntimeException {
    public BizException(ErrorCode errorCode) { this(errorCode, new HashMap<>()); }   // 委托给下面的构造器
    public BizException(ErrorCode errorCode, Map<String, Object> params) {
        super(errorCode.getCode());
        this.errorCode = errorCode;
        this.params = params == null ? new HashMap<>() : params;
    }
}
```

（`Common.java:98-103`）三个知识点：

- **构造器名 = 类名，无返回类型**
- **`this(...)` 委托**：一个构造器调另一个，必须放第一行
- **重载（overload）**：同名不同参数列表，编译期按参数类型选。TS 的"函数重载"只是类型声明，Java 是真多份实现

注意 `MoneyAmount` 同时有无参构造器和两参构造器（`Model.java:360-364`）——无参那个是给 Jackson 反序列化用的，不是多余的。

#### 3.3 static

- `static` 方法/字段属于类，不属于实例：`Ids.orderNo(now)`（`OrderService.java:110`）
- `static` 嵌套类不持有外部类引用：`Model.HotelInfo`、`Common.Ids` 都是 `public static class`
- 非 static 嵌套类（内部类）会隐式持有外部实例，本项目没用

TS 对照：`static` 成员 ≈ 类的静态方法/属性；`static class` ≈ 命名空间里的一组类型（`Model.HotelInfo` ≈ `namespace Model { export class HotelInfo }`）。

#### 3.4 访问修饰符

- `public` —— 任何地方可见
- `protected` —— 同包 + 子类：`protected void doFilterInternal(...)`（`RequestContextFilter.java:58`）
- `private` —— 仅本类
- **不写**（package-private）—— 仅同包：`class LoggingMessagePublisher`（`MessagePublisher.java:16`）、`static int compareVersion(...)`（`RequestContextFilter.java:139`）

TS 对照：`private`/`public` 一致；`protected` 一致；package-private 没有等价物——TS 的模块级"未导出"是文件粒度，不是包粒度。

#### 3.5 嵌套类、匿名类、局部 record

```java
// 静态嵌套类：纯粹为了归拢命名
public static class HotelInfo { ... }                       // Model.java:41

// 匿名类：实现一个接口、只在这一处用
return mapper.readValue(json, new TypeReference<Map<String, Object>>() {});   // TradeRepository.java:96

// 局部 record：方法/类内部的临时数据结构
private record RefundBlock(Map<String, Object> refund, boolean unavailable) {}   // DetailService.java:137
```

`new TypeReference<...>() {}` 这个形状在 Java 里很常见：`{}` 是匿名子类体，用来在运行时保留泛型信息（因为泛型被擦除了）。TS 里不需要，`JSON.parse` 直接给 any。

#### 3.6 工具类的私有构造器

```java
public final class Model {
    private Model() {}      // 禁止实例化，纯命名空间
}
```

（`Model.java:33`）`Common`、`PaySignature`、`Gateways`、`Money`、`Ids`、`Validate` 全是这个模式。TS 对应"只导出的模块"，不需要这层仪式。

### 阶段 4 · 继承与接口

#### 4.1 extends：只能一个

```java
public static class BizException extends RuntimeException { ... }   // Common.java:94
public class RequestContextFilter extends OncePerRequestFilter { ... }   // RequestContextFilter.java:27
```

#### 4.2 implements：可以多个，是解耦的主手段

```java
public interface SupplyGateway {
    Model.HotelInfo findHotel(String hotelId);
}

public static class DbSupplyGateway implements SupplyGateway { ... }   // Gateways.java:18-30
```

然后在配置类里决定用哪个实现：

```java
@Bean
public Gateways.SupplyGateway supplyGateway(TradeRepository repo) {
    return new Gateways.DbSupplyGateway(repo);
}
```

（`GatewayConfig.java:18-20`）这就是"面向接口编程 + 构造器注入"的最小样例：`OrderService` 只依赖 `SupplyGateway` 接口（`OrderService.java:34`），换成真实 RPC 实现时一行不用改。

TS 对照：`interface` + `implements` 语法几乎一样。差别是 Java 的接口可以带 `default` 方法（本项目没用），且**接口不能有构造器、不能被实例化**。

#### 4.3 @Override

```java
@Override
protected void doFilterInternal(HttpServletRequest request, ...) { ... }
```

（`RequestContextFilter.java:57`）纯编译期检查：签名写错会报错，而不是悄悄变成新方法。TS 的 `override` 关键字同理。本项目有 16 处 `@Override`。

#### 4.4 多态在哪里体现

`OrderService` 持有 `Gateways.PaymentGateway payment`（接口），运行时是 `SimplePaymentGateway`（`GatewayConfig.java:32-35`）。测试里可以换成 Mockito mock（`OrderServiceTest.java:40` 起的一系列 `Mockito.mock(...)`）。这是全部 Spring 应用的骨架，看懂这一处就看懂了其余。

### 阶段 5 · 集合与数据结构

#### 5.1 接口与实现分离

Java 的集合是"接口 + 多个实现"，声明时用接口、`new` 时用实现：

```java
private final Map<String, Long> expires = new ConcurrentHashMap<>();       // Gateways.java:40
List<Model.HotelInfo> all = repo.listEligibleHotels();                     // HotelQueryService.java:79
Set<String> zoneSel = new LinkedHashSet<>();                               // HotelQueryService.java:84
```

TS 里 `const m = new Map()` 一步到位，Java 要写两遍类型（右边可以用 `<>` 钻石操作符让编译器推）。

#### 5.2 本项目的结构选型及理由

- **`ArrayList`（26 次）** —— 默认选择，对应 TS 的 `[]`。随机访问 O(1)、尾部追加摊还 O(1)、中间插入删除 O(n)。
- **`HashMap`（55 次）** —— 默认 Map，对应 TS 的 `Record<string, T>` / `{}`。**不保证顺序**。
- **`LinkedHashMap`（13 次）** —— **保证插入顺序**。本项目所有要序列化成 JSON 响应的地方都用它，因为前端/契约对字段顺序敏感，且调试时顺序稳定（`HotelQueryService.java:166-184`）。
- **`LinkedHashSet`（4 次）** —— 保序去重。用于"归一化入参"：去空、去重、保序（`HotelQueryService.java:84`）。
- **`TreeMap`（1 次）** —— 按 key 排序。用于支付回调的规范化签名（`PaySignature.java:27`）：`Map<String,Object> sorted = new TreeMap<>();` 保证字段顺序与对方一致。
- **`ConcurrentHashMap`（2 次）** —— 线程安全 Map。用于内存版库存预占（`Gateways.java:40`）。`HashMap` 在多线程下会损坏，这是硬约束。
- **`ConcurrentLinkedDeque`（1 次）** —— 线程安全双端队列，配合滑窗限流（`RateLimiter.java:12`）。
- **数组 `T[]`** —— 只在底层/边界用：`byte[]`（摘要密文）、`String[]`（版本号分段）、`Object[]`（JDBC 参数）。

#### 5.3 不可变集合

```java
private static final Set<String> SORTS = Set.of("recommended", "priceAsc", "priceDesc", "scoreDesc");   // HotelQueryService.java:41
List<Model.HotelInfo> page = skip >= totalCount ? List.of() : ...;                                     // HotelQueryService.java:157
data.put("terms", Map.of("scene", "BOOKING", "version", termsVersion, "recommendedLang", lang));       // QuoteService.java:105
```

`List.of` / `Set.of` / `Map.of` 返回不可变集合，**且拒绝 `null` 元素/值**（会抛 NPE）。这条非常关键：本项目大量 `HashMap` + `put` 里塞 `null`（`DetailService.java:68` 的 `data.put("refund", block.refund())` 可能就是 `null`），但绝不能用 `Map.of` 做这件事。

TS 对照：`Object.freeze()` / `as const`。JS 的对象字面量接受 `null` 值，Java 的 `Map.of` 不接受。

#### 5.4 常用操作对照

见第四章 4.4 / 4.5 / 4.6 的完整映射表。

#### 5.5 遍历 Map

```java
for (Map.Entry<String, Predicate<Model.HotelInfo>> e : dims.entrySet()) {
    if (!e.getKey().equals(g.getGroupCode())) withoutSelf = withoutSelf.and(e.getValue());
}
```

（`HotelQueryService.java:128-130`）`entrySet()` 拿键值对，`Map.Entry.getKey()/getValue()`。TS 对照：`Object.entries(obj)` 返回 `[k, v]` 元组数组。

### 阶段 6 · 泛型

#### 6.1 声明与嵌套

```java
public static class ApiResponse<T> {          // 泛型类
    private T data;
    public T getData() { return data; }
}

Map<String, Object> data = new LinkedHashMap<>();               // 嵌套泛型
List<Map<String, Object>> items = new ArrayList<>();            // 泛型套泛型
```

（`Common.java:19-22`、`HotelQueryService.java:163`）

#### 6.2 泛型方法

```java
public <T> T execute(String scope, String requestHash, Supplier<T> action) { ... }
```

（`IdempotencyService.java:51`）`<T>` 写在返回类型前面声明类型参数，调用方自动推。TS 的 `<T>(fn: () => T): T` 完全对应。

#### 6.3 类型擦除带来的三个限制

- 运行时拿不到 `List<String>` 里的 `String`，所以不能 `new T()`、不能 `x instanceof List<String>`
- 泛型不能是基本类型：只能 `List<Integer>`，不能 `List<int>`
- 为了在运行时保留泛型信息，出现了匿名子类技巧：`new TypeReference<List<Map<String, Object>>>() {}`（`TradeRepository.java:106`）

TS 的泛型也擦除，但擦得更彻底（连运行时类型都没有），所以 TS 不需要 `TypeReference` 这种补丁。

### 阶段 7 · 函数式与 Stream

#### 7.1 Lambda

```java
() -> doCreate(req, ctx)                            // 无参，直接返回表达式
(status) -> repo.insertQuote(q)                      // 单参可省括号
h -> zoneSel.isEmpty() || zoneSel.contains(h.getZoneCode())   // 谓词
(rs, n) -> mapHotel(rs)                              // 双参，返回值
```

（`OrderService.java:67`、`QuoteService.java:92`、`HotelQueryService.java:110`、`TradeRepository.java:41`）

Lambda 只能用于**函数式接口**（只有一个抽象方法的接口）：`Supplier`、`Predicate`、`Comparator`、Spring 的 `RowMapper`、`TransactionCallback`。TS 的箭头函数可以赋给任何函数类型，Java 需要目标类型是个 SAM 接口。

#### 7.2 方法引用 `::` 的四种形式

```java
.map(String::trim)                          // ① 实例方法引用：等价 s -> s.trim()
.forEach(zoneSel::add)                      // ② 绑定实例的方法：等价 s -> zoneSel.add(s)
.filter(Objects::nonNull)                   // ③ 静态方法引用：等价 x -> Objects.nonNull(x)
Comparator.comparingLong(Model.HotelInfo::getNightlyMinor)   // ④ 类型上的实例方法：等价 h -> h.getNightlyMinor()
```

（`HotelQueryService.java:86,89,301`）

本项目共 9 处 `::`。TS 里没有等价语法糖，都得写成箭头函数。

#### 7.3 三个必会的函数式接口

- **`Predicate<T>`** —— `T -> boolean`，有 `.and()` / `.or()` / `.negate()` 组合运算：

```java
Predicate<Model.HotelInfo> allPred = keywordPred;
for (Predicate<Model.HotelInfo> p : dims.values()) allPred = allPred.and(p);
```

（`HotelQueryService.java:116-117`）这是本项目最漂亮的一段：把每个筛选维度做成 `Predicate` 存进 Map，再用 `and` 合成总谓词。

- **`Supplier<T>`** —— `() -> T`，**延迟求值**，用于"不执行就别算"：

```java
public <T> T execute(String scope, String requestHash, Supplier<T> action) { ... }
```

（`IdempotencyService.java:51`）幂等层把整个业务动作包成 `Supplier`，命中幂等就直接返回缓存，根本不调用 `action.get()`。

- **`Comparator<T>`** —— 比较器，有链式 API：

```java
Comparator<Model.HotelInfo> byPriceAsc =
        Comparator.comparingLong(Model.HotelInfo::getNightlyMinor).thenComparing(Model.HotelInfo::getHotelId);
```

（`HotelQueryService.java:300-301`）`thenComparing` 是二级排序键，用来保证排序稳定。TS 的 `(a, b) => a.x - b.x || a.id.localeCompare(b.id)` 表达同一件事，但没有链式 API。

#### 7.4 Stream 流水线

```java
int hours = policy.getRules().stream()
        .mapToInt(Model.PolicyRule::getBeforeHours)
        .max().orElse(-1);
```

（`CancelPolicyEngine.java:99-101`）

```java
return policy.getRules().stream()
        .filter(r -> "FREE".equals(r.getPenaltyType()))
        .findFirst()
        .orElseGet(() -> { ... });     // 找不到才构造默认值
```

（`CancelPolicyEngine.java:150-159`）

```java
zones.stream().filter(s -> s != null && !s.isBlank()).map(String::trim).forEach(zoneSel::add);
```

（`HotelQueryService.java:86`）

Stream 的心智模型就是 TS 的链式数组方法，差别：

- Stream 是**惰性**的，没有终止操作（`forEach`/`collect`/`max`/`findFirst`）就什么也不做
- Stream **只能消费一次**，用完再 `stream()` 得重新取
- `mapToInt` / `mapToLong` 是避免装箱的专用流（`Stream<Integer>` → `IntStream`），TS 没有这个概念
- `orElse(-1)` 是"空流时的默认值"，`orElseGet(supplier)` 是"空流时才计算默认值"

本项目只用了 5 处 `stream()`，大量循环仍是普通 `for`——这是有意的：热点路径上 for 循环更快、可读性也够。

### 阶段 8 · 枚举与 record

#### 8.1 带字段和方法的 enum

```java
public enum ErrorCode {
    INVALID_PARAM(HttpStatus.BAD_REQUEST, "INVALID_PARAM"),
    UNAUTHORIZED(HttpStatus.UNAUTHORIZED, "UNAUTHORIZED"),
    // ... 28 个取值
    INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR");

    private final HttpStatus status;
    private final String code;

    ErrorCode(HttpStatus status, String code) { this.status = status; this.code = code; }
    public HttpStatus getStatus() { return status; }
    public String getCode() { return code; }
}
```

（`Common.java:53-92`）Java 的 `enum` 是真正的类：可以有字段、构造器、方法，每个常量是单例。这是 TS 的 `enum` 完全给不了的（TS 的 enum 只是常量映射）。

枚举还常带行为：

```java
public boolean canTransitionTo(OrderStatus next) {
    return switch (this) { ... };
}
```

（`OrderStatus.java:60`）

**落库时用 `name()` 转字符串**：`order.setStatus(OrderStatus.CREATED.name())`（`OrderService.java:153`）；反向用 `OrderStatus.valueOf(str)`（`OrderStateMachine.java:45`），值不合法会抛 `IllegalArgumentException`——所以本项目都包在 try/catch 里转成业务错误。

TS 对照：字符串联合类型 `type OrderStatus = 'CREATED' | 'PENDING_PAY' | ...` 只能表达取值，不能挂字段和方法。前端 `apps/h5/src/domain/order-status.ts` 就是这样写的，等价但信息量少一半。

#### 8.2 record：不可变数据载体

```java
public record QuoteRequest(
        @NotBlank String hotelId,
        @NotBlank String roomTypeId,
        @NotNull Long checkInAt,
        @NotNull Long checkOutAt,
        @NotNull @Min(1) Integer guestCount
) {}
```

（`Dtos.java:15-21`）

`record` 自动生成：全参构造器、每个字段的访问器（**名字是 `hotelId()` 不是 `getHotelId()`**）、`equals`、`hashCode`、`toString`。

```java
Model.Quote quote = repo.findQuote(req.quoteId());   // 访问是方法调用，带括号
```

（`OrderService.java:85`）这是 TS 工程师最容易看错的一处：`req.quoteId()` 看着像函数，其实只是读字段。

TS 对照：`type QuoteRequest = { readonly hotelId: string; ... }` 或者 `class` + `readonly` 字段。record 的 `equals`/`hashCode` 是 TS 给不了的（TS 对象比较永远按引用）。

#### 8.3 record 的另一个用途：多返回值

```java
private record RefundBlock(Map<String, Object> refund, boolean unavailable) {}
```

（`DetailService.java:137`）Java 方法只能返回一个值，需要"值 + 标志位"时用 record 打包。TS 直接返回对象字面量即可。

### 阶段 9 · 注解

注解 ≈ TS 装饰器 + 类型元数据，但**不能改行为**（除非框架在启动时扫描）。

本项目用到的分四类：

- **Spring 装配**：`@Service`、`@Component`、`@Repository`、`@RestController`、`@Configuration`、`@Bean`、`@Value`、`@Qualifier`
- **Spring Web**：`@RequestMapping`、`@GetMapping`、`@PostMapping`、`@PathVariable`、`@RequestParam`、`@RequestBody`、`@RequestHeader`
- **Spring 其他**：`@Scheduled`、`@RestControllerAdvice`、`@ExceptionHandler`、`@ConditionalOnProperty`、`@Order`、`@Transactional`（本项目用 `TransactionTemplate` 代替）
- **参数校验**：`@Valid`、`@NotBlank`、`@NotNull`、`@Min`、`@Size`、`@NotEmpty`（`jakarta.validation`）
- **序列化/文档**：`@JsonInclude`（Jackson）、`@Operation`、`@Parameter`、`@Tag`（Swagger）

关键区别：**TS 的类型在运行时不存在，Java 的注解在运行时存在**（`RUNTIME` 保留策略）。所以 Spring 能在启动时扫描 `@RestController` 建路由表，而 TS 只能靠构建期插件或显式注册。这也是为什么 Java 的校验注解 `@NotBlank` 真的会在运行时拦请求（`GlobalExceptionHandler.java:37-43` 捕获 `MethodArgumentNotValidException`），而 TS 必须配 zod/yup 之类做运行时校验。

#### 9.1 `@Value` 的配置占位符语法

```java
@Value("${app.pay-timeout-minutes:15}") long payTimeoutMinutes
```

（`OrderTimeoutTask.java:21`）`${key:default}` 的冒号后面是**默认值**：配置里没有 `app.pay-timeout-minutes` 就用 15，启动不会失败。对应 TS 的 `Number(process.env.PAY_TIMEOUT_MINUTES ?? 15)`，区别是 Java 在启动时一次性绑定并做类型转换（字符串 → `long`），转换失败直接启动报错。

同理 `@Value("${app.hotel-timezone:Asia/Shanghai}")`（`OrderService.java:49`）、`@Value("${app.refund-eta-code:7_15}")`（`CancelService.java:36`）。

### 阶段 10 · 异常

#### 10.1 checked vs unchecked

- **checked exception**：必须 `throws` 声明或 `try/catch`，编译器强制。本项目只在底层边界出现：`throws SQLException`（`TradeRepository.java:157`）、`throws ServletException, IOException`（`RequestContextFilter.java:59`）
- **unchecked exception**：`RuntimeException` 及其子类，不强制处理。业务异常一律走这条

```java
public static class BizException extends RuntimeException { ... }
```

（`Common.java:94`）继承 `RuntimeException` 是刻意的：业务错误不该污染每个方法签名。

TS 完全没有 checked exception 概念，`throw` 什么都不用声明。

#### 10.2 自定义异常的"静态工厂"

```java
throw BizException.of(ErrorCode.INVALID_PARAM, "field", "limit");    // HotelQueryService.java:72
throw new BizException(ErrorCode.QUOTE_EXPIRED);                     // OrderService.java:86
```

`of` 是静态工厂方法（`Common.java:105-109`），省去手工建 Map。TS 里通常写成 `throw new BizError(code, { field })`。

#### 10.3 全局兜底

```java
@RestControllerAdvice
public class GlobalExceptionHandler {
    @ExceptionHandler(BizException.class)
    public ResponseEntity<ApiResponse<Void>> handleBiz(BizException e) {
        metrics.apiError(e.getErrorCode().getCode());
        return ResponseEntity.status(e.getErrorCode().getStatus())
                .body(ApiResponse.fail(e.getErrorCode(), e.getParams()));
    }
    // ... 另外 7 个 handler，包括最后兜底的 @ExceptionHandler(Exception.class)
}
```

（`GlobalExceptionHandler.java:22-94`）一个类接住所有异常并映射成统一的 `{code, requestId, data, params}` 结构。TS 的类比是 Express 的 error middleware 或 React 的 error boundary。

注意 `@ExceptionHandler(Exception.class)` 兜底必须放最后，且它会把"接口不存在"也吞成 500——所以本项目专门给 `NoResourceFoundException` 加了 handler 转 404（`GlobalExceptionHandler.java:80-86`）。这类坑在任何技术栈都存在。

#### 10.4 catch 的类型顺序

```java
} catch (BizException e) {
    repo.failIdem(...);
    throw e;
} catch (RuntimeException e) {
    repo.failIdem(...);
    throw new BizException(ErrorCode.INTERNAL_ERROR);
} catch (Exception e) {
    repo.failIdem(...);
    throw new BizException(ErrorCode.INTERNAL_ERROR);
}
```

（`IdempotencyService.java:100-109`）子类型必须写在父类型前面，否则编译报"已被捕获"。TS 的 `catch` 只有一个分支，需要自己 `instanceof` 分流。

### 阶段 11 · 时间与金额口径

#### 11.1 时间：全项目只用 `long` epoch 毫秒

```java
long now = System.currentTimeMillis();
long expireAt = now + holdTtlMinutes * 60_000L;
```

（`QuoteService.java:70,88`）不存 `Date`、不存 `LocalDateTime`、不存字符串。好处是与前端 `Date.now()` 完全同构，序列化成 JSON 也是数字。

#### 11.2 java.time：只在需要"日历语义"时出场

```java
ZoneId zone = ZoneId.of(policy.getTimezone() == null ? "Asia/Shanghai" : policy.getTimezone());
LocalDate date = Instant.ofEpochMilli(checkInAt).atZone(zone).toLocalDate();
return date.atTime(hour, minute).atZone(zone).toInstant().toEpochMilli();
```

（`CancelPolicyEngine.java:93-96`）这段是"把入住时间点按酒店时区落到哪一天，再把该天 18:00 换回 epoch"。三个类型各司其职：

- `Instant` —— 时间点（无时区），等价于 JS 的 `Date`
- `LocalDate` —— 日历日（无时分秒、无时区），JS 没有直接等价物
- `ZoneId` —— IANA 时区

```java
private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyyMMddHHmmss")
        .withZone(ZoneId.of("Asia/Shanghai"));
```

（`Common.java:132-133`）格式化用 `DateTimeFormatter`（不可变、线程安全），**绝不用 `SimpleDateFormat`**（可变、非线程安全，是老代码常见 bug 源）。

TS 对照：`Date` ≈ `Instant`（都是时间点，不是"本地时间"）；`LocalDate` 只能靠字符串 `'YYYY-MM-DD'` 模拟（本项目前端 `apps/h5/src/lib/date.ts` 就是这么做的）；格式化用 dayjs 的 `.tz(tz).format('YYYYMMDDHHmmss')`。

#### 11.3 金额：`long` + 最小货币单位

```java
private long totalAmountMinor;      // CNY 分
private long penaltyMinor;
private long refundCnyMinor;
```

（`Model.java:514,589,591`）不用 `double`、不用 `float`、不做展示层格式化。前端拿到的是 `{ amount: 12300, currency: 'CNY' }`，自己除 100 显示。

### 阶段 12 · 并发与工程化

#### 12.1 ThreadLocal：请求级上下文

```java
public static final class RequestContext {
    private static final ThreadLocal<Context> LOCAL = new ThreadLocal<>();
    public static void set(Context c) { LOCAL.set(c); }
    public static Context get() {
        Context c = LOCAL.get();
        if (c == null) throw new BizException(ErrorCode.UNAUTHORIZED);
        return c;
    }
    public static void clear() { LOCAL.remove(); }
}
```

（`Common.java:141-152`）每个请求线程存一份用户上下文，Service 层随处 `RequestContext.get()` 而不必层层传参。**必须 `finally` 里 `clear()`**（`RequestContextFilter.java:69-71`），否则线程复用时会串用户——这是 Java Web 的经典事故。

TS 对照：浏览器端没有线程，用 React Context 或模块级变量；Node 端对应 `AsyncLocalStorage`。

#### 12.2 synchronized 与并发容器

```java
Deque<Long> dq = windows.computeIfAbsent(key, k -> new ConcurrentLinkedDeque<>());
synchronized (dq) {
    while (!dq.isEmpty() && now - dq.peekFirst() >= windowMillis) dq.pollFirst();
    if (dq.size() >= max) return false;
    dq.addLast(now);
    return true;
}
```

（`RateLimiter.java:12-18`）`synchronized` 是互斥锁，锁的是对象。TS 是单线程事件循环，没有等价物（也不需要）。真要在 JS 里做多线程得用 `SharedArrayBuffer` + `Atomics` 或 Worker。

`AtomicLong`（`MetricsSnapshotTask.java:22`）是无锁原子计数，`ConcurrentHashMap`（`Gateways.java:40`）是分段锁 Map。这两个在 TS 里都"不需要"——单线程模型下所有变量天然原子。

#### 12.3 定时任务

```java
@Scheduled(initialDelay = 2000, fixedDelay = 1000)
public void drain() { ... }           // OutboxProcessor.java:45
```

`fixedDelay` = 上次执行**结束后**再等 N 毫秒（不是固定频率）。TS 对应 `setInterval`，但要自己防重入。

#### 12.4 测试

- JUnit 5：`@Test`、`@DisplayName`、`@BeforeEach`、`@AfterEach`、`assertEquals`、`assertThrows`
- Mockito：`Mockito.mock(X.class)`、`when(...).thenReturn(...)`、`verify(...)`、`ArgumentCaptor`
- Spring 集成测试：`@SpringBootTest`、`@AutoConfigureMockMvc`、`@ActiveProfiles("test")`、`@DynamicPropertySource`

TS 对照：JUnit ≈ Vitest/Jest 的 `describe/it/expect`；Mockito ≈ `vi.fn()`/`vi.mock()`；MockMvc ≈ supertest。

## 四、API 一一映射

### 4.1 String

| Java（本项目出处） | TypeScript | 差异要点 |
| --- | --- | --- |
| `s.length()`（`OrderService.java:191`） | `s.length` | 方法有括号；JS 是属性 |
| `s.isEmpty()`（`Common.java:193`） | `s.length === 0` | 不 trim |
| `s.isBlank()`（`TradeRepository.java:94`） | `s.trim().length === 0` | Java 专有，含 Unicode 空白判定 |
| `s.trim()`（`OrderRefResolver.java:37`） | `s.trim()` | 一致；TS 另有 `trimStart`/`trimEnd` |
| `s.substring(a, b)`（`OrderService.java:217`） | `s.slice(a, b)` | Java 不支持负索引，越界抛异常；JS 支持负数、越界返回 `''` |
| `s.substring(n)`（`RequestContextFilter.java:103`） | `s.slice(n)` | 同上 |
| `s.charAt(i)` △ | `s[i]` | Java 返回 `char`（基本类型），越界抛异常；JS 越界返回 `undefined` |
| `s.contains(x)`（`OrderService.java:186`） | `s.includes(x)` | 语义一致 |
| `s.indexOf(x)` △ | `s.indexOf(x)` | 都返回 `-1` 表示未找到 |
| `s.startsWith(p)`（`RequestContextFilter.java:98`） | `s.startsWith(p)` | 一致；TS 另有 `endsWith` |
| `s.equals(t)`（`IdempotencyService.java:60`） | `s === t` | **必须用 equals，不能用 `==`** |
| `"X".equals(s)`（`HotelQueryService.java:94`） | `s === 'X'` | Yoda 写法是防 NPE 的惯用法，TS 不需要 |
| `s.equalsIgnoreCase(t)` △ | `s.toLowerCase() === t.toLowerCase()` | 本项目改用 `toUpperCase` + `equals` |
| `s.toLowerCase(Locale.ROOT)`（`HotelQueryService.java:273`） | `s.toLowerCase()` | `Locale.ROOT` 避免土耳其语 i 问题；TS 可用 `toLocaleLowerCase('en-US')` |
| `s.toUpperCase(Locale.ROOT)`（`OrderService.java:201`） | `s.toUpperCase()` | 同上 |
| `s.replace("-", "")`（`Common.java:135`） | `s.replaceAll('-', '')` | **Java 的 replace 是字面量全替换；JS 的 replace 只替换第一个** |
| `s.replaceAll(regex, rep)`（`RequestContextFilter.java:140`） | `s.replace(/re/g, rep)` | Java 参数是正则字符串；JS 要 `/g` |
| `s.split(",")`（`TradeRepository.java:168`） | `s.split(',')` | Java 参数是**正则**：`"."` 要写 `"\\."`；JS 字面量分割要注意尾空串保留 |
| `s.split("\\.")`（`RequestContextFilter.java:140`） | `s.split('.')` | Java 必须转义点号 |
| `s.matches(regex)`（`OrderRefResolver.java:50`） | `/^regex$/.test(s)` | **Java 是全匹配，JS test 是部分匹配，必须加锚点** |
| `Pattern.compile(re).matcher(s).matches()`（`Common.java:177-181`） | `/^re$/.test(s)` | Java 预编译正则可复用，性能更好 |
| `s.getBytes(UTF_8)`（`IdempotencyService.java:39`） | `new TextEncoder().encode(s)` | Java 返回 `byte[]`（有符号）；JS 返回 `Uint8Array`（无符号） |
| `String.valueOf(x)`（29 处，如 `OrderQueryService.java:67`） | `String(x)` / `` `${x}` `` | `null` 都变 `"null"` |
| `String.format("%02x", b)`（`IdempotencyService.java:41`） | `b.toString(16).padStart(2, '0')` | Java 对 `byte` 按 8 位补码处理（`-1` 输出 `ff` 而非 `ffffffff`）；JS 拿到的字节本就非负 |
| `String.format("%06d", n)`（`Common.java:137`） | `String(n).padStart(6, '0')` | 数字补零 |
| `String.join(",", list)`（`TradeRepository.java:338`） | `arr.join(',')` | 一致 |
| `s1 + s2`（`Common.java:135`） | `` `${s1}${s2}` `` | 编译器优化成 `StringBuilder`；循环里拼接仍建议显式 `StringBuilder` |
| `new StringBuilder().append(x).toString()`（`TradeRepository.java:319-332`） | `let s = ''; s += x` | JS 引擎已优化字符串拼接，不需要 StringBuilder |
| `s.trim().isEmpty()`（`Common.java:193`） | `!s.trim()` | Java 没有 truthy，必须显式比较 |

本项目**未使用**但高频：`s.indexOf`、`s.charAt`、`s.lastIndexOf`、`s.repeat`、`s.chars()`、`String.format` 的日期占位符。

### 4.2 数值

| Java（本项目出处） | TypeScript | 差异要点 |
| --- | --- | --- |
| `int` / `long` | `number` | JS 统一 float64；超过 2^53 丢精度，Java `long` 到 2^63 |
| `Integer` / `Long`（可为 null） | `number` 或 `null` | TS 严格模式必须显式处理 null |
| `boolean` | `boolean` | 完全一致 |
| `byte[]` | `Uint8Array` | Java 有符号 -128~127，JS 无符号 0~255 |
| `Integer.parseInt(s)`（`CancelPolicyEngine.java:90`） | `parseInt(s, 10)` / `Number(s)` | Java 遇非法字符抛异常；`parseInt` 截断、`Number` 返回 NaN |
| `Long.parseLong(s)`（`OrderRefResolver.java:52`） | `Number(s)` / `BigInt(s)` | 超大整数用 `BigInt` |
| `Integer.valueOf(s)`（`HotelQueryService.java:292`） | `Number(s)` | 返回包装类对象，可 null |
| `x.intValue()` / `x.longValue()`（`TradeRepository.java:86,183`） | `Math.trunc(x)` | 从 `Number` 拆箱；本项目用于 JDBC 拿到的 `Number` |
| `Integer.compare(a, b)`（`RequestContextFilter.java:146`） | `Math.sign(a - b)` | Java 8+ 推荐写法，避免减法溢出 |
| `Math.max(0L, a - b)`（`Common.java:125`） | `Math.max(0, a - b)` | 一致 |
| `Math.min(a, b)`（`HotelQueryService.java:155`） | `Math.min(a, b)` | 一致 |
| `a / b`（整数相除，`OrderService.java:91`） | `Math.floor(a / b)` | **Java 截断小数，JS 返回浮点** |
| `a % b`（`Common.java:137`） | `a % b` | 符号规则一致（跟随被除数） |
| `Integer.MAX_VALUE` / `Long.MAX_VALUE` △ | `2**31 - 1` / `Number.MAX_SAFE_INTEGER` | 概念相近但数值不同 |
| `NumberFormatException`（`OrderRefResolver.java:53`） | `NaN` 检查 | Java 用异常，JS 用哨兵值 |
| `BigDecimal.valueOf(95).movePointLeft(1)`（`HotelQueryService.java:262`） | `95 / 10` | JS 浮点在 10 的幂上精确；一般小数会失真 |
| `bigDecimal.compareTo(other)`（`HotelQueryService.java:264`） | `a - b` 的符号 | BigDecimal 不能用 `<`/`==` |
| `double` / `float` | `number` | 本项目**刻意禁用**在金额上 |

### 4.3 Math

| Java | TypeScript | 备注 |
| --- | --- | --- |
| `Math.max` / `Math.min` | 同名 | 一致 |
| `Math.abs` | 同名 | 一致 |
| `Math.floor` / `Math.ceil` / `Math.round` | 同名 | Java 的 `Math.round` 返回 `long`；正数一致，负数有差异（Java `-0.5` → `0`，JS → `-0`） |
| `Math.pow` / `Math.sqrt` | 同名 | 一致 |
| `Math.random()` △ | `Math.random()` | 返回 `[0,1)`；安全场景 Java 用 `SecureRandom`（`DocCipher.java:26`），JS 用 `crypto.getRandomValues` |
| `StrictMath` △ | 无 | 跨平台位级一致，一般用 `Math` |

### 4.4 数组、List 与 Deque

| Java（本项目出处） | TypeScript | 差异要点 |
| --- | --- | --- |
| `List<T>`（声明） | `T[]` | Java 用接口类型声明，必须配实现类 |
| `new ArrayList<>()`（26 处） | `[]` | Java 必须显式 new |
| `list.add(x)`（`HotelQueryService.java:121`） | `arr.push(x)` | 一致 |
| `list.get(i)`（`TradeRepository.java:42`） | `arr[i]` | Java 越界抛 `IndexOutOfBoundsException`；JS 返回 `undefined` |
| `list.set(i, v)` △ | `arr[i] = v` | 一致 |
| `list.size()`（多处） | `arr.length` | 方法 vs 属性 |
| `list.isEmpty()`（`OrderQueryService.java:59`） | `arr.length === 0` | 一致 |
| `list.contains(x)`（`CancelService.java:73`） | `arr.includes(x)` | 都用 `equals` / `===`，对象比引用 |
| `list.indexOf(x)` △ | `arr.indexOf(x)` | 一致 |
| `list.subList(a, b)`（`HotelQueryService.java:158`） | `arr.slice(a, b)` | **Java 返回视图（改原列表会联动），JS 返回浅拷贝**。本项目用 `new ArrayList<>(subList)` 显式拷贝 |
| `list.sort(cmp)`（`HotelQueryService.java:150`） | `arr.sort(cmp)` | 都是原地排序；Java 的 `List.sort` 保证稳定，JS 从 ES2019 起保证稳定 |
| `list.remove(int)` / `list.remove(obj)` △ | `arr.splice(i,1)` / 按值过滤 | Java 有两个重载，极易混；JS 一个 `splice` |
| `list.clear()` △ | `arr.length = 0` | 一致 |
| `for (X x : list)`（多处） | `for (const x of arr)` | **不是 `for...in`** |
| `list.forEach(x -> ...)` △ | `arr.forEach` | 一致 |
| `List.of()`（`HotelQueryService.java:157`） | `Object.freeze([])` | 不可变，且拒绝 null 元素 |
| `List.of(a, b)` △ | `[a, b] as const` | 同上 |
| `Arrays.asList(a, b)`（`OrderStatus.java:40`） | `[a, b]` | **固定长度**，`add` 会抛 `UnsupportedOperationException` |
| `Arrays.asList(str.split(","))`（`TradeRepository.java:168`） | `str.split(',')` | 数组转 List 的常见写法 |
| `Collections.nCopies(n, "?")`（`TradeRepository.java:338`） | `Array(n).fill('?')` | 返回不可变列表 |
| `new ArrayList<>(collection)`（`HotelQueryService.java:158`） | `[...collection]` | 拷贝构造 |
| `ids.toArray()`（`TradeRepository.java:341`） | `Array.from(ids)` | 集合转数组；注意 `toArray()` 返回 `Object[]` |
| `arr.length`（数组长度） | `arr.length` | 数组用属性，List 用方法 |
| `String[] args`（`InboundTradeApplication.java:10`） | `string[]` | 语法 `Type[] name` |
| `Object[]`（`TradeRepository.java:332`） | `unknown[]` | JDBC 可变参数的统一形状 |
| `Deque<Long>` + `addLast` / `pollFirst` / `peekFirst` | `number[]` + `push` / `shift` / `[0]` | `RateLimiter.java:12-18` 的滑动窗口；Deque 是双端队列，两端操作都 O(1) |
| `dq.isEmpty()` / `dq.size()` | `arr.length === 0` / `arr.length` | 一致 |
| `new ConcurrentLinkedDeque<>()` | `[]` | 线程安全版；单线程 JS 不需要 |
| `Collection<String>`（`TradeRepository.java:336`） | `Iterable<string>` / `Set<string>` | Java 用接口收参，`List`/`Set` 都能传 |

### 4.5 Set

| Java（本项目出处） | TypeScript | 差异要点 |
| --- | --- | --- |
| `Set<T>` | `Set<T>` | 一致 |
| `new LinkedHashSet<>()`（`HotelQueryService.java:84`） | `new Set()` | **JS 的 Set 本身就保插入序**，语义等价 |
| `new HashSet<>()` △ | `new Set()` | Java 无序；JS 实际有序，不要依赖 Java 的无序假设 |
| `set.add(x)`（`HotelQueryService.java:94`） | `set.add(x)` | 一致 |
| `set.contains(x)`（`HotelQueryService.java:97`） | `set.has(x)` | Java `contains`，JS `has` |
| `set.isEmpty()`（`HotelQueryService.java:110`） | `set.size === 0` | JS Set 没有 `isEmpty` |
| `set.size()` | `set.size` | 方法 vs 属性 |
| `Set.of(...)`（`HotelQueryService.java:41`） | `new Set([...])` | Java 不可变且拒绝 null；JS Set 可变 |
| `new ArrayList<>(set)`（`HotelQueryService.java:167`） | `[...set]` | Set 转 List/数组 |
| `TreeSet` △ | 无 | 需 `[...set].sort()` |

### 4.6 Map / Object

| Java（本项目出处） | TypeScript | 差异要点 |
| --- | --- | --- |
| `Map<String, Object>`（本项目的响应体标准形状） | `Record<string, unknown>` | **`Object` 在 Java 里是所有类型的根；TS 用 `unknown` 更安全** |
| `new HashMap<>()`（55 处） | `{}` / `new Map()` | Java 无序 |
| `new LinkedHashMap<>()`（13 处） | `{}` | 保插入序；JS 对象对字符串键也保插入序，但**整数样式的键会被提前排序** |
| `new TreeMap<>()`（`PaySignature.java:27`） | `Object.entries(o).sort()` | 按 key 排序，用于签名规范化 |
| `new ConcurrentHashMap<>()`（`Gateways.java:40`） | `new Map()` | 线程安全；单线程 JS 不需要 |
| `map.put(k, v)`（多处） | `obj[k] = v` / `m.set(k, v)` | 一致 |
| `map.get(k)`（多处） | `obj[k]` / `m.get(k)` | **Java 缺失返回 `null`；JS 返回 `undefined`** |
| `map.getOrDefault(k, d)` △ | `obj[k] ?? d` | 本项目未用，改用显式判空 |
| `map.containsKey(k)` △ | `Object.hasOwn(obj, k)` | 别用 `k in obj`（会命中原型链） |
| `map.computeIfAbsent(k, f)`（`RateLimiter.java:12`） | `obj[k] ??= f()` | 语义接近；Java 把 null 值也视为"不存在" |
| `map.entrySet()`（`HotelQueryService.java:128`） | `Object.entries(obj)` | 返回可遍历的键值对集合 |
| `map.values()`（`HotelQueryService.java:117`） | `Object.values(obj)` | 顺序跟随实现类（`HashMap` 无序） |
| `map.keySet()` △ | `Object.keys(obj)` | 一致 |
| `Map.Entry<K,V>`（`HotelQueryService.java:128`） | `[k, v]` 元组 | `e.getKey()` / `e.getValue()` vs 解构 `const [k, v]` |
| `Map.of(k1, v1, ...)`（`QuoteService.java:105`） | `{ k1: v1 }` | **不可变且 value 不能为 null** |
| `map.remove(k)`（`PaySignature.java:29`） | `delete obj[k]` | 一致 |
| `map.size()` | `Object.keys(obj).length` | 方法 vs 计算 |
| `object.toString()`（record 自动生成） | `JSON.stringify(obj)` | Java 默认 `类名@hash`，只有 record 才有可读输出 |
| `obj.equals(other)`（record 自动生成） | 深比较库 | TS 对象比较永远按引用 |
| `hashCode()`（record 自动生成） | 无 | TS 没有哈希码概念 |
| `Objects.nonNull(x)`（`HotelQueryService.java:89`） | `x != null` | 方法引用形式的判空 |
| `Objects.equals(a, b)` △ | `a === b`（注意 null） | 空安全的 equals |

### 4.7 时间

| Java（本项目出处） | TypeScript | 差异要点 |
| --- | --- | --- |
| `System.currentTimeMillis()`（23 处） | `Date.now()` | 都是 epoch 毫秒，完全等价 |
| `Instant.now()`（`Common.java:137`） | `new Date()` / `Temporal.Now.instant()` | `Instant` 是时间点 |
| `Instant.ofEpochMilli(ms)`（`CancelPolicyEngine.java:95`） | `new Date(ms)` | `Date` ≈ `Instant`，不是"本地时间" |
| `instant.atZone(zone).toLocalDate()`（`CancelPolicyEngine.java:95`） | `dayjs(ms).tz(tz).format('YYYY-MM-DD')` | 见 `apps/h5/src/lib/date.ts:22` 的 `parts()` |
| `localDate.atTime(h, m).atZone(zone).toInstant().toEpochMilli()`（`CancelPolicyEngine.java:96`） | `dayjs.tz(date + ' ' + hh + ':' + mm, tz).valueOf()` | 需要"某时区某天的某时刻 → 时间点"，dayjs 要装 `timezone` 插件 |
| `ZoneId.of("Asia/Shanghai")`（`CancelPolicyEngine.java:93`） | `'Asia/Shanghai'` 传给 `Intl`/dayjs | IANA 字符串两边通用 |
| `DateTimeFormatter.ofPattern("yyyyMMddHHmmss").withZone(zone)`（`Common.java:132`） | `dayjs(ms).tz(tz).format('YYYYMMDDHHmmss')` | 模式串语法不同：Java `yyyy`/`MM`/`dd`/`HH`/`mm`/`ss`，dayjs 一致但大小写含义不同 |
| `DateTimeFormatter` 线程安全 | — | `SimpleDateFormat` 不线程安全，本项目 0 处引用 |
| `Duration.ofMillis(n)`（`RedisRateLimiter.java:22`） | 直接传毫秒数 | JS 所有时间 API 都用毫秒 |
| `LocalDate` / `LocalDateTime`（测试用） | `PlainDate` 字符串 | JS 无日历日类型，本项目前端用 `'YYYY-MM-DD'` 模拟 |
| `new Date()` / `Calendar` | `new Date()` | 本项目 0 处引用，全用 `java.time` |
| 时间戳比较 `a < b` | `a < b` | 都是数字，直接比 |

### 4.8 正则（`java.util.regex` ↔ `RegExp`）

| Java（本项目出处） | TypeScript | 差异要点 |
| --- | --- | --- |
| `Pattern.compile("^[a-zA-Z]{2,3}(-[a-zA-Z0-9]{2,8})*$")`（`Common.java:177`） | `/^[a-zA-Z]{2,3}(-[a-zA-Z0-9]{2,8})*$/` | Java 字符串里反斜杠要写两次 |
| `pattern.matcher(s).matches()`（`Common.java:181`） | `/^...$/.test(s)` | **`matches` 是全匹配**，`test` 是部分匹配；拿同一串正则直接 `test` 会变成子串匹配 |
| `pattern.matcher(s).find()` △ | `/re/.test(s)` | 才是部分匹配语义 |
| `matcher.group(1)`（`CancelPolicyEngine.java:90`） | `s.match(re)?.[1]` | Java 先 `matches()` 再用 group；JS 一次 `match` |
| `matcher.groupCount()` △ | `re.exec(s)` 数组长度 | — |
| `s.replaceAll(re, rep)`（`RequestContextFilter.java:140`） | `s.replace(re, rep)`（带 `/g`） | Java 默认全局替换 |
| `s.replaceFirst(re, rep)` △ | `s.replace(re, rep)`（不带 `/g`） | — |
| `Pattern.CASE_INSENSITIVE` △ | `/i` | — |
| `Pattern.MULTILINE` △ | `/m` | — |
| `Pattern.DOTALL` △ | `/s` | — |
| `Pattern.quote(s)` △ | 手写转义 | 把字面量转成安全正则 |
| `(?<name>...)` 命名分组 | `(?<name>...)` | 两边语法一致（JS 需 ES2018+） |
| `\p{L}` Unicode 类 | `/\p{L}/u` | JS 必须加 `u` 标志 |

本项目的正则都很短：`^[a-zA-Z]{2,3}(-[a-zA-Z0-9]{2,8})*$`（语言标签，`Common.java:177`）、`^HOTEL_LOCAL_DAY_(\d{1,2}):(\d{2})$`（截止规则，`CancelPolicyEngine.java:44`）、`^[A-Za-z0-9]{5,20}$`（证件号，`OrderService.java:30`）。

### 4.9 Stream ↔ Array 方法

| Java Stream | TypeScript | 备注 |
| --- | --- | --- |
| `.stream()` | 直接是数组 | Java 需要显式开启 |
| `.filter(p)`（`CancelPolicyEngine.java:151`） | `.filter(p)` | 惰性；JS 立即求值 |
| `.map(f)`（`HotelQueryService.java:86`） | `.map(f)` | 一致 |
| `.mapToInt(f)`（`CancelPolicyEngine.java:100`） | `.map(f)` | Java 是为了避免装箱 |
| `.forEach(f)`（`HotelQueryService.java:86`） | `.forEach(f)` | 终止操作 |
| `.findFirst()`（`CancelPolicyEngine.java:152`） | `.find(f)` / `arr[0]` | 返回 `Optional`，不是元素本身 |
| `.max(cmp)`（`CancelPolicyEngine.java:169`） | `.reduce((a,b) => cmp(b,a)<0?b:a)` | 返回 `Optional` |
| `.max()`（`CancelPolicyEngine.java:101`，IntStream） | `Math.max(...arr)` | 空集合返回 `OptionalInt.empty()`；`Math.max()` 返回 `-Infinity` |
| `.orElse(v)`（`CancelPolicyEngine.java:101`） | `?? v` | 空时用默认值 |
| `.orElseGet(f)`（`CancelPolicyEngine.java:153`） | `?? f()` | 空时才计算，惰性 |
| `.sorted()` △ | `.sort()` | Stream 返回新流，不原地改 |
| `.collect(Collectors.toList())` △ | 直接得到数组 | 本项目没用到 collect，都用 `forEach` 手工收集 |
| `.anyMatch(p)` / `.allMatch(p)` △ | `.some(p)` / `.every(p)` | — |
| `.reduce(...)` △ | `.reduce(...)` | — |
| `.count()` △ | `.length` | — |
| `.distinct()` △ | `[...new Set(arr)]` | — |
| `.limit(n)` / `.skip(n)` △ | `.slice(...)` | — |

### 4.10 编码、加密与字节

本项目大量使用，前端的 Web Crypto 可以一一对上：

| Java（本项目出处） | TypeScript | 差异要点 |
| --- | --- | --- |
| `UUID.randomUUID().toString()`（`Common.java:135`） | `crypto.randomUUID()` | 格式一致（含连字符） |
| `Base64.getEncoder().encodeToString(bytes)`（`DocCipher.java:53`） | `btoa(String.fromCharCode(...bytes))` | 大数组要分批，否则爆栈 |
| `Base64.getUrlDecoder().decode(s)`（`OrderQueryService.java:96`） | `atob(s.replace(/-/g,'+').replace(/_/g,'/'))` | URL-safe Base64 要换字符 |
| `Base64.getUrlEncoder().withoutPadding()`（`OrderQueryService.java:107`） | `btoa(s).replace(/\+/g,'-').replace(/\//g,'_').replace(/=+$/,'')` | 去掉 `=` 填充 |
| `MessageDigest.getInstance("SHA-256")`（`IdempotencyService.java:38`） | `await crypto.subtle.digest('SHA-256', bytes)` | JS 是异步 |
| `Mac.getInstance("HmacSHA256")`（`PaySignature.java:38`） | `crypto.subtle.sign('HMAC', key, data)` | 一致 |
| `MessageDigest.isEqual(a, b)`（`PaySignature.java:51`） | 手写常量时间比较 | **防时序攻击**，不能用 `===` |
| `Cipher.getInstance("AES/GCM/NoPadding")`（`DocCipher.java:40`） | `crypto.subtle.encrypt({name:'AES-GCM', iv}, key, data)` | 格式一致：IV + 密文 + tag |
| `SecureRandom.nextBytes(iv)`（`DocCipher.java:39`） | `crypto.getRandomValues(iv)` | 都是密码学安全随机 |
| `ByteBuffer.allocate(n).put(a).put(b).array()`（`DocCipher.java:43`） | `new Uint8Array([...a, ...b])` | 拼接字节数组 |
| `StandardCharsets.UTF_8` | `'utf-8'`（TextEncoder 默认） | 一致 |

### 4.11 空值处理

| Java | TypeScript | 差异要点 |
| --- | --- | --- |
| `x == null`（大量） | `x == null`（同时含 undefined） | Java 只有 null |
| `x != null && x.length() > 0` | `x?.length` / `x` | Java 无可选链，必须显式判空 |
| `Objects.nonNull(x)` | `x != null` | 方法引用形式 |
| `Boolean.TRUE.equals(x)`（`OrderService.java:204`） | `x === true` | 包装类判空的安全写法 |
| `value == null ? 0L : value`（`TradeRepository.java:294`） | `value ?? 0` | 拆箱前的兜底 |
| `Optional<T>` △ | `T` 或 `undefined` | 本项目 0 处使用，统一用 null + 显式判空 |
| `@NotNull` / `@NotBlank` | zod 校验 | Java 运行时校验，TS 需额外库 |

## 五、十个必踩的坑

按踩坑概率排序，每条都对应本项目的真实代码。

1. **用 `==` 比较字符串或包装类。** 必须 `.equals()`。`Integer` 在 -128~127 有缓存，`==` 时对时错。
2. **整数除法静默截断。** `(checkOut - checkIn) / 86400000` 在 Java 是整数除法；TS 工程师会以为是浮点。想要小数必须显式转 `double`。
3. **`String.replace` 和 `replaceAll` 语义反了。** Java 的 `replace` 是字面量全替换，`replaceAll` 才是正则；JS 正好相反（`replace` 只换第一个）。
4. **`String.matches` 是全匹配。** 照搬成 `/re/.test(s)` 会变成部分匹配，校验直接失效。
5. **集合必须选实现类。** `List<T> x = new ArrayList<>()`；`Map` 保序要 `LinkedHashMap`，线程安全要 `ConcurrentHashMap`。没有"一个 Map 走天下"。
6. **`subList` 是视图不是拷贝。** 改子列表会影响原列表，原列表结构变化会让视图失效。本项目用 `new ArrayList<>(subList)` 规避。
7. **`List.of` / `Map.of` 拒绝 `null`。** 构造响应体时如果某个字段可能为 null，必须用 `HashMap` + `put`。
8. **`int` 默认值是 `0` 不是 `null`。** 数据库 NULL 读成 `getInt` 会变 0，制造"0 星级 / 0 分"假数据。本项目改用 `getObject` + `Number` 判空（`TradeRepository.java:172-183` 的注释专门讲了这个坑）。
9. **`ThreadLocal` 不清理会串用户。** 线程池复用线程，`finally` 里必须 `clear()`。
10. **checked exception 会污染签名。** 业务异常一律继承 `RuntimeException`，否则每个调用方都得 `throws`。

再补四个语言层面的直觉差异：

- **没有 truthy/falsy**：`if (list)` 编译不过，必须 `if (!list.isEmpty())`
- **没有可选链**：`a?.b?.c` 要写成 `if (a != null && a.getB() != null) ...`，或者用 `Optional`（本项目不用）
- **没有解构**：`const { a, b } = obj` 要写成 `obj.getA()`、`obj.getB()`，record 则是 `obj.a()`、`obj.b()`
- **`instanceof` 而不是 `typeof`**：Java 是名义类型，`x instanceof HotelInfo` 判断的是类；TS 是结构化类型，常用 `typeof`/`in`/判别联合。本项目 0 处使用 `instanceof`

## 六、读完自检清单

能答出下面 12 个问题，就可以顺畅读本项目的 Java 代码了：

1. `long` 和 `Long` 的区别是什么？为什么 `Model.Order.paidAt` 用 `Long` 而 `totalAmountMinor` 用 `long`？
2. `"FREE".equals(x)` 为什么把常量写在前面？TS 里为什么不需要？
3. `(checkOutAt - checkInAt) / 86_400_000L` 如果两个时间差 1.5 天，结果是多少？
4. `s.replace("-", "")` 对应的 TS 是 `replace` 还是 `replaceAll`？为什么？
5. 为什么 `data.put("refund", block.refund())` 用 `HashMap` 而不能用 `Map.of`？
6. `filtered.subList(skip, end)` 之后为什么还要 `new ArrayList<>(...)`？
7. `Predicate<HotelInfo>` 的 `.and()` 链在 TS 里怎么表达？
8. `record` 自动生成了哪些成员？为什么访问字段要写 `req.quoteId()` 而不是 `req.quoteId`？
9. `switch (this) { case CREATED -> ... }` 和冒号式 `switch` 有什么行为差异？
10. `ThreadLocal` 不调用 `clear()` 会发生什么？TS 里有什么类似的机制？
11. `@Value("${app.pay-timeout-minutes:15}")` 里的 `:15` 是什么意思？
12. 为什么金额用 `long` 存"分"，而不是 `BigDecimal` 或 `double`？

## 七、附录 A：八种基本类型与取值范围

### 7.1 总表

| 类型 | 位宽 | 字节 | 取值范围 | 默认值 | 字面量 | TS 对应 |
|---|---|---|---|---|---|---|
| `byte` | 8 位有符号补码 | 1 | -128 ~ 127 | `0` | `(byte) 0x1F` | `number`（二进制场景对应 `Uint8Array` 元素） |
| `short` | 16 位有符号补码 | 2 | -32,768 ~ 32,767 | `0` | `(short) 1` | `number` |
| `int` | 32 位有符号补码 | 4 | -2,147,483,648 ~ 2,147,483,647（±21.47 亿） | `0` | `42`、`0x2A`、`0b101010` | `number` |
| `long` | 64 位有符号补码 | 8 | -9,223,372,036,854,775,808 ~ 9,223,372,036,854,775,807（±922 京） | `0L` | `42L`、`86_400_000L` | `number`（超 2^53 需 `BigInt`） |
| `float` | 32 位 IEEE 754 | 4 | ±1.4E-45 ~ ±3.4028235E38，有效约 7 位十进制 | `0.0f` | `1.5f` | `number`（JS 无单精度） |
| `double` | 64 位 IEEE 754 | 8 | ±4.9E-324 ~ ±1.7976931348623157E308，有效 15~17 位 | `0.0d` | `1.5`、`1.5d` | `number`（就是它） |
| `char` | 16 位**无符号**（UTF-16 code unit） | 2 | `\u0000` ~ `\uffff`（0 ~ 65,535） | `\u0000` | `'A'`、`'\u4e2d'` | `string` 的单字符（无独立类型） |
| `boolean` | JVM 规范未规定 | 数组 1 / 字段与局部变量 4 | `true`、`false` | `false` | `true` | `boolean` |

分类记法：整数 4 种（`byte`/`short`/`int`/`long`）+ 浮点 2 种（`float`/`double`）+ 字符 1 种（`char`）+ 布尔 1 种（`boolean`）。

### 7.2 三条容易记错的规则

- **范围公式**：n 位有符号整数是 `-2^(n-1)` ~ `2^(n-1)-1`（负数比正数多一个，因为 `0` 占正数侧）。`char` 是唯一的无符号整型，`0` ~ `2^16-1`，它既不是 `int` 也不能隐式转 `byte`/`short`。
- **溢出静默回绕**：Java 整数溢出**不抛异常**。`Integer.MAX_VALUE + 1 == Integer.MIN_VALUE`。要检测就用 `Math.addExact` / `Math.multiplyExact`（溢出抛 `ArithmeticException`）。JS 的 `Number.MAX_SAFE_INTEGER + 1` 同样静默，但原因是 float64 精度丢失，不是位宽回绕。
- **浮点与 JS 完全同构**：`float`/`double` 都是 IEEE 754，都有 `NaN`、`±Infinity`、`-0.0`，`0.1 + 0.2` 同样等于 `0.30000000000000004`。所以浮点不能 `==` 比较，要 `Math.abs(a - b) < 1e-9`。
- **`boolean` 不能当数字用**：C 里 `if (x)` 可以，Java 里 `x` 必须是 `boolean`，且 `boolean` 与 `int` 不能互转。这就是为什么本项目处处写 `if (count > 0)`、`if (!list.isEmpty())`。

### 7.3 包装类与自动装箱

8 种基本类型各有一个包装类：`Byte`、`Short`、`Integer`、`Long`、`Float`、`Double`、`Character`、`Boolean`（注意 `int`→`Integer`、`char`→`Character`，名字不同构）。

- **集合和泛型只能装包装类**：`List<int>` 编译不过，必须 `List<Integer>`——因为泛型会被擦除成 `Object`。
- **包装类可以为 `null`**，基本类型不能。拆箱 `null` 直接 NPE，这是线上最常见的异常之一。
- **`Integer` 缓存 -128~127**：`Integer.valueOf(127) == Integer.valueOf(127)` 是 `true`，`1000` 是 `false`。`Long` 同理。所以包装类比较**一律 `.equals()`**，或者先拆箱成基本类型再 `==`。
- **循环里累加用基本类型**：`Long sum` 每轮都装箱/拆箱，性能差一个量级。

TS 对照：`Integer`/`Long` 是 `number | null`，`Boolean` 是 `boolean | null`。TS 的数字没有基本/装箱之分，也没有缓存陷阱——`===` 永远是值比较。

### 7.4 本项目实际用到哪几种

- `int`（90 处）—— 状态码、数量、分页参数、版本号分段
- `long`（242 处）—— epoch 毫秒时间戳、金额"分"、订单号
- `boolean`（39 处）—— 标志位
- `byte`（12 处，其中 `byte[]` 9 处）—— 摘要、密文、HMAC 输出
- 包装类 `Integer`/`Long`/`Boolean` —— 数据库可空列（`Integer star`、`Long paidAt`）、可选入参
- **0 处 `short` / `float` / `double` / `char`**。`double` 唯一一次出现是 `Model.java:19` 注释里的"禁止使用 `double` 表示金额"

## 八、附录 B：常用数据结构与选型

### 8.1 五个接口的契约

先用接口声明，再用实现 `new`，这是 Java 集合的固定写法。

| 接口 | 语义 | 允许重复 | 是否有序 | 允许 null | 本项目用的实现 |
|---|---|---|---|---|---|
| `List<E>` | 带下标的序列 | 允许 | 按索引 | 允许 | `ArrayList` |
| `Set<E>` | 不重复集合 | 不允许 | 取决于实现 | `HashSet` 允许一个 | `LinkedHashSet`、`Set.of` |
| `Map<K,V>` | 键值映射 | key 不重复 | 取决于实现 | `HashMap` 允许一个 null key | `HashMap`、`LinkedHashMap`、`TreeMap`、`ConcurrentHashMap` |
| `Queue<E>` | 队列（FIFO） | 允许 | 是 | `ArrayDeque` 不允许 | 无 |
| `Deque<E>` | 双端队列 / 栈（LIFO） | 允许 | 是 | `ArrayDeque` 不允许 | `ConcurrentLinkedDeque` |

### 8.2 实现类全表

| 实现 | 底层结构 | 随机访问 | 增删 | 顺序 | 线程安全 | 适用场景 |
|---|---|---|---|---|---|---|
| `ArrayList` | 动态数组，容量 1.5 倍增长 | O(1) | 尾部摊还 O(1)，中间 O(n) | 插入顺序 | 否 | **默认 List**。读多写少、需要下标或排序 |
| `LinkedList` | 双向链表 | O(n) | 已知节点处 O(1) | 插入顺序 | 否 | 频繁两端进出（但 `ArrayDeque` 更快）。实际几乎总该换掉 |
| `ArrayDeque` | 环形数组 | 两端 O(1) | 两端摊还 O(1) | 插入顺序 | 否 | **栈 / 队列首选**，比 `Stack`、`LinkedList` 都快 |
| `PriorityQueue` | 二叉堆 | 堆顶 O(1) | O(log n) | 按优先级出队 | 否 | 取 Top N、定时任务调度 |
| `HashSet` | 内部包一个 `HashMap` | O(1) 平均 | O(1) 平均 | **无序** | 否 | 去重、存在性判断、白名单 |
| `LinkedHashSet` | `HashMap` + 双向链表 | O(1) 平均 | O(1) 平均 | **插入顺序** | 否 | 去重且必须保序（归一化用户输入） |
| `TreeSet` | 红黑树 | O(log n) | O(log n) | **按元素排序** | 否 | 有序去重、范围查询 |
| `HashMap` | 数组 + 链表（桶 ≥ 8 且容量 ≥ 64 时转红黑树） | O(1) 平均、O(log n) 最坏 | 同左 | **无序** | 否 | **默认 Map**。允许一个 null key |
| `LinkedHashMap` | `HashMap` + 双向链表 | O(1) 平均 | O(1) 平均 | **插入顺序**（可设访问顺序） | 否 | 要稳定 JSON 字段顺序；`accessOrder=true` 可做 LRU |
| `TreeMap` | 红黑树 | O(log n) | O(log n) | **按 key 排序** | 否 | 签名规范化、范围查询。不允许 null key |
| `ConcurrentHashMap` | CAS + 桶头 `synchronized` | O(1) 平均 | O(1) 平均 | 无序 | **是** | 多线程共享缓存、计数器。不允许 null key/value |
| `CopyOnWriteArrayList` | 写时复制整个数组 | O(1) | 写 O(n) | 插入顺序 | **是** | 读极多写极少的监听器列表 |
| `Vector` / `Hashtable` / `Stack` | 数组 / 哈希表 + 方法级 `synchronized` | — | — | — | 是 | **遗留类，不要用**。换 `ArrayList`、`HashMap`、`ArrayDeque` |
| 数组 `T[]` | 定长连续内存 | O(1) | 不可增删 | 按索引 | 否 | 性能敏感缓冲、`byte[]`、JDBC 参数 |

补充两个非集合的序列类型：`String` 是不可变字符序列（`+=` 在循环里是 O(n²)）；`StringBuilder` 是可变字符序列，循环拼接必须用它。

### 8.3 六个必须记住的陷阱

- **`HashMap` 的 key 必须正确实现 `hashCode` + `equals`**。自定义类忘了重写，`get` 永远返回 `null`。`record` 会自动生成，这正是它适合做 key 的原因。TS 的 `Map` 按引用比 key，没这层要求。
- **遍历中改集合抛 `ConcurrentModificationException`**（fail-fast）。要删就 `removeIf(...)` 或 `Iterator.remove()`。
- **`Arrays.asList(arr)` 是定长视图**：`add`/`remove` 抛 `UnsupportedOperationException`，`set` 可以。要可变就 `new ArrayList<>(Arrays.asList(...))`。
- **`List.of` / `Set.of` / `Map.of` 不可变且拒绝 `null`**，塞 `null` 直接 NPE。本项目响应组装用 `HashMap` + `put`，正是因为值可能是 `null`。
- **`subList` 是视图不是拷贝**：改子列表会改原列表，且原列表结构变化后子列表操作会抛异常。要独立副本得 `new ArrayList<>(list.subList(a, b))`。
- **`Map.get` 返回 `null` 无法区分"键不存在"和"值为 null"**。需要区分用 `containsKey`；只是要默认值用 `getOrDefault(k, v)`；要懒初始化用 `computeIfAbsent(k, fn)`。

### 8.4 选型口诀

1. **先定接口**：增删改查用 `List`，去重用 `Set`，按 key 取用 `Map`，排队/撤销用 `Queue`/`Deque`
2. **再定实现**：默认 `ArrayList` / `HashMap`；要保序 `LinkedHashSet` / `LinkedHashMap`；要排序 `TreeSet` / `TreeMap`；多线程 `ConcurrentHashMap`；栈/队列 `ArrayDeque`
3. **`LinkedList` 几乎总是错的**——需要两端操作就用 `ArrayDeque`
4. **只看不改就 `List.of` / `Set.of`**，既省内存又天然线程安全

## 九、附录 C：三大高频集合的方法全表与真实用例

### 9.1 用量排行（本仓库实测）

| 排名 | 抽象 | 接口声明数 | 具体实现（`new` 次数） | 主战场 |
|---|---|---|---|---|
| 1 | `Map<K,V>` | 187 | `HashMap` 55、`LinkedHashMap` 13、`ConcurrentHashMap` 3、`TreeMap` 1 | 响应体组装（`.put` 268 次）、按 ID 批量回填 |
| 2 | `List<E>` | 88 | `ArrayList` 26、`Arrays.asList` 6、`List.of` 1 | 分页切片、批量装配、排序 |
| 3 | `Set<E>` | 8 | `LinkedHashSet` 4、`Set.of` 2 | 入参去重保序、白名单校验、IN 查询去重 |
| 4 | `Deque<E>` | 2 | `ConcurrentLinkedDeque` 1 | 滑动窗口限流 |

`LinkedList`、`HashSet`、`TreeSet`、`ArrayDeque`、`Queue` 全部 0 处——不是它们没用，而是本项目规模下"默认 `ArrayList`/`HashMap` + 需要保序就 `Linked*`"已经覆盖了全部需求。

### 9.2 Map：绝对主力

三个真实用例，分别对应三种实现：

```java
// ① LinkedHashMap：响应体字段顺序必须与接口契约一致，JSON 才有稳定形状
Map<String, Object> data = new LinkedHashMap<>();            // HotelQueryService.java:174
data.put("currency", CURRENCY);
```

```java
// ② TreeMap：签名规范化。TreeMap 按 key 字典序排，才能保证"字段先后不同、签名相同"
Map<String, Object> sorted = new TreeMap<>();                 // PaySignature.java:27
node.fields().forEachRemaining(e -> sorted.put(e.getKey(), ...));
sorted.remove("sign");
```

```java
// ③ ConcurrentHashMap：限流的滑动窗口。computeIfAbsent 原子创建，再对 value 加锁
private final Map<String, Deque<Long>> windows = new ConcurrentHashMap<>();   // RateLimiter.java:7
Deque<Long> dq = windows.computeIfAbsent(key, k -> new ConcurrentLinkedDeque<>());
synchronized (dq) {
    while (!dq.isEmpty() && now - dq.peekFirst() >= windowMillis) dq.pollFirst();
    dq.addLast(now);
}
```

还有一个最值钱的模式——**Set 去重 + Map 回填，把嵌套查表从 O(n×m) 降到 O(n)**：

```java
Set<String> hotelIds = new LinkedHashSet<>();                 // OrderQueryService.java:48
for (Model.Order o : rows) hotelIds.add(o.getHotelId());
Map<String, Model.HotelInfo> hotels = repo.findHotelsByIds(hotelIds);
// 之后 hotels.get(o.getHotelId()) 是 O(1)，而不是每行再查一次库
```

`findHotelsByIds` 内部的 `IN (...)` 占位符也是集合算出来的（`TradeRepository.java:338`）：

```java
String placeholders = String.join(",", Collections.nCopies(ids.size(), "?"));
```

Map 方法表：

| 分组 | 方法 | 说明 | JS 对照 |
|---|---|---|---|
| 读 | `get(k)` | 不存在返回 `null` | `map.get(k)` |
| 读 | `getOrDefault(k, d)` | 不存在返回默认值 | `map.get(k) ?? d` |
| 读 | `containsKey(k)` / `containsValue(v)` | 存在性判断 | `map.has(k)` |
| 读 | `size()` / `isEmpty()` | 大小 | `map.size` |
| 遍历 | `keySet()` | key 集合，可 `for...of` 式遍历 | `map.keys()` |
| 遍历 | `values()` | value 集合（本项目 `HotelQueryService.java:117`） | `map.values()` |
| 遍历 | `entrySet()` | 键值对集合，遍历时同时取 k/v | `map.entries()` |
| 遍历 | `forEach((k, v) -> ...)` | 函数式遍历 | `map.forEach(...)` |
| 写 | `put(k, v)` | 覆盖旧值并**返回旧值** | `map.set(k, v)` |
| 写 | `putIfAbsent(k, v)` | 不存在才放 | `if (!map.has(k)) map.set(...)` |
| 写 | `putAll(m)` | 合并 | `Object.assign` 语义 |
| 写 | `computeIfAbsent(k, fn)` | 不存在则用 `fn` 算出并放入，**原子** | `if (!map.has(k)) map.set(k, fn(k))` |
| 写 | `computeIfPresent(k, fn)` | 存在才重算 | — |
| 写 | `merge(k, v, fn)` | 存在则 `fn(旧值, 新值)`，常用于计数 `merge(k,1,Integer::sum)` | `map.set(k, (map.get(k) ?? 0) + 1)` |
| 删 | `remove(k)` | 删并返回旧值 | `map.delete(k)` |
| 删 | `remove(k, v)` | 值匹配才删 | — |
| 替换 | `replace(k, v)` / `replace(k, old, new)` | 替换 | `map.set` |
| 构造 | `new HashMap<>()` | 无序，允许一个 null key | `new Map()` |
| 构造 | `new LinkedHashMap<>()` | **插入顺序**，JSON 稳定 | `new Map()`（JS 也是插入顺序） |
| 构造 | `new TreeMap<>()` | 按 key 排序，不允许 null key | 需 `[...map].sort()` |
| 构造 | `new ConcurrentHashMap<>()` | 线程安全，不允许 null key/value | 无直接对应 |
| 构造 | `Map.of(k1, v1, ...)` | 不可变，最多 10 对，**拒绝 null** | 字面量对象 |

注意 `put` 返回旧值是 Java 特有的（TS 的 `set` 返回 Map 本身），可以写 `if (map.put(k, v) != null) throw ...` 做重复检测。

### 9.3 List：装配线

```java
// 分页切片：subList 是视图，必须 new ArrayList 包一层才是独立副本
int end = Math.min(skip + pageSize + 1, totalCount);           // HotelQueryService.java:155
List<Model.HotelInfo> page = skip >= totalCount
        ? List.of()                                            // 空页用不可变单例，零分配
        : new ArrayList<>(filtered.subList(skip, end));
boolean hasMore = page.size() > pageSize;
if (hasMore) page = new ArrayList<>(page.subList(0, pageSize));
```

```java
// 批量装配：先 new ArrayList，循环 add，再整个塞进 Map
List<Map<String, Object>> items = new ArrayList<>();           // HotelQueryService.java:163
for (Model.HotelInfo hotel : page) items.add(item(hotel, nights));
```

```java
// 状态机用 Arrays.asList 声明"可去往的下一状态"，配合 contains 做校验
private static final List<OrderStatus> PENDING_PAY_NEXT = Arrays.asList(PAID, CLOSED);   // OrderStatus.java:40
```

List 方法表：

| 分组 | 方法 | 说明 | JS 对照 |
|---|---|---|---|
| 读 | `get(i)` | 越界抛 `IndexOutOfBoundsException` | `arr[i]` |
| 读 | `size()` | 长度 | `arr.length` |
| 读 | `isEmpty()` | 是否为空（**别用 `size()==0`**） | `arr.length === 0` |
| 读 | `indexOf(o)` / `lastIndexOf(o)` | 找不到返回 `-1` | `indexOf` / `lastIndexOf` |
| 读 | `contains(o)` | 内部是线性扫描 O(n)，**不是** O(1) | `includes` |
| 读 | `subList(a, b)` | **左闭右开视图**，改它等于改原表 | `slice(a, b)`（但是拷贝） |
| 读 | `toArray()` / `toArray(T[])` | 转数组，后者带类型 | `[...arr]` |
| 增 | `add(e)` / `add(i, e)` | 尾部摊还 O(1)，中间 O(n) | `push` / `splice` |
| 增 | `addAll(c)` | 合并 | `concat` / `push(...c)` |
| 改 | `set(i, e)` | 返回被替换的旧值 | `arr[i] = e` |
| 改 | `sort(cmp)` | **原地排**，返回 void（`List.sort`） | `arr.sort(cmp)` |
| 改 | `replaceAll(fn)` | 每个元素过一遍函数 | `arr.map`（但是原地） |
| 删 | `remove(i)` / `remove(o)` | 传 `int` 按下标，传对象按值——重载陷阱 | `splice` / `filter` |
| 删 | `removeIf(pred)` | 安全批量删，替代迭代器 | `arr = arr.filter(x => !p(x))` |
| 删 | `retainAll(c)` / `removeAll(c)` | 求交集 / 求差集 | `filter(includes)` |
| 删 | `clear()` | 清空 | `arr.length = 0` |
| 遍历 | `forEach(fn)` / `stream()` | 函数式 / 流式 | `arr.forEach` / 链式 |

### 9.4 Set：去重与校验

```java
// 去重 + 保序 + 归一化：stream 过滤掉脏值，method reference 当 Consumer
Set<String> zoneSel = new LinkedHashSet<>();                   // HotelQueryService.java:84
zones.stream().filter(s -> s != null && !s.isBlank()).map(String::trim).forEach(zoneSel::add);
```

```java
// 白名单：不可变 Set 当常量表，O(1) 命中判断
private static final Set<String> SORTS = Set.of("recommended", "priceAsc", "priceDesc", "scoreDesc");
if (!SORTS.contains(sort)) throw invalid("sort");              // HotelQueryService.java:41
```

Set 方法表：

| 分组 | 方法 | 说明 | JS 对照 |
|---|---|---|---|
| 读 | `contains(o)` | O(1) 平均，用 `hashCode` 定位 | `set.has(o)` |
| 读 | `size()` / `isEmpty()` | 大小 | `set.size` |
| 增 | `add(e)` | **返回 `boolean`**：已存在返回 `false` 且不覆盖 | `set.add(e)` 返回 Set |
| 增 | `addAll(c)` | 并集 | 循环 `add` |
| 删 | `remove(o)` | 返回是否真删掉了 | `set.delete(o)` |
| 删 | `removeAll(c)` | 差集 | 循环 `delete` |
| 删 | `retainAll(c)` | 交集 | `new Set([...a].filter(x => b.has(x)))` |
| 读 | `containsAll(c)` | 是否包含全部 | `c.every(x => set.has(x))` |
| 遍历 | `forEach` / `stream` / `iterator` | 无序实现的遍历顺序不可预测 | `for...of` |
| 构造 | `new LinkedHashSet<>()` | **插入顺序**，去重又保序 | `new Set()`（JS 也是插入顺序） |
| 构造 | `Set.of(...)` | 不可变、拒绝 null、**拒绝重复元素**（重复直接抛 `IllegalArgumentException`） | `new Set([...])` |

`Set.of` 遇到重复元素是抛异常而不是去重，这是初始化常量表时的常见翻车点。

### 9.5 Deque：唯一的技术性需求

```java
// 滑动窗口限流：只保留窗口内的请求时间戳，超窗口的从头部丢掉
Deque<Long> dq = windows.computeIfAbsent(key, k -> new ConcurrentLinkedDeque<>());   // RateLimiter.java:12
synchronized (dq) {
    while (!dq.isEmpty() && now - dq.peekFirst() >= windowMillis) dq.pollFirst();
    dq.addLast(now);
    return dq.size() <= limit;
}
```

Deque 的方法成对出现，**一半抛异常、一半返回特殊值**，这是最容易记混的地方：

| 语义 | 抛异常版 | 返回特殊值版 | 本项目用法 |
|---|---|---|---|
| 头部插入 | `addFirst(e)` | `offerFirst(e)` | — |
| 尾部插入 | `addLast(e)` | `offerLast(e)` | `addLast(now)` 记一次请求 |
| 头部读取 | `getFirst()` | `peekFirst()` | `peekFirst()` 看最老的请求时间 |
| 尾部读取 | `getLast()` | `peekLast()` | — |
| 头部删除 | `removeFirst()` | `pollFirst()` | `pollFirst()` 丢掉过期请求 |
| 尾部删除 | `removeLast()` | `pollLast()` | — |

栈语义的等价写法：`push(e)` = `addFirst(e)`，`pop()` = `removeFirst()`，`peek()` = `peekFirst()`。**别用 `Stack` 类**（继承 `Vector`，方法全 `synchronized`），用 `ArrayDeque` 或 `ConcurrentLinkedDeque`。

`Queue` 的三组方法同理：`add`/`offer` 入队、`remove`/`poll` 出队、`element`/`peek` 看队头。左侧抛异常，右侧返回 `false`/`null`。生产代码优先用右侧——`poll()` 返回 `null` 表示空队列，比捕获异常便宜得多。

### 9.6 一个必混的点：三种"List"

| 写法 | 可否 `add`/`remove` | 可否 `set` | 可否含 null | 典型用途 |
|---|---|---|---|---|
| `new ArrayList<>(...)` | 可以 | 可以 | 可以 | **默认选择**，要改就它 |
| `Arrays.asList(a, b, c)` | **不可以**（`UnsupportedOperationException`） | 可以 | 可以 | 常量列表、状态机的"允许下一状态" |
| `List.of(a, b, c)` | 不可以 | 不可以 | **不可以**（NPE） | 真·常量、空页 `List.of()` |

判定方法：要 `add` 就用 `new ArrayList<>`；只读且元素是编译期常量就用 `List.of`；需要"数组转列表看一眼"用 `Arrays.asList` 但立刻理解它是定长视图。
