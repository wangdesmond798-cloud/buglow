import type { LoginResult, LoginUser, R } from '../../types'

const ok = <T>(data: T): R<T> => ({ code: 0, message: 'ok', data })

const mockUser: LoginUser = {
  id: 1,
  username: 'admin',
  nickname: '管理员',
  role: 'admin'
}

export function login(username: string, password: string): Promise<R<LoginResult>> {
  if (username === 'admin' && password === 'admin123') {
    return Promise.resolve(ok({ token: 'mock-token', user: mockUser }))
  }
  return Promise.resolve({ code: 400, message: '用户名或密码错误', data: null as unknown as LoginResult })
}

export function getCurrentUser(): Promise<R<LoginUser>> {
  return Promise.resolve(ok(mockUser))
}

export function logout(): Promise<R<void>> {
  return Promise.resolve(ok(undefined))
}

const THEME_KEY = 'bugflow_theme_mock'
const ORG_THEME_KEY = 'bugflow_theme_org_default'

export function getTheme(): Promise<R<string | null>> {
  return Promise.resolve(ok(localStorage.getItem(THEME_KEY)))
}

export function saveTheme(settings: string): Promise<R<void>> {
  localStorage.setItem(THEME_KEY, settings)
  return Promise.resolve(ok(undefined))
}

export function getOrgDefaultTheme(): Promise<R<string | null>> {
  return Promise.resolve(ok(localStorage.getItem(ORG_THEME_KEY)))
}

export function saveOrgDefaultTheme(settings: string): Promise<R<void>> {
  localStorage.setItem(ORG_THEME_KEY, settings)
  return Promise.resolve(ok(undefined))
}
