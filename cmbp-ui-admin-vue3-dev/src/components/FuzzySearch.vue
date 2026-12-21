<script setup lang="ts">
import { Search } from '@element-plus/icons-vue'
import type { FuzzySettings } from '../config/fuzzySearch'

const props = defineProps<{
  settings: FuzzySettings
  loading?: boolean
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
  <div v-if="settings.enabled" class="fuzzy-search">
    <el-input
      :model-value="model"
      :placeholder="settings.placeholder"
      :prefix-icon="Search"
      clearable
      @update:model-value="onInput"
      @keyup.enter="emit('search', model)"
      @clear="emit('search', '')"
    />
    <el-button type="primary" :loading="loading" @click="emit('search', model)">搜索</el-button>
  </div>
</template>

<style scoped>
.fuzzy-search {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 14px;
}
.fuzzy-search :deep(.el-input) {
  max-width: 320px;
}
@media (max-width: 900px) {
  .fuzzy-search :deep(.el-input) {
    max-width: none;
  }
}
</style>
