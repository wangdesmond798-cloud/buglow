<template>
  <div v-if="rows.length" class="running-tasks">
    <div v-for="p in rows" :key="p.taskId" class="running-item">
      <div class="running-head">
        <el-tag size="small" :type="p.state === 'RUNNING' ? 'primary' : 'info'">
          {{ p.state === 'RUNNING' ? '执行中' : '排队中' }}
        </el-tag>
        <span class="running-title">
          {{ p.rework ? '继续修复' : '修复' }} #{{ p.sourceBugId ?? p.bugId }} {{ p.bugTitle }}
        </span>
        <span class="running-meta">
          {{ p.state === 'RUNNING' ? `已用时 ${elapsedText(p, now)}` : `前面还有 ${p.ahead || 0} 个任务` }}
        </span>
        <el-button link type="primary" @click="openChat(p.taskId)">查看 AI 对话</el-button>
      </div>
      <div v-if="p.latestStep" class="running-latest">最新进度：{{ p.latestStep }}</div>
    </div>
    <AiChatDrawer ref="chatDrawerRef" />
  </div>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import AiChatDrawer from './AiChatDrawer.vue'
import { elapsedText } from '../hooks/useTaskProgress'
import type { TaskProgress } from '../types'

const props = defineProps<{ items: TaskProgress[]; now: number }>()
const rows = computed(() => props.items.filter(p => p.bugId))
const chatDrawerRef = ref<InstanceType<typeof AiChatDrawer> | null>(null)

function openChat(taskId: number) {
  chatDrawerRef.value?.open(taskId)
}
</script>

<style scoped>
.running-tasks { display: grid; gap: 8px; margin-bottom: 12px; }
.running-item {
  padding: 10px 12px;
  border-radius: var(--bf-radius, 8px);
  border: 1px solid color-mix(in srgb, var(--bf-primary, #409eff) 30%, var(--bf-border, #e2e8f0));
  background: color-mix(in srgb, var(--bf-primary, #409eff) 6%, transparent);
}
.running-head { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; font-size: 14px; }
.running-title { flex: 1; min-width: 160px; color: var(--bf-text, #0f172a); overflow-wrap: anywhere; }
.running-meta, .running-latest { font-size: 13px; color: var(--bf-muted, #64748b); }
.running-latest { margin-top: 4px; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
</style>
