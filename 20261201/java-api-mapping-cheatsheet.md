# Java → TypeScript API 对照速查表

> 生成时间：2026-12-01
> 配套文档：`java-to-typescript-learning-guide.md`（含学习顺序、项目出处与差异解释）、`ide-config-cheatsheet.md`（IDEA / VSCode 配色、补全、diff、跳转）
> 说明：只列**本项目实际用到**的 API；行末数字为项目内出现次数。JS 列以 TypeScript 为准。

---

## 1. String（项目最高频）

| Java | 次数 | TypeScript / JavaScript | 备注 |
|---|---:|---|---|
| `s.length()` | 39 | `s.length` | Java 是方法，JS 是属性 |
| `s.equals(t)` | 30 | `s === t` | Java `==` 比引用，勿直接用 |
| `s.equalsIgnoreCase(t)` | 0 | `s.toLowerCase() === t.toLowerCase()` | — |
| `s.isEmpty()` | 28 | `s.length === 0` | — |
| `s.isBlank()` | 21 | `s.trim().length === 0` | Java 11+ |
| `s.contains(t)` | 25 | `s.includes(t)` | — |
| `s.startsWith(t)` | 14 | `s.startsWith(t)` | — |
| `s.endsWith(t)` | 0 | `s.endsWith(t)` | — |
| `s.indexOf(t)` | 0 | `s.indexOf(t)` | Java 未用；JS 同样返回 -1 |
| `s.matches(re)` | 9 | `/^re$/.test(s)` | **Java 全匹配** |
| `s.trim()` | 8 | `s.trim()` | — |
| `s.strip()` | 0 | `s.trim()` | Java 用 Unicode 空白定义 |
| `s.substring(a, b)` | 7 | `s.slice(a, b)` | 左闭右开，一致 |
| `s.substring(a)` | 7 | `s.slice(a)` | 到末尾 |
| `s.split(re)` | 3 | `s.split(re)` | Java 丢尾部空串，JS 保留 |
| `s.replace(a, b)` | 3 | `s.replaceAll(a, b)` | Java 替换全部字面量 |
| `s.replaceAll(re, b)` | 2 | `s.replace(re, b)` | JS replace 接正则且全局 |
| `s.toLowerCase()` | 3 | `s.toLowerCase()` | — |
| `s.toUpperCase()` | 4 | `s.toUpperCase()` | — |
| `s.repeat(n)` | 4 | `s.repeat(n)` | — |
| `s.charAt(i)` | 0 | `s[i]` | — |
| `String.format(fmt, ...)` | 7 | `` `${x}` `` / `padStart` | JS 无内置 printf |
| `String.valueOf(x)` | 43 | `String(x)` / `` `${x}` `` | — |
| `String.join(sep, arr)` | 6 | `arr.join(sep)` | **调用方相反** |
| `Long.parseLong(s)` | 7 | `Number(s)` / `BigInt(s)` | 注意 53 位精度 |
| `Integer.parseInt(s)` | 4 | `parseInt(s)` | — |
| `Integer.valueOf(s)` | — | `Number(s)` | 装箱 |

## 2. List / Array

| Java | TypeScript | 备注 |
|---|---|---|
| `List<T>` | `T[]` / `readonly T[]` | 接口 vs 数组 |
| `new ArrayList<>()` | `[]` | — |
| `list.add(x)` | `arr.push(x)` | — |
| `list.add(i, x)` | `arr.splice(i, 0, x)` | — |
| `list.get(i)` | `arr[i]` | — |
| `list.set(i, x)` | `arr[i] = x` | — |
| `list.size()` | `arr.length` | — |
| `list.isEmpty()` | `arr.length === 0` | — |
| `list.contains(x)` | `arr.includes(x)` | Java 内部用 equals |
| `list.remove(x)` | `arr.splice(arr.indexOf(x), 1)` | — |
| `list.clear()` | `arr.length = 0` | — |
| `Arrays.asList(a, b)` | `[a, b]` | 定长 list |
| `Collections.emptyList()` | `[]` | — |

## 3. Map / Object

| Java | TypeScript | 备注 |
|---|---|---|
| `Map<K,V>` | `Map<K,V>` / `Record<K,V>` | 后者键只能是 string/number/symbol |
| `new HashMap<>()` | `new Map()` / `{}` | — |
| `new LinkedHashMap<>()` | `new Map()` | JS Map 保序 |
| `map.get(k)` | `map.get(k)` / `obj[k]` | — |
| `map.put(k, v)` | `map.set(k, v)` / `obj[k] = v` | — |
| `map.containsKey(k)` | `map.has(k)` / `k in obj` | — |
| `map.getOrDefault(k, d)` | `map.get(k) ?? d` | — |
| `map.computeIfAbsent(k, fn)` | `map.has(k) \? map.get(k) : (map.set(k, fn()), map.get(k))` | 项目用于限流窗口 |
| `map.remove(k)` | `map.delete(k)` | — |
| `map.size()` | `map.size` / `Object.keys(obj).length` | — |
| `map.entrySet()` | `map.entries()` / `Object.entries(obj)` | — |
| `map.keySet()` | `map.keys()` / `Object.keys(obj)` | — |
| `map.putAll(other)` | `Object.assign(obj, other)` | — |

## 4. Set / Deque

| Java | TypeScript | 备注 |
|---|---|---|
| `new HashSet<>()` | `new Set()` | — |
| `new LinkedHashSet<>()` | `new Set()` | JS Set 保插入序 |
| `new TreeSet<>()` | `new Set([...arr].sort())` | JS 无排序 Set |
| `set.add(x)` | `set.add(x)` | — |
| `set.contains(x)` | `set.has(x)` | 名称不同 |
| `set.remove(x)` | `set.delete(x)` | 名称不同 |
| `Deque<T>` | `T[]` | 用数组模拟 |
| `dq.offerLast(x)` | `arr.push(x)` | — |
| `dq.peekFirst()` | `arr[0]` | — |
| `dq.pollFirst()` | `arr.shift()` | — |
| `dq.isEmpty()` | `arr.length === 0` | — |

## 5. Stream / 函数式

| Java | TypeScript | 备注 |
|---|---|---|
| `stream()` | 直接用数组 | — |
| `filter(pred)` | `filter(pred)` | 一致 |
| `map(fn)` | `map(fn)` | 一致 |
| `mapToInt(fn)` | `map(fn)` | JS 无区分 |
| `flatMap(fn)` | `flatMap(fn)` | — |
| `forEach(fn)` | `forEach(fn)` | 一致 |
| `findFirst()` | `find()` | — |
| `findAny()` | `find()` | — |
| `anyMatch(pred)` | `some(pred)` | 名称不同 |
| `allMatch(pred)` | `every(pred)` | 名称不同 |
| `noneMatch(pred)` | `!some(pred)` | — |
| `max(cmp)` | `reduce((a,b) => cmp(a,b) > 0 ? a : b)` | — |
| `min(cmp)` | `reduce((a,b) => cmp(a,b) < 0 ? a : b)` | — |
| `sorted()` | `sort()` | JS 默认按字符串排 |
| `sorted(cmp)` | `sort(cmp)` | — |
| `distinct()` | `[...new Set(arr)]` | — |
| `limit(n)` | `slice(0, n)` | — |
| `skip(n)` | `slice(n)` | — |
| `count()` | `length` | — |
| `reduce(id, fn)` | `reduce(fn, id)` | **参数顺序相反** |
| `collect(Collectors.toList())` | 不需要 | — |
| `Optional.orElse(x)` | `?? x` | — |
| `Optional.orElseGet(fn)` | `?? fn()` | JS 天然懒求值 |
| `Optional.map(fn)` | `?.map` / `x && fn(x)` | — |
| `x -> expr` | `x => expr` | — |
| `Type::method` | `x => x.method()` | Java 独有语法 |
| `Comparator.comparingLong(getter)` | `(a,b) => getter(a) - getter(b)` | — |
| `.thenComparing(c2)` | `\|\| c2(a,b)` | — |
| `Comparator.reversed()` | `(a,b) => c(b,a)` | — |
| `Objects::nonNull` | `x => x != null` | — |

## 6. 日期时间

| Java | TypeScript | 备注 |
|---|---|---|
| `System.currentTimeMillis()` | `Date.now()` | 都返回 epoch 毫秒 |
| `Instant.now()` | `new Date()` | — |
| `Instant.ofEpochMilli(ms)` | `new Date(ms)` | — |
| `instant.toEpochMilli()` | `date.getTime()` | — |
| `LocalDate` / `LocalDateTime` | 无内置，用 Date / dayjs | JS Date 自带时区 |
| `ZonedDateTime` | 需 date-fns-tz / Luxon | — |
| `ZoneId.of('Asia/Shanghai')` | `'Asia/Shanghai'` | 字符串 |
| `DateTimeFormatter.ofPattern(p)` | `Intl.DateTimeFormat` / dayjs | — |
| `Duration.ofMinutes(n)` | `n * 60_000` | — |
| `TimeUnit.MINUTES.toMillis(n)` | `n * 60_000` | — |
| `date.plusDays(n)` | `date.setDate(date.getDate() + n)` | — |
| `date.minusDays(n)` | `date.setDate(date.getDate() - n)` | — |

## 7. 正则与加密

| Java | TypeScript | 备注 |
|---|---|---|
| `Pattern.compile(re)` | `new RegExp(re)` / `/re/` | — |
| `pattern.matcher(s)` | `re.exec(s)` | — |
| `matcher.matches()` | `re.test(s)` | Java 全匹配 |
| `matcher.find()` | `re.test(s)` / `re.exec(s)` | — |
| `m.group(1)` | `match[1]` | — |
| `Base64.getDecoder().decode(s)` | `atob(s)`（→ Uint8Array） | — |
| `Base64.getEncoder().encodeToString(b)` | `btoa(String.fromCharCode(...b))` | — |
| `Mac.getInstance('HmacSHA256')` | `crypto.subtle.sign('HMAC', key, data)` | — |
| `MessageDigest.isEqual(a, b)` | `crypto.timingSafeEqual(a, b)` (Node) | 恒定时间比较 |
| `Cipher.getInstance('AES/GCM/NoPadding')` | WebCrypto `AES-GCM` | — |
| `SecureRandom` | `crypto.getRandomValues` | — |
| `StandardCharsets.UTF_8` | `new TextEncoder().encode(s)` | JS 字符串是 UTF-16 |
| `UUID.randomUUID()` | `crypto.randomUUID()` | — |

## 8. 数值

| Java | TypeScript | 备注 |
|---|---|---|
| `long` | `number`（安全范围）/ `bigint` | Java 精确 64 位 |
| `int` | `number` | Java 32 位 |
| `double` | `number` | 项目不用它存金额 |
| `BigDecimal` | `decimal.js` | 无内置 |
| `Math.max(a, b)` | `Math.max(a, b)` | 一致 |
| `Math.min(a, b)` | `Math.min(a, b)` | 一致 |
| `(long) x` | `Math.trunc(x)` | Java 强转截断 |
| `1_000_000L` | `1_000_000` | 数字分隔符一致 |
| 金额：`long` 存分 | `number` 存分 | **项目强制口径** |
| 对外 ID：`String` | `string` | **避免 53 位精度丢失** |

## 9. 异常与并发

| Java | TypeScript | 备注 |
|---|---|---|
| `throw new BizException(code, params)` | `throw new BizException(code, params)` | 项目自定义类 |
| `throws IOException` | 无 | TS 无受检异常 |
| `try {} catch (Exception e) {}` | `try {} catch (e) {}` | — |
| `finally {}` | `finally {}` | — |
| `RuntimeException` | `Error` | — |
| `ThreadLocal<Context>` | `AsyncLocalStorage<Context>` (Node) | 浏览器无对应 |
| `synchronized` | 无 | JS 单线程 |
| `volatile` | 无 | — |
| `ConcurrentHashMap` | 无 | — |
| `@EnableScheduling` + `@Scheduled` | `setInterval` / cron | — |

---

## 高频踩坑 Top 10

1. **`s.length` 不是 `s.length()`**（Java 是方法）
2. **Java `equals` 比内容，`==` 比引用**；JS 只有 `===`
3. **`s.contains` ↔ JS `s.includes`**，不叫 include
4. **`s.replace(a,b)` 替换全部**；JS `.replace(a,b)` 只换第一个，要 `.replaceAll`
5. **`s.matches(re)` 是全匹配**；JS `re.test` 需自己加 `^...$`
6. **`String.join(sep, arr)` ↔ `arr.join(sep)`**，调用方相反
7. **`Optional.orElseGet(fn)` ↔ `?? fn()`**；JS 天然懒求值
8. **`reduce(id, fn)` ↔ `reduce(fn, id)`**，参数顺序相反
9. **Java `long` 64 位 vs JS `number` 53 位**；对外 ID 必须 string
10. **Java 时间是 epoch 毫秒 long**；JS `Date` 带本地时区，换算要显式指定
