import { defineConfig } from 'vitest/config'
import { loadEnv } from 'vite'
import react from '@vitejs/plugin-react'
import tailwindcss from '@tailwindcss/vite'

export default defineConfig(({ mode }) => {
  const env = loadEnv(mode, process.cwd(), ['VITE_', 'VIGIL_DEV_'])
  const base = env.VITE_APP_BASE_PATH || '/'
  if (!/^\/(?:[\w-]+\/)*$/.test(base))
    throw new Error('VITE_APP_BASE_PATH must be a root-relative path ending in /')
  if (mode === 'cloud') {
    const origin = env.VITE_API_ORIGIN ?? ''
    const parsed = URL.canParse(origin) ? new URL(origin) : null
    if (parsed?.protocol !== 'https:' || parsed.origin !== origin)
      throw new Error('VITE_API_ORIGIN must be a single HTTPS origin for the cloud build')
  }
  return {
    base,
    plugins: [react(), tailwindcss()],
    server: {
      proxy: {
        '/api/v1': { target: env.VIGIL_DEV_API_TARGET || 'http://127.0.0.1:8080' },
      },
    },
    test: { environment: 'jsdom', setupFiles: './src/test/setup.ts', pool: 'threads' },
  }
})
