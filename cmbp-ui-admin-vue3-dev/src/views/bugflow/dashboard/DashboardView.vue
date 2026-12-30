<template>
  <div class="dashboard">
    <div class="dash-head">
      <div>
        <h2>工作台概览</h2>
        <p class="sub">同步缺陷 → 发起修复 → 复核结果。任务只统计当前账号。</p>
      </div>
      <div class="dash-actions">
        <el-button @click="router.push('/guide')">使用说明</el-button>
        <el-button :loading="loading" @click="load()">刷新</el-button>
        <el-button type="primary" @click="router.push('/projects')">去修复缺陷</el-button>
      </div>
    </div>

    <el-alert v-if="failed.length" type="error" :closable="false" show-icon :title="`${failed.join('、')}加载失败，请点击刷新重试`" />

    <RunningTasks :items="liveTasks" :now="now" />

    <div class="metric-grid">
      <button v-for="m in metrics" :key="m.label" type="button" class="metric" :class="m.tone" @click="router.push(m.to)">
        <span class="metric-num">{{ m.value ?? '-' }}</span>
        <span class="metric-label">{{ m.label }}</span>
        <span class="metric-hint">{{ m.hint }}</span>
      </button>
    </div>

    <div class="panel-grid">
      <section class="page-card panel">
        <div class="panel-head">
          <h3>我的任务</h3>
          <el-radio-group v-model="taskTab" size="small">
            <el-radio-button value="review">待复核 {{ reviewTasks.length }}</el-radio-button>
            <el-radio-button value="retry">待继续 {{ retryTasks.length }}</el-radio-button>
            <el-radio-button value="recent">最近</el-radio-button>
          </el-radio-group>
          <el-button link type="primary" class="push" @click="router.push('/tasks')">任务中心</el-button>
        </div>
        <button v-for="t in shownTasks" :key="t.id" type="button" class="row" @click="detailRef?.open(t.id)">
          <el-tag size="small" :type="taskStatusType(t.status)">{{ t.runState === 'QUEUED' ? '排队中' : taskStatusLabel(t.status) }}</el-tag>
          <span class="row-title">#{{ t.sourceBugId ?? t.bugId }} {{ t.bugTitle || `任务 #${t.id}` }}</span>
          <span class="row-meta">{{ roundLabel(t) }} {{ formatDateTime(t.createdAt) }}</span>
        </button>
        <el-empty v-if="!loading && !shownTasks.length" :image-size="56" :description="emptyText" />
      </section>

      <section class="page-card panel">
        <div class="panel-head">
          <h3>我的项目</h3>
          <el-button link type="primary" class="push" @click="router.push('/projects')">全部项目</el-button>
        </div>
        <button v-for="p in topProjects" :key="p.id" type="button" class="row" @click="openProject(p)">
          <span class="row-title strong">{{ p.name }}</span>
          <span class="row-meta">待修复 <b class="warn">{{ p.openCount }}</b> / 共 {{ p.bugCount }}</span>
        </button>
        <el-empty v-if="!loading && !projects.length" :image-size="56" description="当前账号还没有可见的项目" />
      </section>

      <section class="page-card panel">
        <div class="panel-head">
          <h3>最近的批量修复</h3>
        </div>
        <div v-for="b in batches.slice(0, 5)" :key="b.id" class="row">
          <el-tag size="small" :type="batchStatus[b.status]?.type || 'info'" effect="plain">{{ batchStatus[b.status]?.label || b.status }}</el-tag>
          <span class="row-title">{{ b.name }}</span>
          <span class="row-meta">成功 {{ b.succeeded }} · 失败 {{ b.failed }} · 跳过 {{ b.skipped }} · 共 {{ b.total }}</span>
        </div>
        <el-empty v-if="!loading && !batches.length" :image-size="56" description="还没有批量修复记录" />
      </section>

      <section class="page-card panel">
        <div class="panel-head">
          <h3>执行环境</h3>
          <el-button v-if="canOpenMenu('/system/ai-provider')" link type="primary" class="push" @click="router.push('/system/ai-provider')">管理 AI</el-button>
        </div>
        <div v-if="workspace" class="row">
          <span class="row-key">本机目录</span>
          <span class="row-title wrap">{{ workspace.localPath || '使用各项目配置的本地工作副本' }}</span>
          <span v-if="workspace.machineName" class="row-meta">{{ workspace.machineName }}</span>
        </div>
        <div v-for="p in providers" :key="p.id" class="row">
          <span class="row-title">{{ p.name }}</span>
          <span class="row-meta">{{ p.code }}</span>
          <el-tag size="small" :type="p.enabled === 1 ? 'success' : 'info'">{{ p.enabled === 1 ? '已启用' : '已停用' }}</el-tag>
        </div>
        <el-empty v-if="!loading && !providers.length" :image-size="56" description="暂无 AI Provider 配置" />
      </section>
    </div>

    <TaskDetailDrawer ref="detailRef" />
  </div>
</template>

<script setup lang="ts">
import { computed, onActivated, onMounted, ref } from 'vue'
import { useRouter, type RouteLocationRaw } from 'vue-router'
import { getAiProviders, getBugStats, getLocalWorkspace, getProjectCards, getTasks, listBatchFix } from '../../../api/bugflow'
import RunningTasks from '../../../components/RunningTasks.vue'
import TaskDetailDrawer from '../../../components/TaskDetailDrawer.vue'
import { useTaskProgress } from '../../../hooks/useTaskProgress'
import { canOpenMenu } from '../../../store/menu'
import type { AiProvider, BugStats, FixBatch, FixTask, LocalWorkspaceVO, ProjectCard, R } from '../../../types'
import { formatDateTime } from '../../../utils'
import { isBugDone, isReviewable, isReworkable, roundLabel, taskStatusLabel, taskStatusType } from '../../../utils/task'

const router = useRouter()
const detailRef = ref<InstanceType<typeof TaskDetailDrawer> | null>(null)
const loading = ref(false)
const failed = ref<string[]>([])
const stats = ref<BugStats | null>(null)
const tasks = ref<FixTask[] | null>(null)
const projects = ref<ProjectCard[]>([])
const batches = ref<FixBatch[]>([])
const providers = ref<AiProvider[]>([])
const workspace = ref<LocalWorkspaceVO | null>(null)
const taskTab = ref<'review' | 'retry' | 'recent'>('review')

const batchStatus: Record<string, { label: string; type: 'primary' | 'success' | 'info' | 'warning' }> = {
  RUNNING: { label: '执行中', type: 'primary' },
  COMPLETED: { label: '已完成', type: 'success' },
  CANCELLED: { label: '已取消', type: 'info' },
  INTERRUPTED: { label: '已中断', type: 'warning' }
}

const recent = computed(() => [...(tasks.value || [])].sort((a, b) => b.id - a.id))
const reviewTasks = computed(() => recent.value.filter(t => isReviewable(t.status)))
const retryTasks = computed(() => recent.value.filter(t => isReworkable(t.status) && !isReviewable(t.status) && !isBugDone(t.bugFixStatus)))
const shownTasks = computed(() => ({ review: reviewTasks.value, retry: retryTasks.value, recent: recent.value })[taskTab.value].slice(0, 6))
const emptyText = computed(() => ({ review: '没有待复核的任务', retry: '没有需要继续修复的任务', recent: '还没有修复任务' })[taskTab.value])
const topProjects = computed(() => [...projects.value].sort((a, b) => b.openCount - a.openCount).slice(0, 6))

/** 任务列表一次只能筛一个状态；混合了多种状态时打开完整列表 */
function tasksLink(list: FixTask[]): RouteLocationRaw {
  const kinds = new Set(list.map(t => t.status))
  return kinds.size === 1 ? { path: '/tasks', query: { status: [...kinds][0] } } : '/tasks'
}

const metrics = computed(() => {
  const count = (n: number) => tasks.value ? n : null
  const running = recent.value.filter(t => t.runState || t.status === 'FIXING')
  const fixed = recent.value.filter(t => t.status === 'FIXED')
  return [
    { label: '未解决缺陷', value: stats.value?.unresolved, hint: `禅道状态，共 ${stats.value?.total ?? '-'} 条`, tone: '', to: { path: '/bugs', query: { resolveStatus: 'UNSOLVED' } } },
    { label: '执行中', value: count(running.length), hint: '含排队中的任务', tone: '', to: tasksLink(running) },
    { label: '待复核', value: count(reviewTasks.value.length), hint: '本地已修复，等待确认', tone: 'warn', to: tasksLink(reviewTasks.value) },
    { label: '待继续', value: count(retryTasks.value.length), hint: '失败或被退回的任务', tone: 'bad', to: tasksLink(retryTasks.value) },
    { label: '已修复', value: count(fixed.length), hint: '已确认通过的任务', tone: 'ok', to: tasksLink(fixed) }
  ] as { label: string; value?: number | null; hint: string; tone: string; to: RouteLocationRaw }[]
})

function openProject(p: ProjectCard) {
  void router.push({ path: '/bugs', query: { moduleId: String(p.id), moduleName: p.name } })
}

async function load(quiet = false) {
  if (!quiet) loading.value = true
  const errors: string[] = []
  const take = async <T,>(name: string, req: Promise<R<T>>, apply: (data: T) => void) => {
    try {
      apply((await req).data)
    } catch {
      errors.push(name)
    }
  }
  await Promise.all([
    take('缺陷统计', getBugStats(), d => { stats.value = d }),
    take('任务', getTasks(), d => { tasks.value = d || [] }),
    take('项目', getProjectCards(), d => { projects.value = d || [] }),
    take('批量修复', listBatchFix(), d => { batches.value = d || [] }),
    take('AI 配置', getAiProviders(), d => { providers.value = d || [] }),
    take('本机目录', getLocalWorkspace(), d => { workspace.value = d })
  ])
  failed.value = errors
  loading.value = false
}

const { live: liveTasks, now } = useTaskProgress(() => { void load(true) })

let activated = false
onMounted(() => load())
onActivated(() => {
  if (activated) void load(true)
  activated = true
})
</script>

<style scoped>
.dashboard { display: grid; gap: 16px; min-width: 0; color: var(--bf-text); }
.dashboard > * { min-width: 0; }
.dashboard :deep(.running-tasks) { margin-bottom: 0; }
.dash-head { display: flex; justify-content: space-between; align-items: flex-start; gap: 12px; flex-wrap: wrap; }
h2 { margin: 0 0 6px; font-size: clamp(18px, 1.6vw, 22px); }
.sub { margin: 0; font-size: 13px; color: var(--bf-muted); }
.dash-actions { display: flex; flex-wrap: wrap; gap: 8px; }
.dash-actions .el-button { margin: 0; }
.metric-grid { display: grid; grid-template-columns: repeat(auto-fit, minmax(150px, 1fr)); gap: 12px; }
.metric {
  display: flex; flex-direction: column; align-items: flex-start; gap: 4px; padding: 14px 16px;
  font: inherit; text-align: left; cursor: pointer; color: inherit;
  background: color-mix(in srgb, var(--bf-primary) 5%, var(--bf-card-bg));
  border: 1px solid color-mix(in srgb, var(--bf-primary) 14%, var(--bf-border));
  border-radius: var(--bf-radius);
  transition: border-color 0.15s ease;
}
.metric:hover { border-color: var(--bf-primary); }
.metric-num { font-size: 26px; font-weight: 700; line-height: 1.2; color: var(--el-color-primary); font-variant-numeric: tabular-nums; }
.metric.warn .metric-num, b.warn { color: var(--el-color-warning); }
.metric.bad .metric-num { color: var(--el-color-danger); }
.metric.ok .metric-num { color: var(--el-color-success); }
.metric-label { font-size: 14px; font-weight: 600; }
.metric-hint, .row-meta, .row-key { font-size: 12px; color: var(--bf-muted); }
.panel-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 16px; }
.panel { min-width: 0; }
.panel-head { display: flex; align-items: center; gap: 12px; flex-wrap: wrap; margin-bottom: 8px; }
h3 { margin: 0; font-size: 15px; }
.push { margin-left: auto; }
.row {
  display: flex; align-items: center; gap: 10px; width: 100%; box-sizing: border-box; padding: 10px 4px;
  font: inherit; font-size: 14px; color: inherit; text-align: left; background: none; border: 0;
  border-bottom: 1px solid var(--bf-border);
}
.row:last-child { border-bottom: 0; }
button.row { cursor: pointer; }
button.row:hover .row-title { color: var(--el-color-primary); }
.row .el-tag, .row-meta, .row-key { flex: none; }
.row-title { flex: 1; min-width: 0; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.row-title.wrap { white-space: normal; overflow-wrap: anywhere; }
.strong { font-weight: 600; }
@media (max-width: 1100px) { .panel-grid { grid-template-columns: minmax(0, 1fr); } }
@media (max-width: 600px) { .row { flex-wrap: wrap; row-gap: 4px; } .row-title { flex-basis: 60%; } }
</style>
