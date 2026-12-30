<template>
  <div v-if="steps.length || active" class="task-steps">
    <div ref="box" class="steps-box">
      <div v-for="(s, i) in steps" :key="i" class="step">
        <span class="step-time">{{ clock(s.at) }}</span>
        <span class="step-text">{{ s.text }}</span>
      </div>
      <div v-if="active" class="step step-live">
        <el-icon class="is-loading"><Loading /></el-icon>
        <span>{{ state === 'QUEUED' ? '排队中，等待工作副本空闲…' : '执行中…' }}</span>
      </div>
    </div>
  </div>
  <div v-else-if="showEmpty" class="steps-empty">没有执行步骤记录</div>
</template>

<script setup lang="ts">
import { computed, nextTick, onUnmounted, ref, watch } from 'vue'
import { Loading } from '@element-plus/icons-vue'
import { getTaskProgress } from '../api/bugflow'
import type { TaskProgress } from '../types'

const props = defineProps<{ taskId: number; showEmpty?: boolean }>()
const emit = defineEmits<{ loaded: [count: number]; done: [] }>()

const steps = ref<TaskProgress['steps']>([])
const state = ref<TaskProgress['state']>('DONE')
const box = ref<HTMLElement | null>(null)
const active = computed(() => state.value !== 'DONE')
let timer: ReturnType<typeof setTimeout> | null = null
let seq = 0

function clock(at: number) {
  return new Date(at).toTimeString().slice(0, 8)
}

function stop() {
  if (timer) clearTimeout(timer)
  timer = null
}

async function load(mySeq: number) {
  try {
    const p = (await getTaskProgress(props.taskId)).data
    if (mySeq !== seq || !p) return
    const wasActive = active.value
    const el = box.value
    const follow = !el || el.scrollHeight - el.scrollTop - el.clientHeight < 40
    state.value = p.state
    steps.value = p.steps || []
    emit('loaded', steps.value.length)
    if (follow) {
      await nextTick()
      if (box.value) box.value.scrollTop = box.value.scrollHeight
    }
    if (wasActive && !active.value) emit('done')
  } catch {
    // 保留已有步骤
  }
  if (mySeq === seq && active.value) timer = setTimeout(() => load(mySeq), 2000)
}

watch(() => props.taskId, () => {
  stop()
  steps.value = []
  state.value = 'DONE'
  void load(++seq)
}, { immediate: true })

onUnmounted(() => {
  seq++
  stop()
})
</script>

<style scoped>
.steps-box {
  max-height: 260px;
  overflow-y: auto;
  padding: 8px 12px;
  border: 1px solid var(--bf-border, #e2e8f0);
  border-radius: var(--bf-radius, 8px);
  font-size: 13px;
  line-height: 1.7;
}
.step { display: flex; gap: 10px; align-items: baseline; }
.step-time { flex: none; color: var(--bf-muted, #64748b); font-variant-numeric: tabular-nums; font-size: 12px; }
.step-text { min-width: 0; overflow-wrap: anywhere; color: var(--bf-text, #0f172a); }
.step-live { align-items: center; color: var(--bf-primary, #409eff); }
.steps-empty { font-size: 13px; color: var(--bf-muted, #64748b); }
</style>
