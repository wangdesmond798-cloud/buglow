<template>
  <div class="tags-view" :class="{ 'is-dark': isDark }">
    <el-dropdown trigger="click" @command="onCommand">
      <span class="tags-view-op" title="页签操作">
        <el-icon><Grid /></el-icon>
        <span>页签</span>
        <el-icon><ArrowDown /></el-icon>
      </span>
      <template #dropdown>
        <el-dropdown-menu>
          <el-dropdown-item command="closeOthers" :disabled="!canCloseOthers">关闭其他页签</el-dropdown-item>
          <el-dropdown-item command="closeAll" divided>关闭全部页签</el-dropdown-item>
        </el-dropdown-menu>
      </template>
    </el-dropdown>

    <div ref="scrollerRef" class="tags-view-scroll" @wheel.prevent="onWheel">
      <div
        v-for="tab in tabs"
        :key="tab.fullPath"
        class="tags-view-item"
        :class="{ active: tab.fullPath === active }"
        :title="tab.title"
        @click="emit('select', tab.fullPath)"
      >
        <span class="tags-view-dot" />
        <span class="tags-view-label">{{ tab.title }}</span>
        <el-icon
          class="tags-view-close"
          title="关闭页签"
          @click.stop="emit('close', tab.fullPath)"
        ><Close /></el-icon>
      </div>
    </div>

    <div class="tags-view-count">{{ tabs.length }} 个页签</div>
  </div>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import { ArrowDown, Close, Grid } from '@element-plus/icons-vue'
import { themeState } from '../store/theme'

interface TagTab {
  fullPath: string
  title: string
  name: string | null
}

const props = defineProps<{
  tabs: TagTab[]
  active: string
}>()

const emit = defineEmits<{
  (e: 'select', fullPath: string): void
  (e: 'close', fullPath: string): void
  (e: 'closeOthers', fullPath: string): void
  (e: 'closeAll'): void
}>()

const canCloseOthers = computed(() => props.tabs.length > 1)
function onCommand(command: string) {
  if (command === 'closeOthers') emit('closeOthers', props.active)
  else if (command === 'closeAll') emit('closeAll')
}

const scrollerRef = ref<HTMLElement | null>(null)
const isDark = computed(() => {
  if (themeState.mode === 'dark') return true
  if (themeState.mode === 'light') return false
  return window.matchMedia?.('(prefers-color-scheme: dark)').matches ?? false
})

function onWheel(e: WheelEvent) {
  const el = scrollerRef.value
  if (!el) return
  el.scrollLeft += Math.abs(e.deltaY) > Math.abs(e.deltaX) ? e.deltaY : e.deltaX
}
</script>

<style scoped>
.tags-view {
  height: 38px;
  flex-shrink: 0;
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 0 12px;
  background: color-mix(in srgb, var(--bf-card-bg) 92%, transparent);
  border-bottom: 1px solid var(--bf-border);
  color: var(--bf-text);
  box-sizing: border-box;
}

.tags-view-op {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  height: 26px;
  padding: 0 9px;
  border: 1px solid var(--bf-border);
  border-radius: calc(var(--bf-radius) - 2px);
  font-size: 12px;
  cursor: pointer;
  color: var(--bf-muted);
  white-space: nowrap;
  flex-shrink: 0;
  transition: all 0.16s ease;
}
.tags-view-op:hover {
  color: var(--bf-primary);
  border-color: var(--bf-primary);
  background: var(--bf-primary-soft);
}

.tags-view-scroll {
  flex: 1;
  min-width: 0;
  display: flex;
  align-items: center;
  gap: 6px;
  overflow-x: auto;
  overflow-y: hidden;
  scrollbar-width: none;
}
.tags-view-scroll::-webkit-scrollbar { display: none; }

.tags-view-item {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 27px;
  padding: 0 8px 0 10px;
  border: 1px solid var(--bf-border);
  border-radius: calc(var(--bf-radius) - 2px);
  background: color-mix(in srgb, var(--bf-card-bg) 86%, transparent);
  color: var(--bf-muted);
  font-size: 12px;
  cursor: pointer;
  white-space: nowrap;
  flex-shrink: 0;
  transition: all 0.16s ease;
}
.tags-view-item:hover {
  color: var(--bf-text);
  border-color: color-mix(in srgb, var(--bf-primary) 45%, var(--bf-border));
}
.tags-view-item.active {
  color: var(--bf-primary);
  border-color: color-mix(in srgb, var(--bf-primary) 60%, transparent);
  background: var(--bf-primary-soft);
  font-weight: 600;
}

.tags-view-dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: currentColor;
  opacity: 0.55;
}
.tags-view-item.active .tags-view-dot { opacity: 1; }

.tags-view-label {
  max-width: 180px;
  overflow: hidden;
  text-overflow: ellipsis;
}

.tags-view-close {
  font-size: 12px;
  border-radius: 50%;
  padding: 2px;
  opacity: 0.6;
}
.tags-view-close:hover {
  opacity: 1;
  background: color-mix(in srgb, var(--bf-primary) 18%, transparent);
}

.tags-view-count {
  font-size: 11px;
  color: var(--bf-muted);
  opacity: 0.75;
  white-space: nowrap;
  flex-shrink: 0;
}

.tags-view.is-dark .tags-view-item {
  background: color-mix(in srgb, var(--bf-header-bg) 80%, transparent);
}
</style>
