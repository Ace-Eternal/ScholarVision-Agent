import { defineConfig, loadEnv } from 'vite'
import vue from '@vitejs/plugin-vue'

export default defineConfig(({ mode }) => {
  // 隔离联调可换用本机另一个后端端口，开发与预览共用代理。
  const port = Number(loadEnv(mode, '.', 'SV_API_PORT').SV_API_PORT ?? 8080)
  if (!Number.isInteger(port) || port < 1 || port > 65535) throw new Error('SV_API_PORT 无效')
  return {
    define: { 'import.meta.env.SV_API_PORT': JSON.stringify(port) },
    plugins: [vue()],
    server: {
      host: '127.0.0.1',
      port: 5173,
      strictPort: true,
      proxy: { '/api': { target: `http://127.0.0.1:${port}`, changeOrigin: false } }
    }
  }
})
