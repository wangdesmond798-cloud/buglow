/** 全局模糊查询配置：所有列表页共用一个关键字搜索框 */
export interface FuzzySettings {
  /** 是否显示模糊查询框 */
  enabled: boolean
  /** 搜索框占位提示 */
  placeholder: string
  /** 输入后是否自动查询（关闭则需点搜索按钮/回车） */
  instant: boolean
}

export const DEFAULT_FUZZY_SETTINGS: FuzzySettings = {
  enabled: true,
  placeholder: '输入关键字模糊查询',
  instant: false
}

/** 对单条记录的指定字段做模糊匹配；未指定字段时匹配全部字符串字段 */
export function fuzzyMatch(item: Record<string, unknown>, keyword: string, fields?: string[]): boolean {
  const kw = keyword.trim().toLowerCase()
  if (!kw) return true
  const keys = fields && fields.length ? fields : Object.keys(item)
  return keys.some(key => {
    const value = item[key]
    if (value == null) return false
    if (Array.isArray(value)) return value.some(v => String(v).toLowerCase().includes(kw))
    return String(value).toLowerCase().includes(kw)
  })
}

/** 过滤普通列表 */
export function fuzzyFilter<T extends Record<string, unknown>>(
  rows: T[],
  keyword: string,
  fields?: string[]
): T[] {
  if (!keyword.trim()) return rows
  return rows.filter(row => fuzzyMatch(row as Record<string, unknown>, keyword, fields))
}

/**
 * 过滤树形列表：命中的节点连同其祖先一起保留，保证树结构完整。
 * 子节点命中时父节点自动保留；父节点命中时保留其整棵子树。
 */
export function fuzzyFilterTree<T extends Record<string, unknown>>(
  rows: T[],
  keyword: string,
  fields: string[],
  childrenKey = 'children'
): T[] {
  const kw = keyword.trim().toLowerCase()
  if (!kw) return rows

  const mark = (nodes: T[], parentMatched: boolean): { node: T; keep: boolean }[] => {
    return nodes.map(node => {
      const selfMatched = fuzzyMatch(node as Record<string, unknown>, kw, fields)
      const children = (node[childrenKey] as T[]) || []
      const markedChildren = children.length ? mark(children, selfMatched || parentMatched) : []
      const childKeep = markedChildren.some(c => c.keep)
      const keep = selfMatched || parentMatched || childKeep
      const result: Record<string, unknown> = { ...node }
      if (children.length) result[childrenKey] = markedChildren.filter(c => c.keep).map(c => c.node)
      return { node: result as T, keep }
    })
  }

  return mark(rows, false).filter(item => item.keep).map(item => item.node)
}
