<template>
  <div class="list-design-page" :class="{ embedded }">
    <el-card shadow="never" class="design-card">
      <template v-if="!embedded" #header>
        <div class="card-header">
          <div>
            <h2>列表设计</h2>
            <p>全局配置所有列表的表格样式与列布局，设置按当前账号保存。</p>
          </div>
          <el-tag type="info" effect="plain">全局生效</el-tag>
        </div>
      </template>

      <div class="design-layout">
        <div class="settings-col">
          <el-alert
            class="global-tip"
            type="info"
            :closable="false"
            show-icon
            title="这里的修改会同时应用到缺陷清单、任务中心等所有列表，不需要逐个列表设置。"
          />

          <section class="option-block">
            <h3>表格样式</h3>
            <div class="field-row">
              <span>每页条数</span>
              <el-select :model-value="settings.pageSize" style="width: 120px" @update:model-value="setPageSize">
                <el-option v-for="size in pageSizeOptions" :key="size" :label="`${size} 条`" :value="size" />
              </el-select>
            </div>
            <div class="field-row">
              <span>表格尺寸</span>
              <el-radio-group :model-value="settings.size" @update:model-value="setSize">
                <el-radio-button value="large">宽松</el-radio-button>
                <el-radio-button value="default">默认</el-radio-button>
                <el-radio-button value="small">紧凑</el-radio-button>
              </el-radio-group>
            </div>
            <div class="switch-row">
              <span>斑马纹</span>
              <el-switch :model-value="settings.striped" @update:model-value="setStriped" />
            </div>
            <div class="switch-row">
              <span>表格边框</span>
              <el-switch :model-value="settings.border" @update:model-value="setBorder" />
            </div>
            <div class="switch-row">
              <span>显示序号列</span>
              <el-switch :model-value="settings.showIndex" @update:model-value="setShowIndex" />
            </div>
          </section>

          <section class="option-block">
            <h3>模糊查询 <span class="hint">所有列表页顶部共用的关键字搜索框</span></h3>
            <div class="switch-row">
              <span>显示模糊查询框</span>
              <el-switch :model-value="fuzzySettings.enabled" @update:model-value="setFuzzy('enabled', $event)" />
            </div>
            <div class="switch-row">
              <span>输入即时查询</span>
              <el-switch
                :model-value="fuzzySettings.instant"
                :disabled="!fuzzySettings.enabled"
                @update:model-value="setFuzzy('instant', $event)"
              />
            </div>
            <div class="field-row">
              <span>占位提示</span>
              <el-input
                :model-value="fuzzySettings.placeholder"
                :disabled="!fuzzySettings.enabled"
                style="width: 200px"
                @update:model-value="setFuzzy('placeholder', $event)"
              />
            </div>
          </section>

          <section class="option-block">
            <h3>高级筛选 <span class="hint">全局配置筛选条件；各列表只显示自己支持的字段</span></h3>
            <div class="switch-row">
              <span>启用高级筛选</span>
              <el-switch :model-value="filterSettings.enabled" @update:model-value="setFilter('enabled', $event)" />
            </div>
            <div class="switch-row">
              <span>默认展开筛选面板</span>
              <el-switch
                :model-value="filterSettings.defaultExpanded"
                :disabled="!filterSettings.enabled"
                @update:model-value="setFilter('defaultExpanded', $event)"
              />
            </div>
            <div class="field-row">
              <span>筛选条件每行数量</span>
              <el-select
                :model-value="filterSettings.columns"
                :disabled="!filterSettings.enabled"
                style="width: 120px"
                @update:model-value="setFilter('columns', $event)"
              >
                <el-option v-for="n in [1, 2, 3, 4]" :key="n" :label="`${n} 列`" :value="n" />
              </el-select>
            </div>
            <div class="column-list filter-list" :class="{ disabled: !filterSettings.enabled }">
              <div v-for="filter in allFilters" :key="filter.key" class="column-row">
                <el-checkbox
                  :model-value="isFilterVisible(filter.key)"
                  :disabled="!filterSettings.enabled"
                  @update:model-value="onFilterCheckbox(filter.key, $event)"
                >
                  {{ filter.label }}
                </el-checkbox>
                <span class="filter-scope">{{ filter.lists.map(k => LIST_LABELS[k]).join(' / ') }}</span>
                <div class="move-buttons">
                  <el-button
                    link
                    :disabled="!filterSettings.enabled || isFilterFirst(filter.key)"
                    @click="moveFilter(filter.key, -1)"
                  >↑</el-button>
                  <el-button
                    link
                    :disabled="!filterSettings.enabled || isFilterLast(filter.key)"
                    @click="moveFilter(filter.key, 1)"
                  >↓</el-button>
                </div>
              </div>
            </div>
          </section>

          <section class="option-block">
            <h3>列布局 <span class="hint">勾选显示，用箭头调整顺序；各列表只显示自己拥有的列</span></h3>
            <div class="column-list">
              <div v-for="column in allColumns" :key="column.key" class="column-row">
                <el-checkbox
                  :model-value="isVisible(column.key)"
                  :disabled="column.locked"
                  @update:model-value="onCheckboxChange(column.key, $event)"
                >
                  {{ column.label }}
                </el-checkbox>
                <span v-if="column.locked" class="lock-tip">固定</span>
                <div class="move-buttons">
                  <el-button link :disabled="isFirst(column.key)" @click="moveColumn(column.key, -1)">↑</el-button>
                  <el-button link :disabled="isLast(column.key)" @click="moveColumn(column.key, 1)">↓</el-button>
                </div>
              </div>
            </div>
          </section>

          <div class="theme-actions">
            <el-button type="primary" :loading="saving" @click="handleSave">保存设置</el-button>
            <el-button :disabled="saving" @click="handleReset">恢复默认</el-button>
            <span class="save-tip">{{ tip }}</span>
          </div>
        </div>

        <div class="preview-col">
          <h3>实时预览</h3>
          <div v-for="key in previewLists" :key="key" class="preview-block">
            <h4>{{ LIST_LABELS[key] }}</h4>
            <AdvancedFilter
              v-model="previewFilterValues"
              :filters="filtersFor(key)"
              :settings="filterSettings"
              :modules="previewModules"
              @search="() => {}"
              @reset="() => {}"
            >
              <template #leading>
                <FuzzySearch
                  v-model="previewKeyword"
                  :settings="fuzzySettings"
                  embedded
                  @search="() => {}"
                />
              </template>
            </AdvancedFilter>
            <el-table
              :data="previewRows"
              :stripe="settings.striped"
              :border="settings.border"
              :size="settings.size"
              style="width: 100%"
            >
              <el-table-column v-if="settings.showIndex" type="index" label="#" width="60" />
              <template v-for="column in columnsFor(key)" :key="column.key">
                <el-table-column
                  v-if="column.key === 'severity' || column.key === 'fixStatus' || column.key === 'status'"
                  :label="column.label"
                  :width="column.width"
                >
                  <template #default="{ row }">
                    <el-tag size="small" effect="plain">{{ cellText(row, column.key) }}</el-tag>
                  </template>
                </el-table-column>
                <el-table-column
                  v-else-if="column.key === 'actions'"
                  :label="column.label"
                  :width="column.width"
                  fixed="right"
                >
                  <template #default>
                    <el-button link type="primary" size="small">操作</el-button>
                  </template>
                </el-table-column>
                <el-table-column
                  v-else
                  :prop="column.key"
                  :label="column.label"
                  :width="column.width"
                  :min-width="column.minWidth"
                  :fixed="column.fixed"
                />
              </template>
            </el-table>
          </div>
          <p class="preview-note">预览使用真实列表配置；保存后刷新列表页即按新布局显示。</p>
        </div>
      </div>
    </el-card>
  </div>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import { ElMessage } from 'element-plus'
import {
  GLOBAL_COLUMNS,
  LIST_COLUMNS,
  LIST_LABELS,
  type ColumnMeta,
  type ListKey
} from '../../config/listColumns'
import { GLOBAL_FILTERS, type FilterMeta } from '../../config/listFilters'
import AdvancedFilter from '../../components/AdvancedFilter.vue'
import FuzzySearch from '../../components/FuzzySearch.vue'
import {
  globalColumnConfig,
  globalFilterConfig,
  globalFuzzyConfig,
  resetListSettings,
  saveTheme,
  themeState,
  updateFilterSettings,
  updateFuzzySettings,
  updateListSettings,
  type TableSize
} from '../../store/theme'

withDefaults(defineProps<{ embedded?: boolean }>(), { embedded: false })

const pageSizeOptions = [10, 20, 50, 100]
const previewLists: ListKey[] = ['bugs', 'requirements', 'tasks']
const saving = ref(false)
const tip = ref('修改后点击「保存设置」写入账号')

const settings = computed(() => themeState.lists)
const allColumns = computed<ColumnMeta[]>(() => GLOBAL_COLUMNS)
const config = computed(() => globalColumnConfig())
const filterSettings = computed(() => globalFilterConfig())
const fuzzySettings = computed(() => globalFuzzyConfig())
const allFilters = computed<FilterMeta[]>(() => GLOBAL_FILTERS)
const filterConfig = computed(() => globalFilterConfig())
const previewFilterValues = ref<Record<string, unknown>>({})
const previewKeyword = ref('')
const previewModules = [
  { id: 1, code: 'ORDER', name: '订单服务', enabled: 1 },
  { id: 2, code: 'PAY', name: '支付服务', enabled: 1 }
]

const previewRows = [
  {
    id: 'BUG-101', title: '登录页样式异常', bugId: 101, moduleName: '用户中心', severity: '严重',
    sourceStatus: '激活', fixStatus: 'FIXING', status: 'FIXING', assignee: '张三',
    repo: 'bugflow-web', workBranch: 'fix/bug-101', createdAt: '2026-12-18 09:30',
    changedDate: '2026-12-18 10:22'
  },
  {
    id: 'BUG-102', title: '菜单授权不生效', bugId: 102, moduleName: '权限中心', severity: '一般',
    sourceStatus: '已关闭', fixStatus: 'FIXED', status: 'FIXED', assignee: '李四',
    repo: 'bugflow-server', workBranch: 'fix/bug-102', createdAt: '2026-12-17 15:40',
    changedDate: '2026-12-17 16:05'
  }
]

function markDirty() {
  tip.value = '未保存的更改'
}

function setPageSize(value: number) {
  updateListSettings({ pageSize: value })
  markDirty()
}

function setSize(value: TableSize) {
  updateListSettings({ size: value })
  markDirty()
}

function setStriped(value: boolean) {
  updateListSettings({ striped: value })
  markDirty()
}

function setBorder(value: boolean) {
  updateListSettings({ border: value })
  markDirty()
}

function setShowIndex(value: boolean) {
  updateListSettings({ showIndex: value })
  markDirty()
}

function setFilter<K extends keyof typeof filterSettings.value>(key: K, value: (typeof filterSettings.value)[K]) {
  updateFilterSettings({ [key]: value })
  markDirty()
}

function setFuzzy<K extends keyof typeof fuzzySettings.value>(key: K, value: (typeof fuzzySettings.value)[K]) {
  updateFuzzySettings({ [key]: value })
  markDirty()
}

function filtersFor(key: ListKey): FilterMeta[] {
  const byKey = new Map(GLOBAL_FILTERS.map(filter => [filter.key, filter]))
  return filterConfig.value.order
    .map(filterKey => byKey.get(filterKey))
    .filter((filter): filter is FilterMeta => Boolean(filter))
    .filter(filter => filter.lists.includes(key))
    .filter(filter => !filterConfig.value.hidden.includes(filter.key))
}

function isFilterVisible(filterKey: string): boolean {
  return !filterConfig.value.hidden.includes(filterKey)
}

function isFilterFirst(filterKey: string): boolean {
  return filterConfig.value.order.indexOf(filterKey) <= 0
}

function isFilterLast(filterKey: string): boolean {
  return filterConfig.value.order.indexOf(filterKey) >= filterConfig.value.order.length - 1
}

function onFilterCheckbox(filterKey: string, value: boolean) {
  const hidden = new Set(filterConfig.value.hidden)
  if (value) hidden.delete(filterKey)
  else hidden.add(filterKey)
  updateFilterSettings({ hidden: [...hidden] })
  markDirty()
}

function moveFilter(filterKey: string, delta: number) {
  const order = [...filterConfig.value.order]
  const from = order.indexOf(filterKey)
  const to = from + delta
  if (from < 0 || to < 0 || to >= order.length) return
  ;[order[from], order[to]] = [order[to], order[from]]
  updateFilterSettings({ order })
  markDirty()
}

function columnsFor(key: ListKey): ColumnMeta[] {
  const current = globalColumnConfig()
  const byKey = new Map(LIST_COLUMNS[key].map(column => [column.key, column]))
  return current.order
    .map(columnKey => byKey.get(columnKey))
    .filter((column): column is ColumnMeta => Boolean(column))
    .filter(column => column.locked || !current.hidden.includes(column.key))
}

function isVisible(columnKey: string): boolean {
  return !config.value.hidden.includes(columnKey)
}

function isLocked(columnKey: string): boolean {
  return Boolean(allColumns.value.find(column => column.key === columnKey)?.locked)
}

function isFirst(columnKey: string): boolean {
  return config.value.order.indexOf(columnKey) <= 0
}

function isLast(columnKey: string): boolean {
  return config.value.order.indexOf(columnKey) >= config.value.order.length - 1
}

function updateColumnConfig(order: string[], hidden: string[]) {
  updateListSettings({ columnOrder: order, hiddenColumns: hidden })
}

function onCheckboxChange(columnKey: string, value: boolean) {
  if (isLocked(columnKey)) return
  const hidden = new Set(config.value.hidden)
  if (value) hidden.delete(columnKey)
  else hidden.add(columnKey)
  updateColumnConfig([...config.value.order], [...hidden])
  markDirty()
}

function moveColumn(columnKey: string, delta: number) {
  const order = [...config.value.order]
  const from = order.indexOf(columnKey)
  const to = from + delta
  if (from < 0 || to < 0 || to >= order.length) return
  ;[order[from], order[to]] = [order[to], order[from]]
  updateColumnConfig(order, [...config.value.hidden])
  markDirty()
}

function cellText(row: Record<string, unknown>, key: string): string {
  const value = row[key]
  return value == null ? '-' : String(value)
}

async function handleSave() {
  saving.value = true
  const ok = await saveTheme()
  saving.value = false
  tip.value = ok ? '已保存到当前账号' : '本地已保存，服务端暂不可用'
  if (ok) ElMessage.success('列表设计已保存')
  else ElMessage.warning('服务端保存失败，设置已暂存在本机')
}

async function handleReset() {
  saving.value = true
  const ok = await resetListSettings()
  saving.value = false
  tip.value = ok ? '已恢复默认设置' : '本地已恢复默认，服务端暂不可用'
  ElMessage.success('列表设计已恢复默认')
}
</script>

<style scoped>
.list-design-page.embedded .design-card {
  border: none;
  box-shadow: none;
  background: transparent;
}
.list-design-page.embedded .design-card :deep(.el-card__body) {
  padding: 0;
}
.design-card {
  border: 1px solid var(--bf-border);
  border-radius: calc(var(--bf-radius) + 4px);
  box-shadow: var(--bf-shadow, 0 8px 24px rgba(15, 23, 42, 0.04));
  background: var(--bf-card-bg);
}
.design-card :deep(.el-card__header) {
  padding: 18px 20px;
  border-bottom: 1px solid var(--bf-border);
}
.card-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}
.card-header h2 {
  margin: 0 0 4px;
  font-size: 20px;
  font-weight: 700;
  color: var(--bf-text);
}
.card-header p {
  margin: 0;
  font-size: 13px;
  color: var(--bf-muted, #94a3b8);
}
.global-tip {
  margin-bottom: 18px;
}
.design-layout {
  display: grid;
  grid-template-columns: minmax(320px, 400px) minmax(420px, 1fr);
  gap: 28px;
}
.option-block {
  margin-top: 18px;
}
.option-block h3 {
  margin: 0 0 12px;
  font-size: 14px;
  color: var(--bf-text);
}
.hint {
  font-size: 12px;
  font-weight: 400;
  color: #94a3b8;
}
.field-row,
.switch-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 9px 0;
  font-size: 13px;
  color: var(--bf-text);
}
.column-list {
  border: 1px solid var(--bf-border);
  border-radius: var(--bf-radius);
  overflow: hidden;
}
.filter-list.disabled {
  opacity: 0.5;
}
.column-row {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 8px 12px;
  border-top: 1px solid var(--bf-border);
  font-size: 13px;
}
.column-row:first-child {
  border-top: none;
}
.column-row :deep(.el-checkbox) {
  margin-right: auto;
}
.lock-tip {
  font-size: 11px;
  color: #94a3b8;
}
.filter-scope {
  margin-left: auto;
  margin-right: 8px;
  font-size: 11px;
  color: #94a3b8;
}
.move-buttons {
  display: flex;
  gap: 2px;
}
.theme-actions {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px;
  border-top: 1px solid var(--bf-border);
  padding-top: 18px;
  margin-top: 22px;
}
.save-tip {
  font-size: 12px;
  color: #94a3b8;
}
.preview-col h3 {
  margin: 0 0 12px;
  font-size: 14px;
  color: var(--bf-text);
}
.preview-block {
  margin-bottom: 20px;
}
.preview-block h4 {
  margin: 0 0 8px;
  font-size: 13px;
  color: var(--bf-text);
}
.preview-note {
  margin: 12px 0 0;
  font-size: 12px;
  color: #94a3b8;
}
@media (max-width: 1000px) {
  .design-layout {
    grid-template-columns: 1fr;
  }
}
</style>
