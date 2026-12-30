import axios from 'axios'
import { ElMessage } from 'element-plus'
import { clearAuth, getToken } from '../store/user'

/** 接口错误；保留 response.data.message，兼容各页面已有的取值方式 */
export class ApiError extends Error {
  code: number
  response: { status?: number; data: { code: number; message: string } }
  /** 已提示过或无需提示 */
  handled = false

  constructor(code: number, message: string, status?: number) {
    super(message)
    this.name = 'ApiError'
    this.code = code
    this.response = { status, data: { code, message } }
  }
}

export function errorMessage(e: unknown, fallback = '请求失败'): string {
  const err = e as { response?: { data?: { message?: string } }; message?: string } | null
  return err?.response?.data?.message || err?.message || fallback
}

/** 页面没有自行处理的接口错误，在这里统一提示 */
export function reportApiError(e: unknown): boolean {
  if (!(e instanceof ApiError)) return false
  if (!e.handled) {
    e.handled = true
    ElMessage.error({ message: e.message, grouping: true })
  }
  return true
}

window.addEventListener('unhandledrejection', event => {
  if (reportApiError(event.reason)) event.preventDefault()
})

const http = axios.create({
  baseURL: import.meta.env.VITE_API_BASE || '/api',
  timeout: 15000
})

http.interceptors.request.use(config => {
  const token = getToken()
  if (token) {
    config.headers.Authorization = `Bearer ${token}`
  }
  return config
})

let redirecting = false
function toLogin() {
  clearAuth()
  if (window.location.pathname !== '/login' && !redirecting) {
    redirecting = true
    const redirect = encodeURIComponent(window.location.pathname + window.location.search)
    window.location.href = `/login?redirect=${redirect}`
  }
}

http.interceptors.response.use(
  res => {
    const body = res.data
    // 后端业务错误同样返回 HTTP 200，用 code 区分
    if (body && typeof body === 'object' && typeof body.code === 'number' && body.code !== 0 && 'message' in body) {
      const error = new ApiError(body.code, body.message || '请求失败', res.status)
      if (body.code === 401 && !res.config.url?.includes('/auth/login')) {
        error.handled = true
        toLogin()
      }
      return Promise.reject(error)
    }
    return body
  },
  err => {
    if (axios.isCancel(err)) return Promise.reject(err)
    const status: number | undefined = err.response?.status
    let message: string = err.response?.data?.message || ''
    if (!message) {
      if (err.code === 'ECONNABORTED' || err.code === 'ETIMEDOUT') message = '请求超时，请稍后重试'
      else if (!status) message = '无法连接后端服务，请确认后端已启动'
      else message = `服务异常（HTTP ${status}），请确认后端运行正常`
    }
    const error = new ApiError(status || -1, message, status)
    if (status === 401) {
      error.handled = true
      toLogin()
    }
    return Promise.reject(error)
  }
)

export default http
