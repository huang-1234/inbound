# IDEA 对标 VSCode 的 TypeScript 编码体验（已落盘 + 实测）

> 生成：2026-12-01 02:29 ／ 更新：2026-12-01 02:5x（IDEA 退出后写入配置并逐项实测）
> 环境：IntelliJ IDEA 2026.3 Ultimate（`IU-263.7307.200`，macOS，界面 zh-CN）+ VSCode
> 原则：所有「已生效」结论都用 IDEA 自带格式化器（`idea format`）跑过，不靠推测；跑不通的明确标注。

---

## 0. 这次到底改了什么

| 项 | 状态 | 落地位置 |
|---|---|---|
| 键位 → VSCode | ✅ 已写入（待 UI 确认） | `options/keymap.xml`（`active_keymap = VSCode OSX (Migrated)`） |
| 项目代码样式 | ✅ 已写入 | `.idea/codeStyles/Project.xml` + `codeStyleConfig.xml` |
| 跨 IDE 格式基线 | ✅ 新增 | 仓库根 `.editorconfig` |
| Node 解释器 → 22.22.2 | ✅ 已装并指过去 | `nvm install 22.22.2`；`options/nodejs.xml` |
| 保存时格式化 | ⏸ 故意不开 | 与你 VSCode 现状一致（见 §1） |
| ESLint 集成 | ⬜ 仍需 UI | 属于项目内设置，IDEA 关闭时无法可靠预置 |
| Code Vision / Inlay Hints | ⬜ 仍需 UI | 同上 |

回滚：全局配置备份在 `~/Library/Application Support/JetBrains/IntelliJIdea2026.3/options.bak.20261201-023035`，项目 `.idea` 备份在 `/tmp/idea.bak.20261201-023035`。

---

## 1. 格式化实测结论（最该看的一节）

用 `idea format -r` 把 `apps/h5` 的 `src` + `test` 共 **82 个文件**整棵拷出来格式化，再逐文件比对：

| 文件类型 | 数量 | 结果 |
|---|---|---|
| `.ts`（非 JSX） | 13 | **12 个零差异**；1 个（`i18n/sdk.ts`）被插了空行 |
| `.tsx` | 26 | **全部有差异**，主因是 `<T id="X" />` → `<T id="X"/>`（自闭合斜杠前空格被吃掉） |
| `.css` | 16 | **全部有差异**，单行规则被展开成多行（`.bar { display: flex; … }` → 每属性一行） |
| `.java` | 抽样 2（`OrderService`、`TradeRepository`） | **零差异** |

**这意味着什么：**

- 引号、分号、缩进、import 花括号内空格、对象字面量空格——这五项**已经对齐**，不会再出现「一保存全仓重排」的灾难；
- 但 `.tsx` 和 `.css` **做不到零差异**。TSX 的 `/>` 空格我在 `Project.xml` 里试过 `SPACE_INSIDE_EMPTY_TAG` / `SPACES_INSIDE_EMPTY_TAG` / `HTML_SPACE_INSIDE_EMPTY_TAG` 三个候选，**实测全部无效**（写进文件后重跑格式化，空格照样被吃掉），所以没有留在配置里；CSS 的单行规则保留项在插件包里也没找到对应常量。

**所以建议：**

1. **不要开「保存时重新格式化」**——你 VSCode 现在也没开（`editor.codeActionsOnSave` 全注释、`formatOnSave=false`），行为一致；
2. 手动格式化时：`.ts` / `.java` 可以放心 `⇧⌥F`；`.tsx` / `.css` 按完先看一眼 `git diff`，能接受再留；
3. 真想让 TSX 零差异，去 `设置 → 编辑器 → 代码样式 → HTML/JSX → 空格` 里找「空标签」相关勾选项自己试——UI 里的名字和我试的三个都不匹配，说明它走的是另一套 key。

---

## 2. 已写入的代码样式细节

`.idea/codeStyles/Project.xml` 里每个选项都是**在项目模式下跑通格式化验证**的，注释里也写了哪个近似写法无效：

| 选项 | 值 | 作用 |
|---|---|---|
| `USE_DOUBLE_QUOTES` | false | 单引号 |
| `USE_SEMICOLON_AFTER_STATEMENT` | false | 语句不加分号 |
| `SPACES_WITHIN_IMPORTS` | true | `import { a, b }` 花括号留空格 |
| `SPACES_WITHIN_OBJECT_LITERAL_BRACES` | true | `{ once: true }` 留空格 |
| `KEEP_SIMPLE_METHODS_IN_ONE_LINE` / `KEEP_SIMPLE_BLOCKS_IN_ONE_LINE` | true | `() => { throw … }` 不被拆行 |
| `indentOptions.INDENT_SIZE` | TS/JS 2、Java 4 | 缩进 |

两个踩过的坑，写进注释免得以后回退：

- **缩进必须写在 `<indentOptions>` 里**，直接挂在 `<codeStyleSettings>` 下会被静默忽略（第一版就是这么错的，格式化出来是 4 空格）；
- `SPACES_WITHIN_OBJECT_LITERAL_BRACES` 是唯一生效的写法，`SPACE_WITHIN_…` 和 `SPACES_WITHIN_OBJECT_LITERALS` 都被忽略——后两个长得更像"标准"，但确实没用。

> 复现命令：`/Applications/IntelliJ IDEA.app/Contents/MacOS/idea format <文件>`（项目内路径才会读项目样式）。注意：**上一次格式化进程没退干净时，下一条命令会打印「一次只能运行一个 IDEA 实例」并直接不干活**——我第一次就是在这一步误判成"零差异"，所以每次都要看输出里有没有 `N file(s) formatted`。

---

## 3. 键位（按 `keymap-vscode` 插件 XML 实测）

已切成 **`VSCode OSX (Migrated)`**。注意这里踩过一个坑：第一次写的是 `VSCode OSX`（插件原始名），结果 **IDEA 不认这个名字，直接把 `keymap.xml` 删掉了**——`options/keymap.xml` 消失、回到默认键位。真正存在的是迁移副本：`keymaps/VSCode OSX _Migrated_.xml`（`name="VSCode OSX (Migrated)" parent="VSCode OSX"`，`keymapFlags.xml` 里也有同名记录），改用它才对。

下面这些无需再配：

| 动作 | VSCode | IDEA | 动作 ID |
|---|---|---|---|
| 快速打开文件 | `⌘P` | `⌘P` | `GotoFile` |
| 命令面板 | `⇧⌘P` | `⇧⌘P` | `GotoAction` |
| 选中下一个相同词 | `⌘D` | `⌘D` | `SelectNextOccurrence` |
| 终端 | `⌃\`` | `⌃\`` | `ActivateTerminalToolWindow` |
| 格式化 | `⇧⌥F` | `⇧⌥F` | `ReformatCode` |
| 整理 import | `⇧⌥O` | `⇧⌥O` | `OptimizeImports` |
| 跳定义 / 重命名 / 快速修复 | `F12` / `F2` / `⌘.` | 同 | `GotoDeclaration` / `RenameElement` / `ShowIntentionActions` |
| 查找引用 | `⇧F12` | `⇧⌥F12` | `FindUsages` |
| 返回 | `⌃-` | `⌃-` | `Back` |

缺口只有一个明显的：复制当前行（VSCode `⇧⌥↓`），如需可在 `设置 → 按键映射` 搜「复制行」自行绑定。

---

## 4. 还需要你在 UI 里点的三处

IDEA 关闭时无法可靠预置（不确定其存放文件，写错等于没配），这三处各是一次点击、一次勾选：

1. **ESLint**：`设置 → 语言和框架 → JavaScript → 代码质量工具 → ESLint` → 勾「启用」→ 选「自动配置」（读根目录 `eslint.config.mjs`）→ 保持「保存时运行 fix」**关闭**。
2. **自动导入**：`设置 → 编辑器 → 常规 → 自动导入` → TypeScript/JavaScript 勾「即时优化导入」「即时添加无歧义导入」。
3. **内联提示**：`设置 → 编辑器 → 内联提示` → TypeScript 勾参数名/类型/返回值；Code Vision 勾 Usages。

---

## 5. 重启后 60 秒自检

1. `⌘,` → 按键映射，顶部是否显示 **VSCode OSX (Migrated)**（若还是 macOS 默认，手动选一次——这是唯一一个我无法离线验证的项，见 §3）；
2. `⌘,` → 语言和框架 → Node.js，解释器是否为 **v22.22.2**；
3. `⌘,` → 编辑器 → 代码样式，方案是否为 **项目**；
4. 打开 `apps/h5/src/api/client.ts`，`⇧⌥F` → `git diff --stat` 应**为空**（该文件实测零差异）；
5. 输入 `const n: number = 'x'` 应立刻标红（TS 服务在线）。

---

## 6. 未覆盖

- `.tsx` / `.css` 的零差异（原因见 §1，选项未找到）；
- 保存动作、ESLint、Code Vision 三个 UI 项；
- CodeGlance Pro 等插件未装。
