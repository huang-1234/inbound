// ESLint 9 flat config（仓库级）
// 规则口径：.claude/rules/frontend-L1.md 为强制底线，frontend-L2.md 为推荐项。
// 用法：pnpm run lint（只检查）/ pnpm run fix（自动修复）。pre-commit 钩子会依次调用两者。
import js from '@eslint/js'
import globals from 'globals'
import tseslint from 'typescript-eslint'
import reactHooks from 'eslint-plugin-react-hooks'
import reactRefresh from 'eslint-plugin-react-refresh'

export default tseslint.config(
  {
    ignores: [
      '**/node_modules/**',
      '**/dist/**',
      '**/build/**',
      '**/target/**',
      '**/.idea/**',
      '**/.workbuddy/**',
      '**/coverage/**',
      // 文档与运维脚本不在 lint 范围（文档是 Markdown，脚本是 Bash）
      '20261127/**',
      'scripts/**',
    ],
  },

  js.configs.recommended,
  ...tseslint.configs.recommended,

  {
    files: ['apps/h5/**/*.{ts,tsx}'],
    languageOptions: {
      globals: { ...globals.browser },
      parserOptions: { ecmaFeatures: { jsx: true } },
    },
    plugins: {
      'react-hooks': reactHooks,
      'react-refresh': reactRefresh,
    },
    rules: {
      ...reactHooks.configs.recommended.rules,
      'react-refresh/only-export-components': ['warn', { allowConstantExport: true }],
      '@typescript-eslint/no-unused-vars': [
        'error',
        { argsIgnorePattern: '^_', varsIgnorePattern: '^_', caughtErrorsIgnorePattern: '^_' },
      ],
      // FE-L1-05：金额渲染只经 AmountLine，禁止自行格式化
      'no-restricted-syntax': [
        'warn',
        {
          selector: "CallExpression > MemberExpression.callee[property.name='toFixed']",
          message: 'FE-L1-05：金额格式化只走 AmountLine，禁止 toFixed。',
        },
        {
          selector: "CallExpression > MemberExpression.callee[property.name='toLocaleString']",
          message: 'FE-L1-05：金额格式化只走 AmountLine，禁止 toLocaleString。',
        },
      ],
    },
  },

  // FE-L1-08：dayjs 只允许从 src/lib/date.ts 出口引入
  {
    files: ['apps/h5/src/**/*.{ts,tsx}'],
    ignores: ['apps/h5/src/lib/date.ts'],
    rules: {
      'no-restricted-imports': [
        'error',
        {
          paths: [{ name: 'dayjs', message: 'FE-L1-08：时间统一从 @/lib/date 的出口引入。' }],
          patterns: [{ group: ['dayjs/*'], message: 'FE-L1-08：时间统一从 @/lib/date 的出口引入。' }],
        },
      ],
    },
  },

  // 测试与构建配置运行在 Node 环境
  {
    files: ['apps/h5/test/**/*.{ts,tsx}', 'apps/h5/vite.config.ts'],
    languageOptions: { globals: { ...globals.node } },
    rules: {
      // 测试里断言用的 any 与空函数是常态，降级为提示
      '@typescript-eslint/no-explicit-any': 'off',
      '@typescript-eslint/no-empty-function': 'off',
    },
  },

  // 配置文件本身（ESM，跑在 Node）
  {
    files: ['eslint.config.mjs', '**/*.config.{js,mjs,ts}'],
    languageOptions: { globals: { ...globals.node } },
  },

  // 需要类型信息的规则（FE-L1-19 禁悬空 Promise）
  {
    files: ['apps/h5/**/*.{ts,tsx}'],
    languageOptions: {
      parserOptions: {
        projectService: true,
        tsconfigRootDir: `${import.meta.dirname}/apps/h5`,
      },
    },
    rules: {
      '@typescript-eslint/no-floating-promises': 'error',
      '@typescript-eslint/await-thenable': 'error',
      '@typescript-eslint/no-misused-promises': 'warn',
    },
  },
)
