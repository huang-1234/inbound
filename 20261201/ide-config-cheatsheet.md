# IDE 配置速查：IDEA 2026.3 ⇄ VSCode（Java 视角）

> 生成时间：2026-12-01
> 配套文档：`java-to-typescript-learning-guide.md`（语言对照）、`java-api-mapping-cheatsheet.md`（API 对照）
> 适用环境：本机 IntelliJ IDEA 2026.3（macOS）+ VSCode
> 口径说明：菜单路径以 IDEA 2026.3 为准；键位默认给 **macOS Keymap**，Windows/Linux 差异集中在 2.2 与第 4 节的表里，改过键位就用 `⇧⌘A` 搜动作名。标「待核实」的条目未在本机逐项验证。

---

## 0. 一句话结论

变量分色、语义高亮、`obj.` 补全、参数名内联提示——**这些 IDEA 全是内置**，不用装插件。VSCode 里靠 Java 扩展 + tsserver 拼出来的效果，IDEA 对应的是「配色方案 + 语义高亮」和「PSI 索引驱动的补全」两套原生能力。插件只在锦上添花时用（彩虹色、AI 行内续写）。

---

## 1. 给变量 / 方法 / 类分色：两层，别混

### 1.1 层 1：按语义角色分色（类、方法、字段、参数各一套）

`⌘,` → `Editor → Color Scheme → Java`，右侧列表逐项设前景色与字体效果。常见条目：

| IDEA 条目 | 大致对应 | 说明 |
|---|---|---|
| `Class` / `Interface` | 类型名 | 类名、接口名 |
| `Method declaration` / `Method call` | 方法 | 声明与调用可分开设色 |
| `Local variable` | 局部变量 | 所有局部变量**同一色** |
| `Parameter` | 参数 | 与局部变量可分别设 |
| `Instance field` | 实例字段 | 对应 TS 的 `this.xxx` |
| `Static field` / `Constant` | 静态字段 / 常量 | 常量建议给独立色 |
| `Keyword` / `String` / `Number` | 字面量 | 基础语法着色 |

- 每条**取消勾选「Inherit values from」**（继承值自）才能独立设色。
- 动手前先在 Scheme 下拉**复制一份**方案（内置 Darcula / Default 通常只读），改完可导出 `.icls` 共享。
- 版本差异：2026.x 列表条目命名与旧版略有出入，以设置页实际列表为准。

### 1.2 层 2：按「每个变量」分色 —— 这才对应 VSCode 的 Semantic Highlighting

`Editor → Color Scheme → Language Defaults → Semantic Highlighting` → 勾选 **Semantic highlighting**，可调颜色范围与饱和度。
只想对 Java 生效：`Color Scheme → Java → Semantic Highlighting`（列表里搜 `Semantic`），清「继承值自」后单独勾。

官方定位很直白：**给每个参数和局部变量分配不同颜色**，解决「一个方法参数太多、分不清谁是谁」。

| | 层 1 语法着色 | 层 2 语义高亮 |
|---|---|---|
| 依据 | token 类型（类 / 关键字 / 字符串） | 符号语义角色 + 作用域 |
| 效果 | 所有局部变量**同色** | 同名同色、**不同变量不同色** |
| 对应 VSCode | 基础语法高亮 | Semantic Highlighting |

两层叠加不冲突。**本项目的实际收益点**：`TradeRepository#casOrderStatus(orderId, fromStatus, fromVersion, toStatus, at)` 这种 5 参数方法、`OrderService` 的四依赖构造函数——参数一多，靠颜色区分比靠读名字快，也能立刻看出哪两个参数被写反。

### 1.3 可选插件（想要「彩虹感」再装）

| 插件 | 干什么 | 备注 |
|---|---|---|
| **Rainbow Variable** | 只做 Java：方法内参数/变量各自彩色 | 配置在 `Settings → Tools → Rainbow Variable`；装完需重启 |
| **Rainbow Brackets** | 彩虹括号/缩进线，附带 Rainbow variables | 默认开启并复用语义高亮配色，别与内置语义高亮开两套变量着色 |
| **Rainbow Continue**（原 intellij-rainbow） | 按标识符名 hash 上色 + 嵌套深度括号着色 | 偏「每个名字固定一色」风格 |
| **Material Theme UI / One Dark 类主题** | 预设好的语义配色 | 省得自己调十几个色值 |

> 实测坑：语义高亮 + 第三方彩虹变量全开，颜色互相覆盖反而更乱。**内置语义高亮 + 最多一个 Rainbow Brackets 就到顶**。

---

## 2. `obj.` 弹方法提示

### 2.1 Code Completion 勾选清单

`⌘,` → `Editor → General → Code Completion`：

```text
☑ Show suggestions as you type              中文：输入时显示建议
☑ Insert selected suggestion by pressing space, dot, or other context-dependent keys
☑ Show the documentation popup in 500 ms    中文：在 … 毫秒内显示文档弹窗
☑ Show the parameter info popup in 1000 ms  中文：显示参数信息弹窗
☑ Show full method signatures               中文：显示完整方法签名（带方法名与返回类型）
```

IDEA 默认输入时就自动弹补全，且自动补 import；连续第二次调出会连不可访问成员一起列，第三次扩到全项目找类名。

### 2.2 「像 TS 一样」的悬浮信息：VSCode ↔ IDEA 对照

| VSCode TS 体验 | IDEA 对应 | macOS | Windows | 说明 |
|---|---|---|---|---|
| 输入 `.` 弹成员 | Basic Completion | 自动弹 / `⌃Space` | `Ctrl+Space` | 与系统输入法切换冲突时改键 |
| 按期望类型过滤 | **Smart Type Completion**（IDEA 独有） | `⌃⇧Space` | `Ctrl+Shift+Space` | 写 `var x = ` 时最有用 |
| 悬浮看类型/文档 | Quick Documentation | `F1` | `Ctrl+Q` | **Mac 不是 ⌘Q（那是退出程序）** |
| 调用时看重载签名 | Parameter Info | `⌘P` | `Ctrl+P` | 输入 `(` 后约 1 秒自动弹 |
| 参数名灰色内联 | **Inlay Hints → Parameter names** | — | — | `Settings → Editor → Inlay Hints → Java` |
| 链式调用返回类型 | Inlay Hints 类型注解 | — | — | 同上，嫌乱可在 hint 上右键单独关 |
| 灰色整句续写 | AI 插件 | — | — | 见 2.4，非原生 |

Inlay Hints 快速开关：`⇧⌘A` 搜 `Toggle Inlay Hints Globally` 并绑键；颜色在 `Color Scheme → Language Defaults → Inline hints`。

### 2.3 Java 专属坑：`arg0 / arg1` 而不是真参数名

参数名要进 `.class` 文件，编译器才保留；否则 IDEA 只能显示 `arg0`。分两种情况：

**① 本项目自己的代码：已经是真名，不用改。** `servers/pom.xml` 继承 `spring-boot-starter-parent:3.2.5`，它在 `pluginManagement` 里就把 `maven-compiler-plugin` 配成了：

```xml
<plugin>
  <groupId>org.apache.maven.plugins</groupId>
  <artifactId>maven-compiler-plugin</artifactId>
  <configuration>
    <parameters>true</parameters>
  </configuration>
</plugin>
```

已在本机 `~/.m2/.../spring-boot-starter-parent-3.2.5.pom` 第 85–91 行核对过。所以 `OrderService#create(...)` 这类自己写的代码，跳进去参数名是正常的。

**② 跳进第三方 jar 看到 `arg0 / arg1`：改不动。** 那是对方编译时没加 `-parameters`，你改自己的 pom 无效，只能拉 `-sources.jar` 看源码/文档。

**③ 只对非 Spring Boot 项目才需要手动加。** 若哪天换了不带 Boot parent 的模块（纯 library 模块常见），才需要自己补上面那段 `<plugin>` 配置，Gradle 用 `options.compilerArgs += '-parameters'`。


### 2.4 「灰色行内整句补全」是 AI，不是原生

- **JetBrains AI Assistant**（官方，吃 IDEA 索引与类型推断）
- **GitHub Copilot**（补全 + Chat + Agent）
- **通义灵码 / Qoder CN**（中文描述友好，插件市场搜「通义灵码」）
- 文心快码 Comate、CodeGeeX：注意核对 IDEA 版本兼容区间

> 上述插件的能力与收费策略变动频繁，安装前以插件页当前说明为准（待核实项）。

---

## 3. Diff：VSCode 习惯 → IDEA 对应

| 场景 | VSCode | IDEA（2026.3） |
|---|---|---|
| 提交前逐文件看改动 | Source Control 面板点文件 | `⌘K` 打开 Commit 工具窗 → 左侧文件树，选中后 `⌘D` 看 diff |
| 编辑器内改动标记 | gutter 竖条 | gutter 变色条（新增绿 / 修改蓝 / 删除灰），点一下即弹出 diff |
| 这行是谁改的 | GitLens blame | gutter 右键 → `Annotate with Git Blame`，或 `⌥⌘A` |
| 单文件历史 | GitLens File History | 编辑器内右键 → `Git → Show History` |
| 提交历史 + 分支图 | 需 Git Graph 插件 | **原生**：`Git` 工具窗 → `Log` 标签，自带 graph、分支过滤 |
| 冲突合并 | 3-way Merge Editor | 原生 Merge 工具，三栏 Local / Result / Remote |
| 临时收起改动 | `git stash` | **Shelf**：`Changes → Shelve Changes`，可按文件/按块 shelve |
| 与 Git 无关的本地历史 | 无原生对应 | **Local History**：右键 → `Local History → Show History`（IDEA 独有，误删误改能救回来） |
| 任选两个文件对比 | 右键 Compare Selected | 多选后 `⌘D`，或 `Compare with…` |
| 跳转「上一处/下一处改动」 | 无默认键位（gutter 点击 / 装插件） | diff 窗口内 `F7` / `⇧F7` |

对本项目的实用点：`Local History` 能救回被 `git checkout` 冲掉的本地改动；`Shelf` 比 stash 更适合「先放下这半边活去改 bug」。

---

## 4. 跳转：VSCode Java → IDEA 对应

| 动作 | VSCode（Java 扩展） | IDEA | 备注 |
|---|---|---|---|
| 跳到定义 | `F12` / `⌘Click` | `⌘B` / `⌘Click` | 习惯可直接沿用 ⌘Click |
| 预览定义（不跳走） | `⌥F12` Peek | `⌥Space` Quick Definition | 弹窗式，等价 |
| 找所有引用 | `⇧F12` | `⌥F7` Find Usages | IDEA 结果面板可分组/过滤 |
| 文件内符号 | `⌘⇧O` | `⌘F12` File Structure | — |
| 全项目符号 | `⌘T` | `⌥⌘O` Go to Symbol / `⇧⇧` Search Everywhere | — |
| 调用层级 | `⇧⌥H` | `⌃⌥H` Call Hierarchy | — |
| 类型层级 | — | `⌃H` Type Hierarchy | 看接口有哪些实现最直观 |
| 接口 → 实现 | `⌘F12` 后再跳 | `⌥⌘B` Go to Implementation | 本项目的 `Gateways.SupplyGateway` 等网关接口、`RateLimiter`、`MessagePublisher` 都是「一个接口多处实现」，这个键比翻文件快 |
| 「N references」可点击提示 | `java.referencesCodeLens.enabled` | **Code Vision**：`Settings → Editor → Inlay Hints` | 同一套语义信息，呈现位置不同 |
| 实现数提示 | `java.implementationsCodeLens.enabled` | Inlay Hints → Java → Implementations | 以实际条目为准 |
| 找 `@RequestMapping` 路径 | Spring Boot 扩展 | Ultimate 版端点视图 / `⌘Click` 注解值 | Community 版无端点面板 |

> 口径：IDE 只是同一份 PSI/索引的两种呈现。**索引没建好，两边都会「跳不过去」**——见第 5 节。

---

## 5. 「为什么我这里没提示」排查清单

颜色和补全同时失灵，九成不是设置问题，是**索引没建起来**：

1. **Power Save Mode**：`File → Power Save Mode` 别勾着，它会关掉后台代码洞察。
2. **等索引完成**：右下角进度条走完、Maven 项目已 Reload。
3. **文件在 Source Root 里**：`servers/src/main/java` 要显示为蓝色源码目录；根目录或被 exclude 的目录没有语义提示。
4. **JDK / 依赖**：`File → Project Structure → SDKs` 配好 JDK；依赖没下完补全列表就是空的。想看 Javadoc 需 `-sources.jar`。
5. **Community 版边界**：Java 基础补全、语义高亮、Inlay Hints、重构都有；**Spring bean 级导航、数据库工具、前端框架深度集成只有 Ultimate**。Spring 项目里 `xxxService.` 补不出来，多半是索引/依赖问题，不是版本限制。
6. **改完不生效**：`File → Invalidate Caches…` 勾选清除并重启，或 `File → Reload project from Maven`。

本项目特有：`servers/` 是 Maven 模块（`pom.xml`），改完 `pom.xml` 必须点 Maven 面板的 Reload，否则新增依赖不会进索引。

---

## 6. 最小落地顺序（5 分钟）

1. `Color Scheme` 复制一份自己的方案 → `Language Defaults → Semantic Highlighting` 勾上
2. `Java → Semantic Highlighting` 清继承、单独勾选，饱和度调低免得晃眼
3. `General → Code Completion` 勾齐 2.1 那 5 项
4. `Editor → Inlay Hints → Java` 勾 `Parameter names` + `Types`
5. 想更花哨再装 **Rainbow Brackets**（不要再叠加 Rainbow Variable）
6. 用下面片段验证：

```java
public class ColorProbe {
    private static final String PREFIX = "id-";   // 静态常量：独立色
    private String instanceField;                 // 实例字段：独立色

    public String build(String param) {           // param：语义色 A
        String local = param + instanceField;     // local：语义色 B
        return local.trim().toUpperCase();        // ← "." 后应自动弹方法列表
    }
}
```

预期：四类变量颜色各不相同；`local.` 后自动弹 `trim / toUpperCase / …` 并带文档；调用处显示灰色参数名。若 `local.` 不弹，先回第 5 节查索引，而不是翻补全设置。

---

## 7. 待办 / 未覆盖

- 本机 IDEA 2026.3 的「Code Vision」「Inlay Hints」子项名称未逐项截图核对，若与你设置页不符以页面为准。
- VSCode 侧的 `java.*` 设置名基于 Red Hat Java 扩展，版本升级后可能调整。
- 团队共享配色可导出 `.icls`，但本仓库暂未纳入版本控制（放 `data/` 或私有 gist 更合适）。
