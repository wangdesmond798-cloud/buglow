import type { ListKey } from './listColumns'

export type FilterWidget = 'text' | 'select' | 'dateRange'

export interface FilterOption {
  label: string
  value: string | number
}

export interface FilterMeta {
  /** 查询对象中的字段名 */
  key: string
  label: string
  widget: FilterWidget
  placeholder?: string
  /** 静态下拉选项；动态选项通过 optionsKey 提供 */
  options?: FilterOption[]
  /** 动态选项来源：modules */
  optionsKey?: 'modules'
  /** 该条件适用于哪些列表 */
  lists: ListKey[]
}

export const FIX_STATUS_OPTIONS: FilterOption[] = [
  { value: 'PENDING', label: '待处理' },
  { value: 'ASSIGNED', label: '已分派' },
  { value: 'FIXING', label: '修复中' },
  { value: 'RESOLVED', label: '已解决（本地）' },
  { value: 'LOCAL_FIXED', label: '本地已修复' },
  { value: 'REVIEWING', label: '本地已修复' },
  { value: 'AI_RESOLVED', label: '本地 AI 已解决' },
  { value: 'FIXED', label: '已修复（复核通过）' },
  { value: 'FAILED', label: '失败' },
  { value: 'IGNORED', label: '已忽略' },
  { value: 'UNRESOLVED', label: '未解决（合计）' }
]

export const SEVERITY_OPTIONS: FilterOption[] = [
  { value: '致命', label: '致命' },
  { value: '严重', label: '严重' },
  { value: '一般', label: '一般' },
  { value: '轻微', label: '轻微' }
]

export const SOURCE_STATUS_OPTIONS: FilterOption[] = [
  { value: 'active', label: '激活' },
  { value: 'confirmed', label: '已确认' },
  { value: 'resolved', label: '已解决' },
  { value: 'closed', label: '已关闭' },
  { value: 'delay', label: '过期Bug' },
  { value: 'reopened', label: '重新打开' }
]

/** 禅道解决维度（与统计卡「已解决/未解决」联动） */
export const RESOLVE_STATUS_OPTIONS: FilterOption[] = [
  { value: 'SOLVED', label: '已解决' },
  { value: 'UNSOLVED', label: '未解决' }
]

/** 禅道确认维度（与统计卡「已确认/未确认」联动） */
export const CONFIRM_STATUS_OPTIONS: FilterOption[] = [
  { value: 'CONFIRMED', label: '已确认' },
  { value: 'UNCONFIRMED', label: '未确认' }
]

export const PRIORITY_OPTIONS: FilterOption[] = [
  { value: '高', label: '高' },
  { value: '中', label: '中' },
  { value: '低', label: '低' }
]

export const REQUIREMENT_STATUS_OPTIONS: FilterOption[] = [
  { value: 'DRAFT', label: '草稿' },
  { value: 'REVIEWING', label: '评审中' },
  { value: 'DEVELOPING', label: '开发中' },
  { value: 'TESTING', label: '测试中' },
  { value: 'DONE', label: '已完成' }
]

export const TASK_STATUS_OPTIONS: FilterOption[] = [
  { value: 'CREATED', label: '已创建' },
  { value: 'ASSIGNED', label: '已分派' },
  { value: 'FIXING', label: '修复中' },
  { value: 'LOCAL_FIXED', label: '本地已修复' },
  { value: 'REVIEWING', label: '本地已修复' },
  { value: 'FIXED', label: '已修复' },
  { value: 'FAILED', label: '失败' },
  { value: 'PENDING', label: '待处理' },
  { value: 'SUPERSEDED', label: '已替代' },
  { value: 'CANCELLED', label: '已取消' }
]

/** 全局高级筛选项：一次配置，各列表按自己支持的字段套用 */
export const GLOBAL_FILTERS: FilterMeta[] = [
  { key: 'moduleId', label: '项目模块', widget: 'select', optionsKey: 'modules', lists: ['bugs', 'requirements'] },
  { key: 'fixStatus', label: '修复状态', widget: 'select', options: FIX_STATUS_OPTIONS, lists: ['bugs'] },
  { key: 'severity', label: '严重程度', widget: 'select', options: SEVERITY_OPTIONS, lists: ['bugs'] },
  { key: 'sourceStatus', label: '禅道原始状态', widget: 'select', options: SOURCE_STATUS_OPTIONS, lists: ['bugs'] },
  { key: 'resolveStatus', label: '解决状态', widget: 'select', options: RESOLVE_STATUS_OPTIONS, lists: ['bugs'] },
  { key: 'confirmStatus', label: '确认状态', widget: 'select', options: CONFIRM_STATUS_OPTIONS, lists: ['bugs'] },
  { key: 'priority', label: '优先级', widget: 'select', options: PRIORITY_OPTIONS, lists: ['bugs', 'requirements'] },
  { key: 'requirementStatus', label: '需求状态', widget: 'select', options: REQUIREMENT_STATUS_OPTIONS, lists: ['requirements'] },
  { key: 'status', label: '任务状态', widget: 'select', options: TASK_STATUS_OPTIONS, lists: ['tasks'] },
  { key: 'assignee', label: '责任人 / 执行人', widget: 'text', placeholder: '输入姓名', lists: ['bugs', 'requirements', 'tasks'] },
  { key: 'repo', label: '代码仓库', widget: 'text', placeholder: 'team/service', lists: ['tasks'] },
  {
    key: 'changedDateRange',
    label: '变更时间',
    widget: 'dateRange',
    lists: ['bugs', 'requirements']
  },
  {
    key: 'createdDateRange',
    label: '任务创建时间',
    widget: 'dateRange',
    lists: ['tasks']
  }
]

export const GLOBAL_FILTER_KEYS = GLOBAL_FILTERS.map(filter => filter.key)

export function defaultGlobalFilterConfig(): { order: string[]; hidden: string[] } {
  return {
    order: [...GLOBAL_FILTER_KEYS],
    hidden: []
  }
}

/** 把日期区间字段转成后端查询参数（xxxDateRange -> xxxDateFrom / xxxDateTo） */
export function buildFilterParams(values: Record<string, unknown>): Record<string, unknown> {
  const params: Record<string, unknown> = {}
  Object.keys(values).forEach(key => {
    const value = values[key]
    if (key === 'requirementStatus') {
      if (value !== '' && value != null) params.status = value
    } else if (key.endsWith('DateRange')) {
      const base = key.slice(0, -'Range'.length)
      const range = Array.isArray(value) ? value : []
      params[`${base}From`] = range[0] || ''
      params[`${base}To`] = range[1] || ''
    } else if (value !== '' && value != null) {
      params[key] = value
    }
  })
  return params
}
