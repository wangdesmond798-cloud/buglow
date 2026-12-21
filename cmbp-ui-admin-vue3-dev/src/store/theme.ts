import { reactive } from 'vue'
import { getTheme as getThemeApi, saveTheme as saveThemeApi } from '../api/auth'
import { defaultGlobalColumnConfig, GLOBAL_COLUMN_KEYS } from '../config/listColumns'
import { defaultGlobalFilterConfig, GLOBAL_FILTER_KEYS } from '../config/listFilters'
import { DEFAULT_FUZZY_SETTINGS, type FuzzySettings } from '../config/fuzzySearch'
import { userState } from './user'

export type ThemeMode = 'light' | 'dark' | 'auto'
export type SidebarTheme = 'dark' | 'light'
export type UiSize = 'large' | 'default' | 'small'
export type TableSize = 'large' | 'default' | 'small'

export interface ListColumnConfig {
  order: string[]
  hidden: string[]
}

export interface FilterSettings {
  /** 是否显示高级筛选面板 */
  enabled: boolean
  /** 高级筛选面板是否默认展开 */
  defaultExpanded: boolean
  /** 每行筛选项数量 */
  columns: 1 | 2 | 3 | 4
  /** 全局筛选字段顺序与隐藏字段，所有列表共用 */
  order: string[]
  hidden: string[]
}

export interface ListSettings {
  pageSize: number
  size: TableSize
  striped: boolean
  border: boolean
  showIndex: boolean
  /** 全局列顺序与隐藏列，所有列表共用 */
  columnOrder: string[]
  hiddenColumns: string[]
  /** 全局高级筛选配置 */
  filters: FilterSettings
  /** 全局模糊查询配置 */
  fuzzy: FuzzySettings
}

export interface ThemeSettings {
  mode: ThemeMode
  primary: string
  sidebar: SidebarTheme
  size: UiSize
  radius: number
  lists: ListSettings
}

export interface PrimaryPreset {
  key: string
  label: string
  color: string
}

export const PRIMARY_PRESETS: PrimaryPreset[] = [
  { key: 'blue', label: '科技蓝', color: '#0b7285' },
  { key: 'sky', label: '海天青', color: '#0ea5e9' },
  { key: 'green', label: '生机绿', color: '#16a34a' },
  { key: 'orange', label: '活力橙', color: '#ea580c' },
  { key: 'purple', label: '典雅紫', color: '#7c3aed' },
  { key: 'red', label: '热情红', color: '#dc2626' }
]

const DEFAULT_LIST_SETTINGS: ListSettings = {
  pageSize: 20,
  size: 'default',
  striped: true,
  border: true,
  showIndex: false,
  columnOrder: defaultGlobalColumnConfig().order,
  hiddenColumns: [],
  filters: {
    enabled: true,
    defaultExpanded: true,
    columns: 3,
    order: defaultGlobalFilterConfig().order,
    hidden: []
  },
  fuzzy: { ...DEFAULT_FUZZY_SETTINGS }
}

const DEFAULT_SETTINGS: ThemeSettings = {
  mode: 'light',
  primary: 'blue',
  sidebar: 'dark',
  size: 'default',
  radius: 8,
  lists: DEFAULT_LIST_SETTINGS
}

export const themeState = reactive<ThemeSettings>({ ...DEFAULT_SETTINGS })

function storageKey(): string {
  return `bugflow_theme_${userState.user?.username || 'default'}`
}

function primaryColor(): string {
  return (PRIMARY_PRESETS.find(item => item.key === themeState.primary) || PRIMARY_PRESETS[0]).color
}

function hexToRgb(hex: string): [number, number, number] {
  const raw = hex.replace('#', '')
  const full = raw.length === 3 ? raw.split('').map(ch => ch + ch).join('') : raw
  return [
    parseInt(full.slice(0, 2), 16),
    parseInt(full.slice(2, 4), 16),
    parseInt(full.slice(4, 6), 16)
  ]
}

function mix(color: string, target: [number, number, number], weight: number): string {
  const [r, g, b] = hexToRgb(color)
  const blend = (value: number, to: number) => Math.round(value + (to - value) * weight)
  return `rgb(${blend(r, target[0])}, ${blend(g, target[1])}, ${blend(b, target[2])})`
}

/** 把当前主题写到 DOM，Element Plus 与自定义样式都读取这些变量 */
export function applyTheme(): void {
  const root = document.documentElement
  const prefersDark = window.matchMedia?.('(prefers-color-scheme: dark)').matches ?? false
  const dark = themeState.mode === 'dark' || (themeState.mode === 'auto' && prefersDark)
  const color = primaryColor()

  const radius = `${themeState.radius}px`
  root.classList.toggle('dark', dark)
  root.dataset.sidebar = themeState.sidebar
  root.style.setProperty('--bf-primary', color)
  root.style.setProperty('--bf-radius', radius)
  // Element Plus 组件（按钮/输入框/标签/卡片/弹窗等）使用自己的圆角变量，
  // 必须一起设置，否则只改 --bf-radius 列表页不会有任何变化。
  root.style.setProperty('--el-border-radius-base', radius)
  root.style.setProperty('--el-border-radius-small', radius)
  root.style.setProperty('--el-card-border-radius', radius)
  root.style.setProperty('--el-color-primary', color)
  root.style.setProperty('--el-color-primary-light-3', mix(color, [255, 255, 255], 0.3))
  root.style.setProperty('--el-color-primary-light-5', mix(color, [255, 255, 255], 0.5))
  root.style.setProperty('--el-color-primary-light-7', mix(color, [255, 255, 255], 0.7))
  root.style.setProperty('--el-color-primary-light-8', mix(color, [255, 255, 255], 0.8))
  root.style.setProperty('--el-color-primary-light-9', mix(color, [255, 255, 255], 0.9))
  root.style.setProperty('--el-color-primary-dark-2', mix(color, [0, 0, 0], 0.2))
}

function parseSettings(raw: string | null): Partial<ThemeSettings> | null {
  if (!raw) return null
  try {
    const parsed: unknown = JSON.parse(raw)
    return parsed && typeof parsed === 'object' ? parsed as Partial<ThemeSettings> : null
  } catch {
    return null
  }
}

type LegacyListSettings = ListSettings & { columns?: Record<string, ListColumnConfig> }

function normalizeFilters(value: FilterSettings | undefined): FilterSettings {
  const defaults = DEFAULT_LIST_SETTINGS.filters
  const raw = value || defaults
  const order = [...(Array.isArray(raw.order) ? raw.order : defaults.order)]
  GLOBAL_FILTER_KEYS.forEach(key => {
    if (!order.includes(key)) order.push(key)
  })
  const columns = ([1, 2, 3, 4] as number[]).includes(raw.columns) ? raw.columns : defaults.columns
  return {
    enabled: typeof raw.enabled === 'boolean' ? raw.enabled : defaults.enabled,
    defaultExpanded: typeof raw.defaultExpanded === 'boolean' ? raw.defaultExpanded : defaults.defaultExpanded,
    columns,
    order,
    hidden: (Array.isArray(raw.hidden) ? raw.hidden : defaults.hidden).filter(key => order.includes(key))
  }
}

function normalizeFuzzy(value: FuzzySettings | undefined): FuzzySettings {
  const defaults = DEFAULT_FUZZY_SETTINGS
  const raw = value || defaults
  return {
    enabled: typeof raw.enabled === 'boolean' ? raw.enabled : defaults.enabled,
    placeholder: typeof raw.placeholder === 'string' && raw.placeholder ? raw.placeholder : defaults.placeholder,
    instant: typeof raw.instant === 'boolean' ? raw.instant : defaults.instant
  }
}

function normalizeLists(value: ListSettings | undefined): ListSettings {
  const raw = value as LegacyListSettings | undefined
  const defaults = DEFAULT_LIST_SETTINGS

  // 兼容旧版本：按列表分别保存的列配置迁移为全局配置
  if (!Array.isArray(raw?.columnOrder) && raw?.columns) {
    const bugOrder = raw.columns.bugs?.order || []
    const taskOrder = raw.columns.tasks?.order || []
    const order = [...bugOrder, ...taskOrder.filter(key => !bugOrder.includes(key))]
    GLOBAL_COLUMN_KEYS.forEach(key => {
      if (!order.includes(key)) order.push(key)
    })
    const hidden = [...(raw.columns.bugs?.hidden || []), ...(raw.columns.tasks?.hidden || [])]
      .filter((key, index, list) => list.indexOf(key) === index)
    return {
      ...defaults,
      ...(raw || {}),
      columnOrder: order,
      hiddenColumns: hidden,
      filters: normalizeFilters(raw?.filters),
      fuzzy: normalizeFuzzy(raw?.fuzzy)
    }
  }

  const order = [...(raw?.columnOrder || defaults.columnOrder)]
  GLOBAL_COLUMN_KEYS.forEach(key => {
    if (!order.includes(key)) order.push(key)
  })
  const hidden = (raw?.hiddenColumns || defaults.hiddenColumns).filter(key => order.includes(key))
  return {
    ...defaults,
    ...(raw || {}),
    columnOrder: order,
    hiddenColumns: hidden,
    filters: normalizeFilters(raw?.filters),
    fuzzy: normalizeFuzzy(raw?.fuzzy)
  }
}

function merge(patch: Partial<ThemeSettings>): void {
  Object.assign(themeState, patch)
  themeState.lists = normalizeLists(themeState.lists)
}

function cacheLocally(): void {
  localStorage.setItem(storageKey(), JSON.stringify(themeState))
}

/** 立即生效并写入本地缓存，不请求后端 */
export function updateTheme(patch: Partial<ThemeSettings>): void {
  merge(patch)
  cacheLocally()
  applyTheme()
}

/** 持久化到当前账号，后端不可用时仍保留本地缓存 */
export async function saveTheme(): Promise<boolean> {
  cacheLocally()
  try {
    const res = await saveThemeApi(JSON.stringify(themeState))
    return res?.code === 0
  } catch {
    return false
  }
}

export async function resetTheme(): Promise<boolean> {
  merge(DEFAULT_SETTINGS)
  cacheLocally()
  applyTheme()
  return saveTheme()
}

/** 更新列表设计配置并立即生效 */
export function updateListSettings(patch: Partial<ListSettings>): void {
  updateTheme({ lists: normalizeLists({ ...themeState.lists, ...patch }) })
}

/** 更新高级筛选配置并立即生效 */
export function updateFilterSettings(patch: Partial<FilterSettings>): void {
  const filters = normalizeFilters({ ...themeState.lists.filters, ...patch })
  updateListSettings({ filters })
}

/** 只恢复列表设计，不影响界面主题 */
export async function resetListSettings(): Promise<boolean> {
  updateListSettings(DEFAULT_LIST_SETTINGS)
  return saveTheme()
}

/** 全局列配置：所有列表共用同一顺序与显隐 */
export function globalColumnConfig(): ListColumnConfig {
  return {
    order: [...themeState.lists.columnOrder],
    hidden: [...themeState.lists.hiddenColumns]
  }
}

/** 全局高级筛选配置：顺序、隐藏项与面板行为 */
export function globalFilterConfig(): FilterSettings {
  const config = themeState.lists.filters
  return {
    ...config,
    order: [...config.order],
    hidden: [...config.hidden]
  }
}

/** 全局模糊查询配置 */
export function globalFuzzyConfig(): FuzzySettings {
  return { ...themeState.lists.fuzzy }
}

/** 更新模糊查询配置并立即生效 */
export function updateFuzzySettings(patch: Partial<FuzzySettings>): void {
  updateListSettings({ fuzzy: normalizeFuzzy({ ...themeState.lists.fuzzy, ...patch }) })
}

/** 应用启动时调用：先读本地缓存立即渲染，再用后端配置覆盖 */
export async function loadTheme(): Promise<void> {
  const cached = parseSettings(localStorage.getItem(storageKey()))
  merge({ ...DEFAULT_SETTINGS, ...(cached || {}) })
  applyTheme()

  if (import.meta.env.VITE_USE_MOCK === 'true') return
  try {
    const res = await getThemeApi()
    const server = parseSettings(res?.data ?? null)
    if (server) {
      merge({ ...DEFAULT_SETTINGS, ...server })
      cacheLocally()
      applyTheme()
    }
  } catch {
    // 接口异常时保留本地缓存
  }
}

if (typeof window !== 'undefined' && window.matchMedia) {
  const media = window.matchMedia('(prefers-color-scheme: dark)')
  media.addEventListener?.('change', () => {
    if (themeState.mode === 'auto') applyTheme()
  })
}
