import { reactive } from 'vue'
import {
  getOrgDefaultTheme as getOrgDefaultThemeApi,
  getTheme as getThemeApi,
  saveOrgDefaultTheme as saveOrgDefaultThemeApi,
  saveTheme as saveThemeApi
} from '../api/auth'
import { defaultGlobalColumnConfig, GLOBAL_COLUMN_KEYS } from '../config/listColumns'
import { defaultGlobalFilterConfig, GLOBAL_FILTER_KEYS } from '../config/listFilters'
import { DEFAULT_FUZZY_SETTINGS, type FuzzySettings } from '../config/fuzzySearch'
import { getToken, userState } from './user'

export type ThemeMode = 'light' | 'dark' | 'auto'
export type SidebarTheme = 'dark' | 'light'
export type UiSize = 'large' | 'default' | 'small'
export type TableSize = 'large' | 'default' | 'small'
export type FontScale = 90 | 100 | 110 | 120
export type ContentWidth = 'fluid' | 'wide' | 'compact'
export type ThemeSaveStatus = 'idle' | 'pending' | 'saving' | 'saved' | 'error'
export type VisualStyle = 'aurora' | 'obsidian' | 'jade' | 'amber' | 'nebula' | 'minimal' | 'spring' | 'fireworks' | 'plum'

export interface ListColumnConfig {
  order: string[]
  hidden: string[]
}

export interface FilterSettings {
  enabled: boolean
  defaultExpanded: boolean
  columns: 1 | 2 | 3 | 4
  order: string[]
  hidden: string[]
}

export interface ListSettings {
  pageSize: number
  size: TableSize
  striped: boolean
  border: boolean
  showIndex: boolean
  columnOrder: string[]
  hiddenColumns: string[]
  filters: FilterSettings
  fuzzy: FuzzySettings
}

/** 登录页 / 侧栏品牌（建议写入组织默认） */
export interface BrandingSettings {
  title: string
  tagline: string
  mark: string
  /** 可选图片地址；有值时优先于文字角标 */
  logoUrl: string
}

export interface ThemeSettings {
  mode: ThemeMode
  primary: string
  primaryCustom: string
  sidebar: SidebarTheme
  size: UiSize
  radius: number
  fontScale: FontScale
  contentWidth: ContentWidth
  /** 全局视觉风格；点击风格卡片后写入 data-style 并影响所有页面 */
  stylePreset: VisualStyle
  /** 视觉风格兼容性迁移版本，不暴露到界面 */
  styleFixVersion?: number
  /** 侧边栏宽度 px */
  sidebarWidth: number
  branding: BrandingSettings
  lists: ListSettings
}

export interface ThemeLookPreset {
  key: string
  label: string
  desc: string
  patch: Partial<ThemeSettings>
}

export interface VisualStylePreset {
  key: VisualStyle
  label: string
  desc: string
  scene: string
  gradient: string
  swatch: string[]
  patch: Partial<ThemeSettings>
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

/**
 * 全局视觉风格预设。
 * 点击后由 applyVisualStyle 一次性套用配色/深浅/圆角/侧栏，并写入 data-style；
 * CSS 中同名字段负责更细的材质、光晕和组件质感，所有页面同步生效。
 */
export const STYLE_PRESETS: VisualStylePreset[] = [
  {
    key: 'aurora',
    label: '极光青蓝',
    desc: '清晨极光 · 清爽科技',
    scene: '明亮工作台',
    gradient: 'linear-gradient(135deg, #67e8f9 0%, #0284c7 52%, #0f172a 100%)',
    swatch: ['#67e8f9', '#0284c7', '#0f172a'],
    patch: {
      stylePreset: 'aurora',
      mode: 'light',
      primary: 'blue',
      primaryCustom: '#0b7285',
      sidebar: 'dark',
      size: 'default',
      radius: 12,
      fontScale: 100,
      contentWidth: 'fluid',
      sidebarWidth: 220
    }
  },
  {
    key: 'obsidian',
    label: '曜石深空',
    desc: '深色指挥舱 · 沉稳克制',
    scene: '夜间监控台',
    gradient: 'linear-gradient(135deg, #38bdf8 0%, #6366f1 48%, #0b1120 100%)',
    swatch: ['#38bdf8', '#6366f1', '#0b1120'],
    patch: {
      stylePreset: 'obsidian',
      mode: 'dark',
      primary: 'purple',
      primaryCustom: '#7c3aed',
      sidebar: 'dark',
      size: 'default',
      radius: 10,
      fontScale: 100,
      contentWidth: 'fluid',
      sidebarWidth: 220
    }
  },
  {
    key: 'jade',
    label: '墨玉青碧',
    desc: '玉石质感 · 雅致高级',
    scene: '专注审阅',
    gradient: 'linear-gradient(135deg, #a7f3d0 0%, #0f766e 55%, #052e2b 100%)',
    swatch: ['#a7f3d0', '#0f766e', '#052e2b'],
    patch: {
      stylePreset: 'jade',
      mode: 'light',
      primary: 'custom',
      primaryCustom: '#0f766e',
      sidebar: 'dark',
      size: 'default',
      radius: 14,
      fontScale: 100,
      contentWidth: 'wide',
      sidebarWidth: 220
    }
  },
  {
    key: 'amber',
    label: '鎏金暮色',
    desc: '暖金灰调 · 商务大气',
    scene: '管理驾驶舱',
    gradient: 'linear-gradient(135deg, #fde68a 0%, #b45309 56%, #292524 100%)',
    swatch: ['#fde68a', '#b45309', '#292524'],
    patch: {
      stylePreset: 'amber',
      mode: 'light',
      primary: 'custom',
      primaryCustom: '#b45309',
      sidebar: 'dark',
      size: 'default',
      radius: 10,
      fontScale: 100,
      contentWidth: 'wide',
      sidebarWidth: 220
    }
  },
  {
    key: 'nebula',
    label: '星河紫夜',
    desc: '紫粉霓虹 · 炫丽未来',
    scene: '炫彩展示',
    gradient: 'linear-gradient(135deg, #f472b6 0%, #7c3aed 48%, #22d3ee 100%)',
    swatch: ['#f472b6', '#7c3aed', '#22d3ee'],
    patch: {
      stylePreset: 'nebula',
      mode: 'dark',
      primary: 'purple',
      primaryCustom: '#7c3aed',
      sidebar: 'dark',
      size: 'default',
      radius: 16,
      fontScale: 100,
      contentWidth: 'fluid',
      sidebarWidth: 230
    }
  },
  {
    key: 'minimal',
    label: '云白极简',
    desc: '纯净留白 · 专注高效',
    scene: '轻量办公',
    gradient: 'linear-gradient(135deg, #f8fafc 0%, #94a3b8 58%, #1e293b 100%)',
    swatch: ['#f8fafc', '#94a3b8', '#1e293b'],
    patch: {
      stylePreset: 'minimal',
      mode: 'light',
      primary: 'blue',
      primaryCustom: '#0b7285',
      sidebar: 'light',
      size: 'default',
      radius: 8,
      fontScale: 100,
      contentWidth: 'wide',
      sidebarWidth: 210
    }
  },
  {
    key: 'spring',
    label: '新春红金',
    desc: '中国红 × 鎏金 · 喜庆大气',
    scene: '春节工作台',
    gradient: 'linear-gradient(135deg, #fb7185 0%, #dc2626 38%, #b91c1c 62%, #fbbf24 100%)',
    swatch: ['#fb7185', '#dc2626', '#fbbf24'],
    patch: {
      stylePreset: 'spring',
      mode: 'light',
      primary: 'custom',
      primaryCustom: '#b91c1c',
      sidebar: 'dark',
      size: 'default',
      radius: 16,
      fontScale: 100,
      contentWidth: 'wide',
      sidebarWidth: 220
    }
  },
  {
    key: 'fireworks',
    label: '烟花夜色',
    desc: '深蓝夜幕 × 烟花霓虹 · 节庆炫丽',
    scene: '节日大屏',
    gradient: 'linear-gradient(135deg, #fbbf24 0%, #f43f5e 38%, #7c3aed 68%, #22d3ee 100%)',
    swatch: ['#fbbf24', '#f43f5e', '#22d3ee'],
    patch: {
      stylePreset: 'fireworks',
      mode: 'dark',
      primary: 'custom',
      primaryCustom: '#be123c',
      sidebar: 'dark',
      size: 'default',
      radius: 16,
      fontScale: 100,
      contentWidth: 'fluid',
      sidebarWidth: 230
    }
  },
  {
    key: 'plum',
    label: '瑞雪梅香',
    desc: '冷雪青白 × 梅红点缀 · 清雅年味',
    scene: '清雅节庆',
    gradient: 'linear-gradient(135deg, #ffffff 0%, #e0f2fe 34%, #f8fafc 46%, #be123c 78%, #7f1d1d 100%)',
    swatch: ['#ffffff', '#e0f2fe', '#be123c'],
    patch: {
      stylePreset: 'plum',
      mode: 'light',
      primary: 'custom',
      primaryCustom: '#be123c',
      sidebar: 'light',
      size: 'default',
      radius: 12,
      fontScale: 100,
      contentWidth: 'wide',
      sidebarWidth: 220
    }
  }
]

export const FONT_SCALE_OPTIONS: { value: FontScale; label: string }[] = [
  { value: 90, label: '较小' },
  { value: 100, label: '默认' },
  { value: 110, label: '较大' },
  { value: 120, label: '最大' }
]

export const CONTENT_WIDTH_OPTIONS: { value: ContentWidth; label: string }[] = [
  { value: 'fluid', label: '流式' },
  { value: 'wide', label: '宽' },
  { value: 'compact', label: '紧凑' }
]

export const SIDEBAR_WIDTH_MIN = 180
export const SIDEBAR_WIDTH_MAX = 280
export const SIDEBAR_WIDTH_DEFAULT = 220

const CONTENT_WIDTH_MAX: Record<ContentWidth, string> = {
  fluid: 'none',
  wide: '1400px',
  compact: '1100px'
}

const AUTO_SAVE_DELAY_MS = 1500

export const DEFAULT_BRANDING: BrandingSettings = {
  title: 'BugFlow',
  tagline: '禅道缺陷同步与 AI 修复闭环',
  mark: 'BF',
  logoUrl: ''
}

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
    defaultExpanded: false,
    columns: 3,
    order: defaultGlobalFilterConfig().order,
    hidden: []
  },
  fuzzy: { ...DEFAULT_FUZZY_SETTINGS }
}

export const DEFAULT_THEME_SETTINGS: ThemeSettings = {
  mode: 'light',
  primary: 'blue',
  primaryCustom: '#0b7285',
  sidebar: 'dark',
  size: 'default',
  radius: 8,
  fontScale: 100,
  contentWidth: 'fluid',
  stylePreset: 'aurora',
  styleFixVersion: 1,
  sidebarWidth: SIDEBAR_WIDTH_DEFAULT,
  branding: { ...DEFAULT_BRANDING },
  lists: DEFAULT_LIST_SETTINGS
}

/** 一键套用的外观预设（不覆盖品牌文案） */
export const THEME_LOOK_PRESETS: ThemeLookPreset[] = [
  {
    key: 'default',
    label: '默认',
    desc: '标准工作台',
    patch: {
      mode: 'light',
      primary: 'blue',
      primaryCustom: '#0b7285',
      sidebar: 'dark',
      size: 'default',
      radius: 8,
      fontScale: 100,
      contentWidth: 'fluid',
      sidebarWidth: SIDEBAR_WIDTH_DEFAULT
    }
  },
  {
    key: 'compact',
    label: '紧凑',
    desc: '更高信息密度',
    patch: {
      mode: 'light',
      primary: 'blue',
      primaryCustom: '#0b7285',
      sidebar: 'dark',
      size: 'small',
      radius: 4,
      fontScale: 90,
      contentWidth: 'wide',
      sidebarWidth: 180
    }
  },
  {
    key: 'contrast',
    label: '高对比',
    desc: '深色 + 更大字号',
    patch: {
      mode: 'dark',
      primary: 'sky',
      primaryCustom: '#0ea5e9',
      sidebar: 'dark',
      size: 'default',
      radius: 6,
      fontScale: 110,
      contentWidth: 'fluid',
      sidebarWidth: 220
    }
  }
]

export const themeState = reactive<ThemeSettings>({
  ...DEFAULT_THEME_SETTINGS,
  lists: normalizeLists(DEFAULT_LIST_SETTINGS)
})

/** 自动保存状态，供界面展示 */
export const themePersist = reactive<{ status: ThemeSaveStatus; tip: string }>({
  status: 'idle',
  tip: ''
})

let autoSaveTimer: ReturnType<typeof setTimeout> | null = null
let suppressAutoSave = false

function storageKey(): string {
  return `bugflow_theme_${userState.user?.username || 'default'}`
}

function isHexColor(value: string): boolean {
  return /^#([0-9a-fA-F]{3}|[0-9a-fA-F]{6})$/.test(value)
}

export function resolvePrimaryColor(settings: ThemeSettings = themeState): string {
  if (settings.primary === 'custom' && isHexColor(settings.primaryCustom)) {
    return settings.primaryCustom
  }
  const preset = PRIMARY_PRESETS.find(item => item.key === settings.primary)
  if (preset) return preset.color
  if (isHexColor(settings.primaryCustom)) return settings.primaryCustom
  return PRIMARY_PRESETS[0].color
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

function rgbToHex(r: number, g: number, b: number): string {
  return `#${((1 << 24) + (r << 16) + (g << 8) + b).toString(16).slice(1)}`
}

function getLightColor(color: string, level: number): string {
  const rgb = hexToRgb(color)
  for (let i = 0; i < 3; i++) {
    rgb[i] = Math.round(255 * level + rgb[i] * (1 - level))
  }
  return rgbToHex(rgb[0], rgb[1], rgb[2])
}

function getDarkColor(color: string, level: number): string {
  const rgb = hexToRgb(color)
  for (let i = 0; i < 3; i++) {
    rgb[i] = Math.round(20.5 * level + rgb[i] * (1 - level))
  }
  return rgbToHex(rgb[0], rgb[1], rgb[2])
}

function mix(color: string, target: [number, number, number], weight: number): string {
  const [r, g, b] = hexToRgb(color)
  const blend = (value: number, to: number) => Math.round(value + (to - value) * weight)
  return `rgb(${blend(r, target[0])}, ${blend(g, target[1])}, ${blend(b, target[2])})`
}

/** 相对亮度 0-1（sRGB） */
function relativeLuminance(hex: string): number {
  const [r, g, b] = hexToRgb(hex).map(channel => {
    const c = channel / 255
    return c <= 0.03928 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4
  })
  return 0.2126 * r + 0.7152 * g + 0.0722 * b
}

/** 主色与白字的对比度；低于 4.5 时建议换色 */
export function primaryContrastOnWhite(hex: string = resolvePrimaryColor()): number {
  if (!isHexColor(hex)) return 21
  const l1 = relativeLuminance(hex)
  const l2 = 1
  const lighter = Math.max(l1, l2)
  const darker = Math.min(l1, l2)
  return (lighter + 0.05) / (darker + 0.05)
}

export function primaryContrastWarning(hex: string = resolvePrimaryColor()): string | null {
  const ratio = primaryContrastOnWhite(hex)
  if (ratio < 3) return `主色对比度偏低（约 ${ratio.toFixed(1)}:1），白字按钮可能看不清，建议换深一些的颜色`
  if (ratio < 4.5) return `主色对比度略低（约 ${ratio.toFixed(1)}:1），建议优先选更深的主色以保证可读性`
  return null
}

function normalizeFontScale(value: unknown): FontScale {
  const allowed: FontScale[] = [90, 100, 110, 120]
  return allowed.includes(value as FontScale) ? (value as FontScale) : DEFAULT_THEME_SETTINGS.fontScale
}

function normalizeVisualStyle(value: unknown): VisualStyle {
  return STYLE_PRESETS.some(item => item.key === value)
    ? value as VisualStyle
    : DEFAULT_THEME_SETTINGS.stylePreset
}

function normalizeContentWidth(value: unknown): ContentWidth {
  const allowed: ContentWidth[] = ['fluid', 'wide', 'compact']
  return allowed.includes(value as ContentWidth) ? (value as ContentWidth) : DEFAULT_THEME_SETTINGS.contentWidth
}

function normalizeSidebarWidth(value: unknown): number {
  const num = typeof value === 'number' ? value : Number(value)
  if (!Number.isFinite(num)) return SIDEBAR_WIDTH_DEFAULT
  return Math.min(SIDEBAR_WIDTH_MAX, Math.max(SIDEBAR_WIDTH_MIN, Math.round(num)))
}

export function normalizeBranding(value: Partial<BrandingSettings> | null | undefined): BrandingSettings {
  const raw = value || {}
  const title = typeof raw.title === 'string' && raw.title.trim() ? raw.title.trim().slice(0, 40) : DEFAULT_BRANDING.title
  const tagline = typeof raw.tagline === 'string' ? raw.tagline.trim().slice(0, 80) : DEFAULT_BRANDING.tagline
  const mark = typeof raw.mark === 'string' && raw.mark.trim() ? raw.mark.trim().slice(0, 4) : DEFAULT_BRANDING.mark
  const logoUrl = typeof raw.logoUrl === 'string' ? raw.logoUrl.trim().slice(0, 500) : ''
  return { title, tagline, mark, logoUrl }
}

function normalizeThemeFields(raw: Partial<ThemeSettings> | null | undefined): Partial<ThemeSettings> {
  if (!raw) return {}
  const next: Partial<ThemeSettings> = { ...raw }
  next.fontScale = normalizeFontScale(raw.fontScale)
  next.contentWidth = normalizeContentWidth(raw.contentWidth)
  if ('stylePreset' in raw) next.stylePreset = normalizeVisualStyle(raw.stylePreset)
  next.sidebarWidth = normalizeSidebarWidth(raw.sidebarWidth)
  if (raw.branding) next.branding = normalizeBranding(raw.branding)
  next.primaryCustom = typeof raw.primaryCustom === 'string' && isHexColor(raw.primaryCustom)
    ? raw.primaryCustom
    : (PRIMARY_PRESETS.find(p => p.key === raw.primary)?.color || DEFAULT_THEME_SETTINGS.primaryCustom)
  if (raw.primary === 'custom' || (typeof raw.primary === 'string' && isHexColor(raw.primary))) {
    if (isHexColor(raw.primary || '')) {
      next.primary = 'custom'
      next.primaryCustom = raw.primary as string
    } else {
      next.primary = 'custom'
    }
  } else if (typeof raw.primary === 'string' && PRIMARY_PRESETS.some(p => p.key === raw.primary)) {
    next.primary = raw.primary
  } else if (raw.primary != null) {
    next.primary = DEFAULT_THEME_SETTINGS.primary
  }
  return next
}

export function applyTheme(): void {
  const root = document.documentElement
  const prefersDark = window.matchMedia?.('(prefers-color-scheme: dark)').matches ?? false
  const dark = themeState.mode === 'dark' || (themeState.mode === 'auto' && prefersDark)
  const color = resolvePrimaryColor()
  const radius = `${themeState.radius}px`
  const width = `${normalizeSidebarWidth(themeState.sidebarWidth)}px`

  root.classList.toggle('dark', dark)
  root.dataset.style = themeState.stylePreset || DEFAULT_THEME_SETTINGS.stylePreset
  root.dataset.sidebar = themeState.sidebar
  root.dataset.contentWidth = themeState.contentWidth
  root.style.setProperty('--bf-primary', color)
  root.style.setProperty('--bf-primary-soft', mix(color, dark ? [15, 23, 42] : [255, 255, 255], 0.85))
  root.style.setProperty('--bf-radius', radius)
  root.style.setProperty('--bf-font-scale', String(themeState.fontScale / 100))
  root.style.setProperty('--bf-content-max', CONTENT_WIDTH_MAX[themeState.contentWidth])
  root.style.setProperty('--bf-sidebar-width', width)

  root.style.setProperty('--el-border-radius-base', radius)
  root.style.setProperty('--el-border-radius-small', radius)
  root.style.setProperty('--el-card-border-radius', radius)

  root.style.setProperty('--el-color-primary', color)
  for (let i = 1; i <= 9; i++) {
    const shade = dark ? getDarkColor(color, i / 10) : getLightColor(color, i / 10)
    root.style.setProperty(`--el-color-primary-light-${i}`, shade)
  }
  root.style.setProperty(
    '--el-color-primary-dark-2',
    dark ? getDarkColor(color, 0.3) : getDarkColor(color, 0.2)
  )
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

/** 修正早期「瑞雪梅香」预设误带深色侧栏的问题，仅迁移一次，不覆盖用户后续手动设置 */
function migrateStyleSettings(raw: Partial<ThemeSettings> | null): Partial<ThemeSettings> | null {
  if (!raw || raw.stylePreset !== 'plum' || raw.styleFixVersion === 1) return raw
  return { ...raw, sidebar: 'light', styleFixVersion: 1 }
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
  const normalized = normalizeThemeFields(patch)
  const { branding, lists, ...rest } = normalized
  Object.assign(themeState, rest)
  if (branding) themeState.branding = normalizeBranding({ ...themeState.branding, ...branding })
  else if (!themeState.branding) themeState.branding = { ...DEFAULT_BRANDING }
  if (lists) themeState.lists = normalizeLists(lists)
  else themeState.lists = normalizeLists(themeState.lists ?? DEFAULT_LIST_SETTINGS)
  themeState.fontScale = normalizeFontScale(themeState.fontScale)
  themeState.contentWidth = normalizeContentWidth(themeState.contentWidth)
  themeState.sidebarWidth = normalizeSidebarWidth(themeState.sidebarWidth)
  if (!themeState.primaryCustom || !isHexColor(themeState.primaryCustom)) {
    themeState.primaryCustom = resolvePrimaryColor(themeState)
  }
}

function cacheLocally(): void {
  localStorage.setItem(storageKey(), JSON.stringify(themeState))
}

function scheduleAutoSave(): void {
  if (suppressAutoSave) return
  if (!userState.user?.username && import.meta.env.VITE_USE_MOCK !== 'true') {
    themePersist.status = 'pending'
    themePersist.tip = '已暂存本机，登录后会自动同步账号'
    return
  }
  themePersist.status = 'pending'
  themePersist.tip = '将自动保存到账号…'
  if (autoSaveTimer) clearTimeout(autoSaveTimer)
  autoSaveTimer = setTimeout(() => {
    void saveThemeQuiet()
  }, AUTO_SAVE_DELAY_MS)
}

async function saveThemeQuiet(): Promise<boolean> {
  cacheLocally()
  themePersist.status = 'saving'
  themePersist.tip = '正在保存…'
  try {
    const res = await saveThemeApi(JSON.stringify(themeState))
    const ok = res?.code === 0
    themePersist.status = ok ? 'saved' : 'error'
    themePersist.tip = ok ? '已自动保存到账号' : '本地已保存，服务端暂不可用'
    return ok
  } catch {
    themePersist.status = 'error'
    themePersist.tip = '本地已保存，服务端暂不可用'
    return false
  }
}

/** 立即生效并写入本地缓存；默认防抖自动落库 */
export function updateTheme(patch: Partial<ThemeSettings>, options?: { autoSave?: boolean }): void {
  merge(patch)
  cacheLocally()
  applyTheme()
  if (options?.autoSave === false) return
  scheduleAutoSave()
}

export function setPrimaryPreset(key: string): void {
  const preset = PRIMARY_PRESETS.find(item => item.key === key)
  if (!preset) return
  updateTheme({ primary: key, primaryCustom: preset.color })
}

export function setPrimaryCustom(hex: string): void {
  if (!isHexColor(hex)) return
  updateTheme({ primary: 'custom', primaryCustom: hex })
}

/** 点击视觉风格卡片：一次性套用配色、深浅、圆角与侧栏配置，全局立即生效 */
export function applyVisualStyle(key: VisualStyle): void {
  const preset = STYLE_PRESETS.find(item => item.key === key)
  if (!preset) return
  updateTheme(preset.patch)
}

/** 一键套用外观预设（保留品牌与列表列配置） */
export function applyThemeLookPreset(key: string): void {
  const preset = THEME_LOOK_PRESETS.find(item => item.key === key)
  if (!preset) return
  const listSize: TableSize = key === 'compact' ? 'small' : 'default'
  updateTheme({
    ...preset.patch,
    lists: normalizeLists({
      ...themeState.lists,
      size: listSize,
      pageSize: key === 'compact' ? Math.max(themeState.lists.pageSize, 20) : themeState.lists.pageSize
    })
  })
}

export function updateBranding(patch: Partial<BrandingSettings>): void {
  updateTheme({ branding: normalizeBranding({ ...themeState.branding, ...patch }) })
}

/** 顶栏一键切换浅色/深色（auto 时按当前实际效果切到另一侧） */
export function toggleLightDark(): void {
  const prefersDark = window.matchMedia?.('(prefers-color-scheme: dark)').matches ?? false
  const currentlyDark = themeState.mode === 'dark' || (themeState.mode === 'auto' && prefersDark)
  updateTheme({ mode: currentlyDark ? 'light' : 'dark' })
}

export async function saveTheme(): Promise<boolean> {
  if (autoSaveTimer) {
    clearTimeout(autoSaveTimer)
    autoSaveTimer = null
  }
  return saveThemeQuiet()
}

/** 管理员：把当前主题存为组织默认 */
export async function saveAsOrgDefault(): Promise<boolean> {
  cacheLocally()
  try {
    const res = await saveOrgDefaultThemeApi(JSON.stringify(themeState))
    return res?.code === 0
  } catch {
    return false
  }
}

export async function resetTheme(): Promise<boolean> {
  suppressAutoSave = true
  merge({ ...DEFAULT_THEME_SETTINGS, lists: DEFAULT_LIST_SETTINGS })
  cacheLocally()
  applyTheme()
  suppressAutoSave = false
  return saveTheme()
}

export function updateListSettings(patch: Partial<ListSettings>): void {
  updateTheme({ lists: normalizeLists({ ...themeState.lists, ...patch }) })
}

export function updateFilterSettings(patch: Partial<FilterSettings>): void {
  const filters = normalizeFilters({ ...themeState.lists.filters, ...patch })
  updateListSettings({ filters })
}

export async function resetListSettings(): Promise<boolean> {
  updateListSettings(DEFAULT_LIST_SETTINGS)
  return saveTheme()
}

export function globalColumnConfig(): ListColumnConfig {
  return {
    order: [...themeState.lists.columnOrder],
    hidden: [...themeState.lists.hiddenColumns]
  }
}

export function globalFilterConfig(): FilterSettings {
  const config = themeState.lists.filters
  return {
    ...config,
    order: [...config.order],
    hidden: [...config.hidden]
  }
}

export function globalFuzzyConfig(): FuzzySettings {
  return { ...themeState.lists.fuzzy }
}

export function updateFuzzySettings(patch: Partial<FuzzySettings>): void {
  updateListSettings({ fuzzy: normalizeFuzzy({ ...themeState.lists.fuzzy, ...patch }) })
}

/** 应用启动：本地缓存即时渲染，再按 组织默认 ← 个人 覆盖 */
export async function loadTheme(): Promise<void> {
  suppressAutoSave = true
  const cached = migrateStyleSettings(parseSettings(localStorage.getItem(storageKey())))
  merge({ ...DEFAULT_THEME_SETTINGS, ...(cached || {}) })
  applyTheme()

  let orgDefault: Partial<ThemeSettings> | null = null
  try {
    const orgRes = await getOrgDefaultThemeApi()
    orgDefault = migrateStyleSettings(parseSettings(orgRes?.data ?? null))
  } catch {
    orgDefault = null
  }

  try {
    const loggedIn = Boolean(getToken()) || import.meta.env.VITE_USE_MOCK === 'true'
    let personal: Partial<ThemeSettings> | null = null

    if (loggedIn && import.meta.env.VITE_USE_MOCK !== 'true') {
      const res = await getThemeApi()
      personal = migrateStyleSettings(parseSettings(res?.data ?? null))
    } else if (import.meta.env.VITE_USE_MOCK === 'true') {
      const res = await getThemeApi()
      personal = migrateStyleSettings(parseSettings(res?.data ?? null))
    }

    if (personal) {
      merge({ ...DEFAULT_THEME_SETTINGS, ...(orgDefault || {}), ...personal })
      cacheLocally()
      applyTheme()
    } else if (orgDefault && !cached) {
      // 无个人配置时用组织默认（登录页 / 新用户）
      merge({ ...DEFAULT_THEME_SETTINGS, ...orgDefault })
      applyTheme()
    } else if (orgDefault && !personal && loggedIn) {
      // 已登录但个人 theme 为空：继承组织默认并写入本地
      merge({ ...DEFAULT_THEME_SETTINGS, ...orgDefault })
      cacheLocally()
      applyTheme()
    }
  } catch {
    if (orgDefault && !cached) {
      merge({ ...DEFAULT_THEME_SETTINGS, ...orgDefault })
      applyTheme()
    }
  } finally {
    suppressAutoSave = false
    themePersist.status = 'idle'
    themePersist.tip = ''
  }
}

if (typeof window !== 'undefined' && window.matchMedia) {
  const media = window.matchMedia('(prefers-color-scheme: dark)')
  media.addEventListener?.('change', () => {
    if (themeState.mode === 'auto') applyTheme()
  })
}
