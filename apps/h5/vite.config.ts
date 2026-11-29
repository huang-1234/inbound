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

export default defineConfig({
  plugins: [react(), printPagePaths()],
  server: {
    proxy: {
      '/api': {
        // 默认连本地 8080；多实例联调时用 VITE_PROXY_TARGET=http://localhost:8081 覆盖。
        target: (globalThis as { process?: { env: Record<string, string | undefined> } })
          .process?.env.VITE_PROXY_TARGET ?? 'http://localhost:8080',
        changeOrigin: true,
      },
    },
  },
  test: {
    environment: 'jsdom',
    setupFiles: ['./test/setup.ts'],
  },
})
