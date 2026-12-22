<script setup lang="ts">
import { Search } from '@element-plus/icons-vue'
import type { FuzzySettings } from '../config/fuzzySearch'

const props = defineProps<{
  settings: FuzzySettings
  loading?: boolean
  /** 嵌入筛选行时不自带外边距与独立搜索按钮 */
  embedded?: boolean
}>()

const emit = defineEmits<{
  (event: 'search', keyword: string): void
  (event: 'update:keyword', keyword: string): void
}>()

const model = defineModel<string>({ default: '' })

function onInput(value: string): void {
  model.value = value
  emit('update:keyword', value)
  if (props.settings.instant) emit('search', value)
}
</script>

<template>
  <div v-if="settings.enabled" class="fuzzy-search" :class="{ embedded }">
    <span v-if="embedded" class="fuzzy-label">关键词</span>
    <el-input
      :model-value="model"
      :placeholder="settings.placeholder"
      :prefix-icon="Search"
      clearable
      class="fuzzy-input"
      @update:model-value="onInput"
      @keyup.enter="emit('search', model)"
      @clear="emit('search', '')"
    />
    <el-button v-if="!embedded" type="primary" :loading="loading" @click="emit('search', model)">
      搜索
    </el-button>
  </div>
</template>

<style scoped>
.fuzzy-search {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 12px;
}
.fuzzy-search.embedded {
  margin-bottom: 0;
}
.fuzzy-label {
  flex: none;
  font-size: 13px;
  color: var(--bf-muted, #64748b);
  white-space: nowrap;
}
.fuzzy-input {
  width: 220px;
}
.fuzzy-search:not(.embedded) .fuzzy-input {
  width: 280px;
  max-width: 100%;
}
@media (max-width: 900px) {
  .fuzzy-input,
  .fuzzy-search:not(.embedded) .fuzzy-input {
    width: min(100%, 280px);
  }
}
</style>
