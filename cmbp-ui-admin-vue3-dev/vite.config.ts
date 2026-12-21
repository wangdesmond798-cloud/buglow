import { resolve } from 'path'
import { loadEnv, defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'

// 对齐参考项目 cmbp-ui-admin-vue3-dev 的 vite.config 组织方式：按 mode 读取环境变量
export default defineConfig(({ mode }) => {
  const root = process.cwd()
  const env = loadEnv(mode, root)
  const port = Number(env.VITE_PORT || 5173)
  const apiUrl = env.VITE_API_URL || '/api'
  const baseUrl = env.VITE_BASE_URL || 'http://127.0.0.1:8080'

  return {
    base: env.VITE_BASE_PATH || '/',
    plugins: [vue()],
    resolve: {
      alias: {
        '@': resolve(root, 'src')
      }
    },
    server: {
      port,
      host: '0.0.0.0',
      proxy: {
        [apiUrl]: {
          target: baseUrl,
          changeOrigin: true
        }
      }
    }
  }
})
