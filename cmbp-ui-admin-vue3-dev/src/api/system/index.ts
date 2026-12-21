import type { PageQuery, PageResult, R, SysDept, SysMenu, SysRole, SysUser } from '../../types'
import http from '../http'

// 用户管理
export function pageUsers(q: PageQuery): Promise<R<PageResult<SysUser>>> {
  return http.get('/users', { params: q })
}

export function userRoles(id: number): Promise<R<number[]>> {
  return http.get(`/users/${id}/roles`)
}

export function createUser(data: SysUser & { roleIds?: number[] }): Promise<R<SysUser>> {
  return http.post('/users', data)
}

export function updateUser(id: number, data: SysUser & { roleIds?: number[] }): Promise<R<SysUser>> {
  return http.put(`/users/${id}`, data)
}

export function deleteUser(id: number): Promise<R<void>> {
  return http.delete(`/users/${id}`)
}

export function resetPassword(id: number): Promise<R<void>> {
  return http.post(`/users/${id}/reset-password`)
}

// 角色管理
export function listRoles(): Promise<R<SysRole[]>> {
  return http.get('/roles')
}

export function roleMenus(id: number): Promise<R<number[]>> {
  return http.get(`/roles/${id}/menus`)
}

export function createRole(data: SysRole): Promise<R<SysRole>> {
  return http.post('/roles', data)
}

export function updateRole(id: number, data: SysRole): Promise<R<SysRole>> {
  return http.put(`/roles/${id}`, data)
}

export function deleteRole(id: number): Promise<R<void>> {
  return http.delete(`/roles/${id}`)
}

// 菜单管理
export function listMenus(): Promise<R<SysMenu[]>> {
  return http.get('/menus')
}

export function myMenus(): Promise<R<SysMenu[]>> {
  return http.get('/menus/my')
}

export function createMenu(data: SysMenu): Promise<R<SysMenu>> {
  return http.post('/menus', data)
}

export function updateMenu(id: number, data: SysMenu): Promise<R<SysMenu>> {
  return http.put(`/menus/${id}`, data)
}

export function deleteMenu(id: number): Promise<R<void>> {
  return http.delete(`/menus/${id}`)
}

// 部门管理
export function listDepts(): Promise<R<SysDept[]>> {
  return http.get('/depts')
}

export function createDept(data: SysDept): Promise<R<SysDept>> {
  return http.post('/depts', data)
}

export function updateDept(id: number, data: SysDept): Promise<R<SysDept>> {
  return http.put(`/depts/${id}`, data)
}

export function deleteDept(id: number): Promise<R<void>> {
  return http.delete(`/depts/${id}`)
}
