<script setup lang="ts">
import { ref, watch } from 'vue'
import { ArrowDown, ArrowUp, Filter } from '@element-plus/icons-vue'
import type { FilterMeta } from '../config/listFilters'
import type { FilterSettings } from '../store/theme'
import type { ProjectModule } from '../types'

const props = defineProps<{
  filters: FilterMeta[]
  settings: FilterSettings
  modules?: ProjectModule[]
}>()

const emit = defineEmits<{
  (event: 'search'): void
  (event: 'reset'): void
}>()

const model = defineModel<Record<string, unknown>>({ default: () => ({}) })
const expanded = ref(props.settings.defaultExpanded)

watch(
  () => props.settings.defaultExpanded,
  value => {
    expanded.value = value
  }
)

function valueOf(filter: FilterMeta): unknown {
  const value = model.value[filter.key]
  if (value == null) return filter.widget === 'dateRange' ? [] : ''
  return value
}

function setValue(key: string, value: unknown): void {
  model.value = { ...model.value, [key]: value }
}

function reset(): void {
  const next: Record<string, unknown> = { ...model.value }
  props.filters.forEach(filter => {
    next[filter.key] = filter.widget === 'dateRange' ? [] : ''
  })
  model.value = next
  emit('reset')
}
</script>

<template>
  <div v-if="settings.enabled" class="advanced-filter">
    <div class="filter-header">
      <span class="filter-title">
        <el-icon><Filter /></el-icon>
        高级筛选
      </span>
      <el-button link type="primary" @click="expanded = !expanded">
        {{ expanded ? '收起' : '展开' }}
        <el-icon class="toggle-icon"><ArrowUp v-if="expanded" /><ArrowDown v-else /></el-icon>
      </el-button>
    </div>

    <el-collapse-transition>
      <div v-show="expanded" class="filter-body">
        <div
          class="filter-grid"
          :style="{ gridTemplateColumns: `repeat(${settings.columns}, minmax(180px, 1fr))` }"
        >
          <div v-for="filter in filters" :key="filter.key" class="filter-item">
            <label class="filter-label">{{ filter.label }}</label>

            <el-select
              v-if="filter.widget === 'select' && filter.optionsKey === 'modules'"
              :model-value="valueOf(filter)"
              placeholder="全部模块"
              clearable
              @update:model-value="setValue(filter.key, $event)"
              @change="emit('search')"
            >
              <el-option v-for="m in modules || []" :key="m.id" :label="m.name" :value="m.id" />
            </el-select>

            <el-select
              v-else-if="filter.widget === 'select'"
              :model-value="valueOf(filter)"
              :placeholder="`全部${filter.label}`"
              clearable
              @update:model-value="setValue(filter.key, $event)"
              @change="emit('search')"
            >
              <el-option
                v-for="option in filter.options || []"
                :key="String(option.value)"
                :label="option.label"
                :value="option.value"
              />
            </el-select>

            <el-date-picker
              v-else-if="filter.widget === 'dateRange'"
              :model-value="valueOf(filter)"
              type="daterange"
              value-format="YYYY-MM-DD"
              range-separator="至"
              start-placeholder="开始日期"
              end-placeholder="结束日期"
              @update:model-value="setValue(filter.key, $event)"
              @change="emit('search')"
            />

            <el-input
              v-else
              :model-value="valueOf(filter)"
              :placeholder="filter.placeholder || '请输入'"
              clearable
              @update:model-value="setValue(filter.key, $event)"
              @keyup.enter="emit('search')"
            />
          </div>
        </div>

        <div class="filter-actions">
          <el-button type="primary" @click="emit('search')">查询</el-button>
          <el-button @click="reset">重置</el-button>
          <slot name="actions" />
        </div>
      </div>
    </el-collapse-transition>
  </div>
</template>

<style scoped>
.advanced-filter {
  border: 1px solid var(--bf-border);
  border-radius: var(--bf-radius);
  margin-bottom: 14px;
  overflow: hidden;
}
.filter-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 8px 14px;
  background: var(--bf-primary-soft, rgba(11, 114, 133, 0.06));
}
.filter-title {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: 13px;
  font-weight: 600;
  color: var(--bf-text);
}
.toggle-icon {
  margin-left: 2px;
}
.filter-body {
  padding: 14px;
  border-top: 1px solid var(--bf-border);
}
.filter-grid {
  display: grid;
  gap: 10px 16px;
}
.filter-item {
  display: flex;
  flex-direction: column;
  gap: 5px;
  min-width: 0;
}
.filter-label {
  font-size: 12px;
  color: #94a3b8;
}
.filter-actions {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-top: 14px;
}
@media (max-width: 900px) {
  .filter-grid {
    grid-template-columns: 1fr !important;
  }
}
</style>
