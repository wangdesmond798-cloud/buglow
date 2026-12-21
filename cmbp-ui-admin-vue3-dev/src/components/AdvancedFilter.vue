<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ArrowDown, ArrowUp } from '@element-plus/icons-vue'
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

/** 首行展示的筛选项数量（与列配置一致），其余收进「展开」 */
const primaryCount = computed(() => Math.max(1, props.settings.columns || 3))

const primaryFilters = computed(() => props.filters.slice(0, primaryCount.value))
const moreFilters = computed(() => props.filters.slice(primaryCount.value))
const hasMore = computed(() => moreFilters.value.length > 0)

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
  <div v-if="settings.enabled" class="pro-filter">
    <div class="pro-filter-row">
      <slot name="leading" />

      <div v-for="filter in primaryFilters" :key="filter.key" class="pro-filter-item">
        <span class="pro-filter-label">{{ filter.label }}</span>

        <el-select
          v-if="filter.widget === 'select' && filter.optionsKey === 'modules'"
          :model-value="valueOf(filter)"
          placeholder="全部"
          clearable
          class="pro-filter-control"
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
          class="pro-filter-control"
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
          range-separator="-"
          start-placeholder="开始"
          end-placeholder="结束"
          class="pro-filter-control pro-filter-date"
          @update:model-value="setValue(filter.key, $event)"
          @change="emit('search')"
        />

        <el-input
          v-else
          :model-value="valueOf(filter)"
          :placeholder="filter.placeholder || '请输入'"
          clearable
          class="pro-filter-control"
          @update:model-value="setValue(filter.key, $event)"
          @keyup.enter="emit('search')"
        />
      </div>

      <div class="pro-filter-actions">
        <el-button type="primary" @click="emit('search')">查询</el-button>
        <el-button @click="reset">重置</el-button>
        <el-button v-if="hasMore" link type="primary" @click="expanded = !expanded">
          {{ expanded ? '收起' : '展开' }}
          <el-icon class="toggle-icon"><ArrowUp v-if="expanded" /><ArrowDown v-else /></el-icon>
        </el-button>
        <slot name="actions" />
      </div>
    </div>

    <el-collapse-transition>
      <div v-show="expanded && hasMore" class="pro-filter-row is-more">
        <div v-for="filter in moreFilters" :key="filter.key" class="pro-filter-item">
          <span class="pro-filter-label">{{ filter.label }}</span>

          <el-select
            v-if="filter.widget === 'select' && filter.optionsKey === 'modules'"
            :model-value="valueOf(filter)"
            placeholder="全部"
            clearable
            class="pro-filter-control"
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
            class="pro-filter-control"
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
            range-separator="-"
            start-placeholder="开始"
            end-placeholder="结束"
            class="pro-filter-control pro-filter-date"
            @update:model-value="setValue(filter.key, $event)"
            @change="emit('search')"
          />

          <el-input
            v-else
            :model-value="valueOf(filter)"
            :placeholder="filter.placeholder || '请输入'"
            clearable
            class="pro-filter-control"
            @update:model-value="setValue(filter.key, $event)"
            @keyup.enter="emit('search')"
          />
        </div>
      </div>
    </el-collapse-transition>
  </div>
</template>

<style scoped>
/* 主流后台筛区：横向 label + 控件，无厚重卡片头 */
.pro-filter {
  margin-bottom: 12px;
  padding: 12px 12px 4px;
  background: color-mix(in srgb, var(--bf-page-bg) 55%, var(--bf-card-bg));
  border: 1px solid var(--bf-border);
  border-radius: var(--bf-radius);
}
.pro-filter-row {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 10px 16px;
  margin-bottom: 8px;
}
.pro-filter-row.is-more {
  padding-top: 4px;
  border-top: 1px dashed var(--bf-border);
}
.pro-filter-item {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
}
.pro-filter-label {
  flex: none;
  font-size: 13px;
  color: var(--bf-muted, #64748b);
  white-space: nowrap;
}
.pro-filter-control {
  width: 180px;
}
.pro-filter-date {
  width: 240px;
}
.pro-filter-actions {
  display: inline-flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  margin-left: auto;
}
.toggle-icon {
  margin-left: 2px;
}
@media (max-width: 900px) {
  .pro-filter-control,
  .pro-filter-date {
    width: min(100%, 220px);
  }
  .pro-filter-actions {
    margin-left: 0;
    width: 100%;
  }
}
</style>
