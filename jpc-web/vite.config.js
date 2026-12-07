import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'
import path from 'path'

// 前端统一挂在 /jpc/ 前缀下，构建产物输出到 jpc-server 的 resources/web，
// 随服务端 jar 一起打包，由 WebServer 通过 classpath:web 提供静态资源
export default defineConfig({
  plugins: [vue()],
  base: '/jpc/',
  resolve: {
    alias: {
      '@': path.resolve(__dirname, './src')
    }
  },
  build: {
    outDir: '../jpc-server/src/main/resources/web',
    emptyOutDir: true
  },
  server: {
    port: 3000,
    proxy: {
      // 开发模式下接口转发到后端（后端统一前缀 /jpc/api）
      '/jpc/api': {
        target: 'http://localhost:8080',
        changeOrigin: true
      }
    }
  }
})
