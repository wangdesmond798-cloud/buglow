import { computed } from 'vue'
import { LIST_COLUMNS, type ColumnMeta, type ListKey } from '../config/listColumns'
import { GLOBAL_FILTERS, type FilterMeta } from '../config/listFilters'
import { globalColumnConfig, globalFilterConfig, globalFuzzyConfig, themeState } from '../store/theme'

/** 列表页共用：读取全局列表样式，并按各列表自身拥有的列筛选 */
export function useListDesign(key: ListKey) {
  const settings = computed(() => themeState.lists)

  const columns = computed<ColumnMeta[]>(() => {
    const config = globalColumnConfig()
    const byKey = new Map(LIST_COLUMNS[key].map(column => [column.key, column]))
    return config.order
      .map(columnKey => byKey.get(columnKey))
      .filter((column): column is ColumnMeta => Boolean(column))
      .filter(column => column.locked || !config.hidden.includes(column.key))
  })

  /** 按全局顺序与显隐配置返回该列表可用的高级筛选项 */
  const filters = computed<FilterMeta[]>(() => {
    const config = globalFilterConfig()
    const byKey = new Map(GLOBAL_FILTERS.map(filter => [filter.key, filter]))
    return config.order
      .map(filterKey => byKey.get(filterKey))
      .filter((filter): filter is FilterMeta => Boolean(filter))
      .filter(filter => filter.lists.includes(key))
      .filter(filter => !config.hidden.includes(filter.key))
  })

  const filterSettings = computed(() => globalFilterConfig())
  const fuzzySettings = computed(() => globalFuzzyConfig())

  return { settings, columns, filters, filterSettings, fuzzySettings }
}
