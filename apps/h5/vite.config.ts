import { defineConfig } from 'vitest/config'
import react from '@vitejs/plugin-react'
import type { Plugin } from 'vite'
import { HTML_ENTRY, PAGE_ROUTES } from './src/routes'

function printPagePaths(): Plugin {
  return {
    name: 'print-page-paths',
    configureServer(server) {
      server.httpServer?.once('listening', () => {
        const base = server.resolvedUrls?.local[0]
          ?? `http://localhost:${server.config.server.port ?? 5173}/`
        const origin = base.replace(/\/$/, '')
        const lines = PAGE_ROUTES.map((route) => {
          const url = `${origin}${route.example}`
          return `  ${route.name.padEnd(17)} ${route.path.padEnd(28)} HTML ${HTML_ENTRY.padEnd(13)} URL ${url}`
        })
        server.config.logger.info(`\n页面路径（SPA 共用 ${HTML_ENTRY}）:\n${lines.join('\n')}\n`)
      })
    },
  }
}

// 默认连本地 8080；多实例联调时用 VITE_PROXY_TARGET=http://localhost:8081 覆盖。
const apiProxy = {
  '/api': {
    target: (globalThis as { process?: { env: Record<string, string | undefined> } })
      .process?.env.VITE_PROXY_TARGET ?? 'http://localhost:8080',
    changeOrigin: true,
  },
}

export default defineConfig({
  plugins: [react(), printPagePaths()],
  build: {
    rollupOptions: {
      output: {
        // React 运行时必须留在 entry chunk 同步加载：它被 index.html 直接引用，
        // 拆成异步 chunk 会让首屏多一轮网络往返。路由页面仍各自独立 chunk。
        manualChunks(id) {
          if (id.includes('node_modules/react') || id.includes('node_modules/scheduler')) {
            return 'react-vendor'
          }
          return undefined
        },
      },
    },
  },
  server: {
    proxy: apiProxy,
  },
  // preview 用同一套代理：验证生产构建产物（分包与懒加载的真实表现）时也能联调后端。
  preview: {
    proxy: apiProxy,
  },
  test: {
    environment: 'jsdom',
    setupFiles: ['./test/setup.ts'],
  },
})
