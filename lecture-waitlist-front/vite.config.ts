import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'
import { fileURLToPath, URL } from 'node:url'

export default defineConfig({
  plugins: [vue()],
  resolve: {
    alias: {
      '@': fileURLToPath(new URL('./src', import.meta.url))
    }
  },
  server: {
    port: 5173,
    proxy: {
      // 规则 15：开发期把 /api 代理到后端，禁止跨域直连后端 8080
      '/api': {
        target: 'http://localhost:8080',
        changeOrigin: true
      }
    }
  },
  build: {
    // 规则 20：构建期前端产物复制进后端 static/，运行态单 jar 同源
    outDir: '../lecture-waitlist-backend/src/main/resources/static',
    emptyOutDir: true
  }
})
