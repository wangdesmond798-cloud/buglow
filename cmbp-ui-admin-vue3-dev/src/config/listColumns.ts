export type ListKey = 'bugs' | 'requirements' | 'tasks'

export interface ColumnMeta {
  key: string
  label: string
  width?: number
  minWidth?: number
  fixed?: boolean
  /** 操作列始终显示，不允许隐藏 */
  locked?: boolean
}

export const LIST_LABELS: Record<ListKey, string> = {
  bugs: '缺陷清单',
  requirements: '需求清单',
  tasks: '任务中心'
}

export const LIST_COLUMNS: Record<ListKey, ColumnMeta[]> = {
  bugs: [
    { key: 'id', label: '编号', width: 90 },
    { key: 'title', label: '标题', minWidth: 280 },
    { key: 'moduleName', label: '项目模块', width: 130 },
    { key: 'severity', label: '严重程度', width: 110 },
    { key: 'sourceStatus', label: '禅道状态', width: 110 },
    { key: 'fixStatus', label: '解决/确认', width: 220 },
    { key: 'assignee', label: '责任人', width: 110 },
    { key: 'changedDate', label: '更新时间', width: 160 },
    { key: 'actions', label: '操作', width: 340, fixed: true, locked: true }
  ],
  requirements: [
    { key: 'id', label: '编号', width: 90 },
    { key: 'title', label: '需求标题', minWidth: 280 },
    { key: 'moduleName', label: '项目模块', width: 130 },
    { key: 'sourceStatus', label: '禅道状态', width: 120 },
    { key: 'status', label: '需求状态', width: 120 },
    { key: 'priority', label: '优先级', width: 90 },
    { key: 'assignee', label: '负责人', width: 110 },
    { key: 'changedDate', label: '更新时间', width: 160 },
    { key: 'actions', label: '操作', width: 140, fixed: true, locked: true }
  ],
  tasks: [
    { key: 'id', label: '任务', width: 90 },
    { key: 'title', label: '缺陷标题', minWidth: 280 },
    { key: 'bugId', label: '缺陷', width: 90 },
    { key: 'status', label: '状态', width: 120 },
    { key: 'assignee', label: '执行人', width: 140 },
    { key: 'repo', label: '仓库', minWidth: 160 },
    { key: 'workBranch', label: '工作分支', minWidth: 200 },
    { key: 'createdAt', label: '创建时间', width: 160 },
    { key: 'actions', label: '操作', width: 160, fixed: true, locked: true }
  ]
}

/** 全局列清单：一次配置，所有列表按各自拥有的列套用 */
export const GLOBAL_COLUMNS: ColumnMeta[] = [
  { key: 'id', label: '编号 / 任务', width: 90 },
  { key: 'title', label: '标题', minWidth: 280 },
  { key: 'bugId', label: '缺陷编号', width: 90 },
  { key: 'moduleName', label: '项目模块', width: 130 },
  { key: 'severity', label: '严重程度', width: 110 },
  { key: 'sourceStatus', label: '禅道状态', width: 110 },
  { key: 'fixStatus', label: '解决/确认 · 本地修复', width: 220 },
  { key: 'status', label: '需求 / 任务状态', width: 130 },
  { key: 'priority', label: '优先级', width: 90 },
  { key: 'assignee', label: '责任人 / 执行人', width: 120 },
  { key: 'repo', label: '仓库', minWidth: 160 },
  { key: 'workBranch', label: '工作分支', minWidth: 200 },
  { key: 'createdAt', label: '创建时间', width: 160 },
  { key: 'changedDate', label: '更新时间', width: 160 },
  { key: 'actions', label: '操作', width: 340, fixed: true, locked: true }
]

export const GLOBAL_COLUMN_KEYS = GLOBAL_COLUMNS.map(column => column.key)

export function defaultGlobalColumnConfig(): { order: string[]; hidden: string[] } {
  return {
    order: [...GLOBAL_COLUMN_KEYS],
    hidden: []
  }
}
