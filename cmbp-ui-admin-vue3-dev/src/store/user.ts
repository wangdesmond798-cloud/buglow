import { reactive } from 'vue'
import type { LoginUser } from '../types'

const TOKEN_KEY = 'bugflow_token'
const USER_KEY = 'bugflow_user'
const REMEMBER_KEY = 'bugflow_remember'

export const userState = reactive({
  token: '',
  user: null as LoginUser | null
})

function activeStorage(): Storage {
  return localStorage.getItem(REMEMBER_KEY) === '1' ? localStorage : sessionStorage
}

export function getToken(): string {
  return userState.token || activeStorage().getItem(TOKEN_KEY) || ''
}

export function restoreAuth() {
  const token = localStorage.getItem(TOKEN_KEY) || sessionStorage.getItem(TOKEN_KEY) || ''
  const raw = localStorage.getItem(USER_KEY) || sessionStorage.getItem(USER_KEY)
  userState.token = token
  try {
    userState.user = raw ? JSON.parse(raw) as LoginUser : null
  } catch {
    userState.user = null
  }
}

export function setAuth(token: string, user: LoginUser, remember: boolean) {
  clearStorage()
  localStorage.setItem(REMEMBER_KEY, remember ? '1' : '0')
  const storage = remember ? localStorage : sessionStorage
  storage.setItem(TOKEN_KEY, token)
  storage.setItem(USER_KEY, JSON.stringify(user))
  userState.token = token
  userState.user = user
}

export function clearAuth() {
  clearStorage()
  localStorage.removeItem(REMEMBER_KEY)
  userState.token = ''
  userState.user = null
}

function clearStorage() {
  localStorage.removeItem(TOKEN_KEY)
  localStorage.removeItem(USER_KEY)
  sessionStorage.removeItem(TOKEN_KEY)
  sessionStorage.removeItem(USER_KEY)
}

restoreAuth()
