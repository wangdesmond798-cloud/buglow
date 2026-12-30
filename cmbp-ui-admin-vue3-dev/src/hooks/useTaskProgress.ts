import { computed, onActivated, onDeactivated, onMounted, onUnmounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { getActiveProgress } from '../api/bugflow'
import type { TaskProgress } from '../types'

/** 多个页面共用一份进度，避免重复轮询和重复提示 */
const all = ref<TaskProgress[]>([])
const now = ref(Date.now())
const listeners = new Set<() => void>()
let timer: ReturnType<typeof setTimeout> | null = null
let inflight: Promise<void> | null = null
let signature = ''

const live = computed(() => all.value.filter(p => p.state !== 'DONE'))

async function fetchOnce() {
  try {
    const next = (await getActiveProgress()).data || []
    const before = new Map(all.value.map(p => [p.taskId, p.state]))
    for (const p of next) {
      const prev = before.get(p.taskId)
      if (p.state === 'DONE' && prev && prev !== 'DONE') {
        const text = `缺陷 #${p.sourceBugId ?? p.bugId}：${p.message || '执行结束'}`
        if (p.succeeded) ElMessage.success(text)
        else ElMessage.warning({ message: text, duration: 6000 })
      }
    }
    all.value = next
    now.value = Date.now()
    const sig = live.value.map(p => `${p.taskId}:${p.state}`).join(',')
    if (sig !== signature) {
      signature = sig
      listeners.forEach(fn => fn())
    }
  } catch {
    // 轮询失败不打扰用户，下一轮再试
  }
}

function poll() {
  if (!inflight) inflight = fetchOnce().finally(() => { inflight = null })
  return inflight
}

function schedule() {
  if (timer) clearTimeout(timer)
  timer = null
  if (!listeners.size) return
  timer = setTimeout(async () => {
    if (!document.hidden) await poll()
    schedule()
  }, live.value.length ? 2500 : 15000)
}

/** 提交后台任务后立即刷新，并确保能收到完成提示 */
export async function trackTask(taskId: number) {
  if (inflight) await inflight
  if (!all.value.some(p => p.taskId === taskId)) {
    all.value = [...all.value, { taskId, state: 'QUEUED', steps: [] }]
  }
  await poll()
  schedule()
}

/** 页面可见期间跟踪后台任务；任务开始或结束时调用 onChange */
export function useTaskProgress(onChange: () => void) {
  const start = () => {
    if (listeners.has(onChange)) return
    listeners.add(onChange)
    void poll().then(schedule)
  }
  const stop = () => {
    listeners.delete(onChange)
    if (!listeners.size && timer) {
      clearTimeout(timer)
      timer = null
    }
  }
  onMounted(start)
  onActivated(start)
  onDeactivated(stop)
  onUnmounted(stop)
  return { live, now }
}

export function elapsedText(p: TaskProgress, current: number) {
  if (!p.startedAt) return ''
  const s = Math.max(0, Math.floor(((p.finishedAt || current) - p.startedAt) / 1000))
  return s < 60 ? `${s} 秒` : `${Math.floor(s / 60)} 分 ${s % 60} 秒`
}
