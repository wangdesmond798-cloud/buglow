import type { LoginResult, LoginUser, R } from '../../types'
import http from '../http'
import * as mock from './mock'

const USE_MOCK = import.meta.env.VITE_USE_MOCK === 'true'

export function login(username: string, password: string): Promise<R<LoginResult>> {
  return USE_MOCK ? mock.login(username, password) : http.post('/auth/login', { username, password })
}

export function getCurrentUser(): Promise<R<LoginUser>> {
  return USE_MOCK ? mock.getCurrentUser() : http.get('/auth/me')
}

export function logout(): Promise<R<void>> {
  return USE_MOCK ? mock.logout() : http.post('/auth/logout')
}

/** 读取当前用户的界面设计配置（JSON 字符串） */
export function getTheme(): Promise<R<string | null>> {
  return USE_MOCK ? mock.getTheme() : http.get('/auth/theme')
}

/** 保存当前用户的界面设计配置（JSON 字符串） */
export function saveTheme(settings: string): Promise<R<void>> {
  return USE_MOCK ? mock.saveTheme(settings) : http.put('/auth/theme', { settings })
}

/** 读取组织默认主题（可匿名） */
export function getOrgDefaultTheme(): Promise<R<string | null>> {
  return USE_MOCK ? mock.getOrgDefaultTheme() : http.get('/auth/theme/default')
}

/** 管理员保存组织默认主题 */
export function saveOrgDefaultTheme(settings: string): Promise<R<void>> {
  return USE_MOCK ? mock.saveOrgDefaultTheme(settings) : http.put('/auth/theme/default', { settings })
}
