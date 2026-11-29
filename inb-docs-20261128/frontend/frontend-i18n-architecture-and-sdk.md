# 前端翻译架构与 SDK

> 版本：v1.1　日期：2026-11-29　状态：随代码落地（中英双语 + 透传内容展示层归一已上线）
> 场景：移动端 H5，海外游客在内地旅游；当前支持 zh-CN（源语言）/ en-US，de-DE / ru-RU 为伪翻译（布局压测）。
> 配套文档：`./inbound-hotel-booking-frontend-design.md`（v1.0 设计稿，本页是其 §2 翻译 SDK 的落地版）
> 代码：`apps/h5/src/i18n/*`、`apps/h5/src/api/display.tsx`；规则条款：FE-L1-01/03/37

---

## 1. 设计原则（与技术方案一致，落地未偏离）

1. **中文是唯一内容源**：`zh-CN.ts` 是全部 UI 文案的唯一出处，服务端只下发 code + 结构化参数，**不下发文案**（条款定稿文本除外）。
2. **翻译只发生在渲染层**：SDK 不改数据、不改路由、不参与状态；输出永远是「一段文本」。
3. **按 key 翻译，不按译文反查**：不同语言语序不同（`共 {count} 家住宿符合条件` → `{count} properties match your filters`），
   已插值文本无法安全还原模板，因此**所有翻译链路都以 i18n key 为准**，插值在各自语言内完成。
4. **降级永远安全**：SDK 未注入、语言包缺词、localStorage 不可用——任何一环失败都显示中文原文，不阻塞交易。
5. **透传数据不是文案**：酒店名、政策、描述、图片标题、`scoreLabel` 等供应侧内容保持原文（见 §5）。

---

## 2. 架构总览

```
                    ┌──────────────────────────────────────────────┐
                    │                启动期（main.tsx）              │
                    │   setTranslationSdk(createLocalTranslationSdk │
                    │                     ({ 'en-US': en }))        │
                    └──────────────────────┬───────────────────────┘
                                           │ 注入
  ┌─────────────┐   zhText(id, params)   ┌─▼──────────────────────┐
  │  zh-CN.ts   │───────────────────────►│  translateAdapter.tsx  │
  │ 唯一内容源   │  中文模板 + 插值         │  T / CriticalText      │
  └─────────────┘                        └─┬───────────┬──────────┘
                                           │           │
                     词条级主链（同步直出）   │           │  文本级兜底链
                                           ▼           ▼
                              ┌────────────────┐  ┌──────────────────┐
                              │ translateKey   │  │ data-translate    │
                              │ 按语言包查 key  │  │ MutationObserver  │
                              └───────┬────────┘  └───────┬──────────┘
                                      │ 命中 → interpolate │ translateText / translate
                                      ▼                   ▼
                              ┌────────────────────────────────┐
                              │        TranslationSdk          │
                              │  createLocalTranslationSdk     │
                              │  { 'en-US': en }  语言包注册表  │
                              └────────────────────────────────┘
```

```
src/i18n/
├─ zh-CN.ts              # 唯一内容源：227 条中文模板 + COPY_VERSION + interpolate/zhText + TranslationKey 类型
├─ en-US.ts              # 英文语言包：Record<TranslationKey, string>，编译期强制与 zh 全量对齐
├─ sdk.ts                # TranslationSdk 接口 + createLocalTranslationSdk 语言包工厂 + setTranslationSdk 注入点
├─ translateAdapter.tsx  # React 适配层：TranslationProvider / T / CriticalText / Overlay / useDisplayLang
├─ cache.ts              # 预翻译缓存（构建期注入 __PRETRANSLATED__ + localStorage），key 级与文本级两套 hash
├─ phrases.ts            # 透传短语词典 + 模式句表：繁体原文 key → 各语言译文；正则捕获类模式句
├─ t2s.ts                # 展示层繁→简：opencc-js 字级映射（TSCharacters，gzip ≈18KB）动态 import 懒加载
└─ pseudoLocale.ts       # 伪翻译：de-DE / ru-RU 布局压测，不进生产内容源
src/api/display.tsx      # 展示语言状态 + localStorage 持久化（display.lang）；lang 同步给 X-Display-Lang 请求头
```

---

## 3. 两条翻译链路

### 3.1 词条级主链（T / CriticalText，同步直出，零 FOUC）

```
T(id, params)
  ├─ lang=zh-CN*            → 中文原文直出（source = zhText(id, params)）
  ├─ lang=de-DE / ru-RU     → pseudoTranslate(source)（布局压测）
  └─ 其余 lang              → sdk.translateKey(id, lang)
        ├─ 命中               → interpolate(译文模板, params) → 同步渲染，节点标记 translate="no"
        └─ 未命中             → 渲染中文原文，节点保留 data-translate 落入文本级兜底链
```

*`isZh` 判断按 `lang.toLowerCase().startsWith('zh')`，zh-CN / zh-HK 等全部走直出。

关键属性（调试与兜底链共用）：

| 属性 | 内容 | 用途 |
|---|---|---|
| `data-translate` | 恒存在 | 兜底链的候选标记 |
| `data-i18n-key` | 词条 key | 兜底链 key 级优先查找；调试定位 |
| `data-i18n-params` | `JSON.stringify(params)` | 兜底链插值参数（render 时的 params 不进 state，必须落 DOM） |
| `data-zh` | 中文原文（已插值） | 兜底链的文本源 |

### 3.2 文本级兜底链（MutationObserver，服务非 T 的动态中文文本）

`TranslationProvider` 挂载后：

1. `useLayoutEffect` 全量扫描 root 下 `[data-translate]` 节点，逐个调 `translateNode`（`force=true`）；
2. `MutationObserver` 监听后续新增/变更节点，50ms 防抖后批量翻译。

`translateNode` 的查找顺序（`translateNodeWith`）：

1. 节点有 `data-i18n-key` → `translateKey` 命中 → 按 `data-i18n-params` 插值（key 级优先）；
2. 伪翻译语言 → `pseudoTranslate(source)`；
3. `translateText(source, lang)`（新接口）→ 非空即采用；
4. `translate(source, lang)`（旧接口，@deprecated）→ 结果 ≠ 原文才采用；
5. 全部未命中 → 保持中文原文。

**防循环**：SDK 改过的节点记入 `modified` 集合，observer 回调跳过——避免「SDK 改 DOM → observer 触发 → 再翻译」死循环。

> 当前生产代码没有手写 `data-translate` 的非 T 节点（链路为未来服务端下发中文提示语预留），既有宿主注入的旧 `translate` 接口经由这条链路保持兼容。

### 3.3 短语级链路（后端下发文本的展示层归一，v1.1）

后端下发的透传文本（供应侧繁体原文）不是 UI 文案，不能走词条表；也不能按已插值文本反查。SDK 新增第三条链路 `translatePhrase(text, lang)`，由渲染点经 `useTranslation().normalizeDataText` 显式调用：

```
normalizeDataText(text)
  ├─ lang=zh-CN*  → zhDataNormalizer（字级繁转简，t2s 懒加载）
  │                 就绪前返回繁体原文；就绪后 subscribeT2S 触发全树重渲显示简体
  ├─ lang=en-US   → 两级查找：phrases 词典（整句/短语）→ patterns 模式句（数值/时间捕获）→ 原文
  └─ SDK 未注入   → 原文
```

不变量：**原始数据永远是供应侧繁体原文**，归一只发生在渲染层；到店出示名（订单详情「酒店中文原名」区块）不接入，保留原文。

### 3.4 CriticalText 的三级降序

关键 CTA（提交订单等）任何语言下都不参与运行时替换：

1. `translateKey` 命中 → `notranslate` 直出译文；
2. 预翻译缓存命中（`getPretranslatedKey`：构建期注入的 `window.__PRETRANSLATED__[lang][hash(key)]`）→ 直出；
3. 前两级未命中 → 降级为普通 `<T>`。

---

## 4. SDK 接口契约

```ts
interface TranslationSdk {
  readonly version: string
  /** 词条级：按 i18n key 查语言包；返回 null/undefined 表示无译文（调用方降级中文）。 */
  translateKey?(key: string, lang: string): string | null | undefined
  /** 文本级：翻译任意中文原文；返回 null/undefined 表示无译文。 */
  translateText?(text: string, lang: string): string | null | undefined
  /** @deprecated 旧文本级接口（返回原文而非 null），为既有宿主注入保留。 */
  translate?(text: string, lang?: string): string
}

/** 内置语言包工厂：packs = { 'en-US': en }；缺语言/缺词/空串词条一律返回 null。 */
createLocalTranslationSdk(packs: Record<string, Record<string, string>>, version = 'local-1.0.0'): TranslationSdk

setTranslationSdk(next: TranslationSdk | null): void   // 宿主启动时注入（main.tsx）；测试用 null 卸载
getTranslationSdk(): TranslationSdk | null
```

接口方法全部可选：只实现 `translate` 的旧宿主注入继续工作；内置语言包实现为 key 级（`translateText` 恒返回 null——已插值文本反查模板不可靠，诚实降级而非伪造）。

---

## 5. 边界口径：什么翻译，什么不翻译

| 类别 | 处理方式 | 例 |
|---|---|---|
| UI 框架文案（服务端 code 驱动） | 词条级翻译，进语言包 | 按钮文案、订单状态（`ORDER_STATUS_*`）、错误码（`ERROR_*`）、证件类型（`DOC_TYPE_*`，经 `codeMap.ts` code→key 映射） |
| 结构化参数 | 各语言内插值 | `{count}` `{amount}` `{checkIn}`；日期按语言出「12月10日」/「Dec 10」（`lib/date.ts#shortDate`） |
| 供应侧透传内容 | **展示层归一**（v1.1）：zh → 字级繁转简（`t2s.ts` 懒加载，确定性转换，原文数据不变）；en → 短语词典 `phrases.ts` 命中则译、未命中保持原文。渲染点经 `useTranslation().normalizeDataText` 包裹。**到店出示场景（订单详情/提单页的酒店中文名）不归一，保留繁体原文** | 酒店名、地址、政策/描述、图片标题、相册分类、`scoreLabel`、POI 组名/标签 |
| 透传自由长句（en） | 短语词典不收录整句——词典只做可枚举短语；整句多语言化走供应侧数据同步，**前端不做机器翻译** | 酒店简介 `description`、`distanceDesc`、相册整句计数文案 |
| 条款定稿文本 | 服务端下发定稿（多语言），**不走本地 SDK** | 条款版本 + `acceptedLang`；`ERROR_TERMS_LANG_UNAVAILABLE` 兜底 |
| 隐私与合规字段 | 不翻译 | `nameOriginal`（到店出示）、证件号、订单号 |

供应侧内容是**数据**不是文案：服务端不解析、不补默认值；前端不伪造缺失字段的译文。

---

## 6. 使用指南

### 6.1 新增 / 修改词条（FE-L1-37）

1. `zh-CN.ts` 加中文模板（命名参数插值，禁止字符串拼接）；
2. **同步**在 `en-US.ts` 补英文——`Record<TranslationKey, string>` 漏译直接编译失败；
3. 占位符集合必须与中文一致（顺序可不同，语序允许自由）；
4. `pnpm test`：`i18n-en.test.ts` 双向校验 key 集合与占位符集合。

### 6.2 新增语言（如 ja-JP）

1. 新建 `src/i18n/ja-JP.ts`：`Record<TranslationKey, string>` 全量翻译；
2. `main.tsx` 注册：`createLocalTranslationSdk({ 'en-US': en, 'ja-JP': ja })`；
3. `App.tsx` 的 `LANGS` 数组加 `'ja-JP'`（顶栏原生 `<select>`）；
4. 复制 `i18n-en.test.ts` 的覆盖度用例（或参数化）指向新语言包；
5. 日期格式在 `lib/date.ts#shortDate` 补对应 locale 分支。

### 6.3 构建期预翻译（可选优化）

`CriticalText` 支持构建期注入预翻译，格式：

```html
<script>
  window.__PRETRANSLATED__ = { 'en-US': { [pretranslationKeyById(key, lang)]: 'english template' } }
</script>
```

缓存版本与 `COPY_VERSION` 绑定：文案表变更自动失效（`cache.ts` 启动时清理旧版本 localStorage）。当前构建未生成预翻译产物，链路已通，属可选优化。

---

## 7. 质量保证

| 层 | 测试 | 覆盖点 |
|---|---|---|
| 语言包 | `i18n-en.test.ts` | key 集合与 zh 双向一致；每条非空；占位符集合一致（sort 后比较，语序自由） |
| SDK | `i18n-en.test.ts` | 命中 / 缺词 null / 缺语言 null / 空串视为未翻译 / 注入与卸载 |
| 渲染链路 | `translateAdapter.test.tsx` | 旧接口文本级替换、语言包直出（零 FOUC）、缺词降级并保留 `data-translate`、zh-CN 不进翻译链、CriticalText 直出 |
| 持久化 | `display-lang.test.ts` | setLang 写 localStorage、模块重载读取、存储不可用静默降级 |

规则约束：FE-L1-01（文案唯一源）、FE-L1-03（插值与不翻译标记）、FE-L1-34（`zh-CN.ts` 改动须人工审批）、FE-L1-37（双语同步）。

当前结果：**86 例全绿**（i18n 相关 14 例），lint 无新增 warning。

---

## 8. 已知限制与演进方向

1. **文本级反查未实现**：内置 SDK 的 `translateText` 恒返回 null。非 T 的动态中文文本（未来服务端下发中文提示语）当前降级中文；若出现该场景，优先改为服务端下发 code，其次再做模板反查。
2. **语言包全量同步加载**：`en-US.ts`（约 3KB gzip）随 entry chunk 下载，换取切语言零闪动；语言增多后可改为按需 `import()`（代价：首次切换短暂显示中文）。
3. **复数形态**：占位符插值无 ICU 复数（`{count} properties` 对 count=1 也复数）。词条级可接受；出现高频复数场景时引入 `Intl.PluralRules` 分支词条。
4. **条款多语言**：条款定稿由服务端按 `acceptedLang` 下发（契约 §2 例外），本地 SDK 不参与；两端语言切换应联动（当前独立，属已知 P2）。
5. **透传内容的 en 词典/模式需随数据扩充**（v1.1 落地）：可枚举短语与政策模板句进 `phrases.ts`（连锁政策高度模板化，跨酒店复用）；数值/时间类模式句（距离描述/开业年份/相册计数/入住时刻）进 `patterns` 正则表，模式产物中的已知短语自动整词替换；两者都未命中保持繁体原文。自由长句（酒店简介）多语言化走供应侧数据同步，前端不做机器翻译（交易域 MT 错误代价高）。
6. **订单详情/提单页未接入归一**（v1.1 刻意）：酒店中文名是「到店出示」场景，简繁策略需与产品确认后再定。
5. **伪翻译仅两条**：de-DE / ru-RU 覆盖「更长文本」压测；CJK 等宽场景未覆盖，必要时加第三条伪语言。
