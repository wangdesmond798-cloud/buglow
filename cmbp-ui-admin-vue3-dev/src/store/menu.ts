import { ref } from 'vue'
import { myMenus } from '../api/system'
import type { SysMenu } from '../types'

export const menuState = ref<SysMenu[]>([])
export const menuLoaded = ref(false)

/** 将平铺菜单整理成树，过滤掉隐藏/禁用项和按钮 */
export function buildMenuTree(menus: SysMenu[]): SysMenu[] {
  const source = menus
    .filter(item => item.enabled !== 0 && item.visible !== 0 && item.type !== 'B')
    .map(item => ({ ...item }))

  const byId = new Map<number, SysMenu>()
  source.forEach(item => {
    if (item.id != null) byId.set(item.id, item)
  })

  const roots: SysMenu[] = []
  source.forEach(item => {
    const parent = item.parentId && item.parentId !== 0 ? byId.get(item.parentId) : undefined
    if (parent) {
      if (!parent.children) parent.children = []
      parent.children.push(item)
    } else {
      roots.push(item)
    }
  })

  const sortTree = (items: SysMenu[]) => {
    items.sort((a, b) => (a.sort ?? 0) - (b.sort ?? 0) || (a.id ?? 0) - (b.id ?? 0))
    items.forEach(item => {
      if (item.children?.length) sortTree(item.children)
    })
  }
  sortTree(roots)
  return roots
}

/** 拉取当前用户可见菜单；失败时回退为空，由布局层使用静态菜单兜底 */
export async function loadMenus(force = false): Promise<SysMenu[]> {
  if (menuLoaded.value && !force) return menuState.value
  try {
    const res = await myMenus()
    menuState.value = buildMenuTree(Array.isArray(res.data) ? res.data : [])
  } catch {
    menuState.value = []
  }
  menuLoaded.value = true
  return menuState.value
}

export function hasMenuPath(menus: SysMenu[], path: string): boolean {
  return menus.some(m => (m.path === path && !m.children?.length) || hasMenuPath(m.children || [], path))
}

/** 当前账号的菜单中是否有该页面，用于决定是否展示跳转入口 */
export function canOpenMenu(path: string): boolean {
  return import.meta.env.VITE_USE_MOCK === 'true' || hasMenuPath(menuState.value, path)
}

export function clearMenus() {
  menuState.value = []
  menuLoaded.value = false
}
