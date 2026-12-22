<template>
  <div class="page-card">
    <div class="project-bar">
      <el-button link type="primary" @click="backToProjects">
        <el-icon><ArrowLeft /></el-icon> 我的项目
      </el-button>
      <el-divider direction="vertical" />
      <span class="project-bar-label">当前项目</span>
      <span class="project-bar-name">{{ currentModule?.name || `项目 #${currentModuleId}` }}</span>
      <span class="project-bar-tip">
        {{ currentModule ? (currentModule.description || `负责人：${currentModule.owner || '-'}`) : '' }}
      </span>
    </div>

    <div class="stats-grid" v-loading="loading">
      <button type="button" class="stat-card" :class="{ active: filterValues.resolveStatus === 'SOLVED' }" @click="filterByStatus('resolveStatus', 'SOLVED')">
        <span class="stat-dot resolved"></span>
        <span class="stat-value">{{ stats.resolved }}</span>
        <span class="stat-name">已解决</span>
      </button>
      <button type="button" class="stat-card" :class="{ active: filterValues.resolveStatus === 'UNSOLVED' }" @click="filterByStatus('resolveStatus', 'UNSOLVED')">
        <span class="stat-dot open"></span>
        <span class="stat-value">{{ stats.unresolved }}</span>
        <span class="stat-name">未解决</span>
      </button>
      <button type="button" class="stat-card" :class="{ active: filterValues.confirmStatus === 'CONFIRMED' }" @click="filterByStatus('confirmStatus', 'CONFIRMED')">
        <span class="stat-dot confirm"></span>
        <span class="stat-value">{{ stats.confirmed }}</span>
        <span class="stat-name">已确认</span>
      </button>
      <button type="button" class="stat-card" :class="{ active: filterValues.confirmStatus === 'UNCONFIRMED' }" @click="filterByStatus('confirmStatus', 'UNCONFIRMED')">
        <span class="stat-dot done"></span>
        <span class="stat-value">{{ stats.unconfirmed }}</span>
        <span class="stat-name">未确认</span>
      </button>
      <div class="stat-total">
        <span class="stat-total-label">当前筛选合计</span>
        <span class="stat-total-value">{{ stats.total }}</span>
      </div>
    </div>

    <FuzzySearch
      v-model="fuzzyKeyword"
      :settings="fuzzySettings"
      :loading="loading"
      @search="onFuzzySearch"
    />

    <AdvancedFilter
      v-model="filterValues"
      :filters="filters"
      :settings="filterSettings"
      :modules="modules"
      @search="reload"
      @reset="reload"
    />

    <div class="toolbar">
      <el-button :loading="syncing" @click="sync">手动同步禅道</el-button>
    </div>

    <el-alert
      v-if="autoFixingId !== null || reworkingTaskId !== null"
      class="autofix-running"
      type="info"
      :closable="false"
      show-icon
    >
      <template #title>{{ reworkingTaskId !== null ? '重新修改' : '一键修复' }}执行中 · 已用时 {{ autoFixElapsed }} 秒</template>
      <template #default>
        {{ reworkingTaskId !== null ? `任务 #${reworkingTaskId}` : `缺陷 #${autoFixingId}` }} 正在本地工作副本中由 Cursor 修改代码。请打开该项目配置的本地目录查看文件实时变化；执行完成后此处自动显示结果。
      </template>
    </el-alert>

    <el-table
      :data="bugs"
      v-loading="loading"
      :stripe="settings.striped"
      :border="settings.border"
      :size="settings.size"
      style="width: 100%"
    >
      <el-table-column v-if="settings.showIndex" type="index" label="#" width="60" />
      <template v-for="column in columns" :key="column.key">
        <el-table-column v-if="column.key === 'id'" :label="column.label" :width="column.width">
          <template #default="{ row }">
            {{ (row as BugItem).sourceBugId ?? (row as BugItem).id }}
          </template>
        </el-table-column>
        <el-table-column v-else-if="column.key === 'title'" :label="column.label" :min-width="column.minWidth">
          <template #default="{ row }">
            <el-link type="primary" @click="openDetail(row as BugItem)">{{ row.title }}</el-link>
          </template>
        </el-table-column>
        <el-table-column v-else-if="column.key === 'severity'" :label="column.label" :width="column.width">
          <template #default="{ row }">
            <el-tag :type="severityType(row.severity)" size="small" effect="plain">{{ row.severity || '-' }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column v-else-if="column.key === 'sourceStatus'" :label="column.label" :width="column.width">
          <template #default="{ row }">
            <el-tag :type="sourceStatusType(row.sourceStatus)" size="small" effect="plain">
              {{ row.sourceStatusName || sourceStatusLabel(row.sourceStatus) || '-' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column v-else-if="column.key === 'fixStatus'" :label="column.label" :width="column.width">
          <template #default="{ row }">
            <div class="status-tags">
              <el-tag :type="row.resolveStatus === 'SOLVED' ? 'success' : 'info'" size="small">
                {{ row.resolveStatus === 'SOLVED' ? '已解决' : '未解决' }}
              </el-tag>
              <el-tag :type="row.confirmStatus === 'CONFIRMED' ? 'primary' : 'warning'" size="small" effect="plain">
                {{ row.confirmStatus === 'CONFIRMED' ? '已确认' : '未确认' }}
              </el-tag>
            </div>
          </template>
        </el-table-column>
        <el-table-column v-else-if="column.key === 'actions'" :label="column.label" :width="column.width" fixed="right">
          <template #default="{ row }">
            <el-button
              link type="warning"
              :loading="autoFixingId === row.id"
              @click="autoFix(row as BugItem)"
            >一键修复</el-button>
            <el-button link type="primary" @click="openCreateTask(row as BugItem)">建任务</el-button>
            <el-button
              v-if="row.fixStatus !== 'FIXED' && row.fixStatus !== 'RESOLVED'"
              link type="success"
              @click="resolveBug(row as BugItem)"
            >标记已解决</el-button>
            <el-button link type="danger" @click="ignore(row as BugItem)">忽略</el-button>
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

    <div class="pager">
      <el-pagination
        background
        layout="total, sizes, prev, pager, next"
        :total="total"
        v-model:current-page="query.pageNum"
        v-model:page-size="query.pageSize"
        :page-sizes="[10, 20, 50, 100]"
        @current-change="load"
        @size-change="reload"
      />
    </div>

    <el-drawer v-model="detailVisible" :title="current?.title || '缺陷详情'" size="520px">
      <template v-if="current">
        <el-descriptions :column="2" border size="small">
          <el-descriptions-item label="编号">{{ current.sourceBugId ?? current.id }}</el-descriptions-item>
          <el-descriptions-item label="项目模块">{{ current.moduleName }}</el-descriptions-item>
          <el-descriptions-item label="禅道状态">{{ current.sourceStatusName || sourceStatusLabel(current.sourceStatus) || '-' }}</el-descriptions-item>
          <el-descriptions-item label="解决状态">
            <el-tag :type="current.resolveStatus === 'SOLVED' ? 'success' : 'info'" size="small">
              {{ current.resolveStatus === 'SOLVED' ? '已解决' : '未解决' }}
            </el-tag>
          </el-descriptions-item>
          <el-descriptions-item label="确认状态">
            <el-tag :type="current.confirmStatus === 'CONFIRMED' ? 'primary' : 'warning'" size="small">
              {{ current.confirmStatus === 'CONFIRMED' ? '已确认' : '未确认' }}
            </el-tag>
          </el-descriptions-item>
          <el-descriptions-item label="严重程度">{{ current.severity }}</el-descriptions-item>
          <el-descriptions-item label="责任人">{{ current.assignee }}</el-descriptions-item>
          <el-descriptions-item label="修复状态">{{ statusLabel(current.fixStatus) }}</el-descriptions-item>
        </el-descriptions>
        <h4>复现步骤</h4>
        <div v-if="current.steps" class="steps-html" v-html="current.steps" @click="onStepsClick"></div>
        <div v-else class="muted">暂无描述</div>
        <el-dialog v-model="imagePreview" title="截图预览" width="min(90vw, 1000px)" append-to-body>
          <img v-if="previewUrl" :src="previewUrl" style="width: 100%" />
        </el-dialog>
        <div class="drawer-actions">
          <el-button type="primary" :loading="autoFixingId === current.id" @click="autoFix(current)">
            一键修复当前缺陷
          </el-button>
        </div>
        <el-alert
          v-if="autoFixResult && current && autoFixResult.task.bugId === current.id"
          :title="autoFixResult.message"
          :type="(autoFixResult.execSucceeded || autoFixResult.testPassed) ? 'success' : 'warning'"
          :closable="false"
          show-icon
        >
          <template #default>
            <div>任务 #{{ autoFixResult.task.id }} · 分支 {{ autoFixResult.branch || autoFixResult.task.workBranch }}</div>
            <div v-if="autoFixResult.changedFiles">变更文件：{{ autoFixResult.changedFiles }}</div>
            <div v-if="autoFixResult.result?.testSummary">修复说明：{{ autoFixResult.result.testSummary }}</div>
            <div v-if="autoFixResult.result?.errorMessage">原因：{{ autoFixResult.result.errorMessage }}</div>
          </template>
        </el-alert>
        <h4>关联修复任务</h4>
        <el-timeline v-if="bugTasks.length">
          <el-timeline-item v-for="t in bugTasks" :key="t.id" :timestamp="t.createdAt || ''" placement="top">
            <el-tag size="small" :type="statusType(t.status)">{{ statusLabel(t.status) }}</el-tag>
            <span style="margin-left: 8px">任务 #{{ t.id }} · {{ t.workBranch }}</span>
            <el-button
              v-if="['REVIEWING', 'FAILED', 'PENDING'].includes(t.status)"
              link type="warning"
              style="margin-left: 8px"
              :loading="reworkingTaskId === t.id"
              @click="openRework(t as FixTask)"
            >重新修改</el-button>
            <div v-if="t.acceptance" class="muted">验收：{{ t.acceptance }}</div>
          </el-timeline-item>
        </el-timeline>
        <el-empty v-else description="尚未创建修复任务" :image-size="60" />
      </template>
    </el-drawer>

    <el-dialog v-model="createVisible" title="创建修复任务" width="520px">
      <el-form label-width="90px" v-if="current">
        <el-form-item label="缺陷">{{ current.title }}</el-form-item>
        <el-form-item label="代码仓库">
          <span>{{ currentModule?.repo || '未配置' }}</span>
          <el-link v-if="canManage" type="primary" style="margin-left: 8px" @click="goRepoConfig">去配置</el-link>
        </el-form-item>
        <el-form-item label="基准分支">
          <span>{{ currentModule?.defaultBranch || 'main（默认）' }}</span>
        </el-form-item>
        <el-form-item label="验收标准">
          <el-input v-model="taskForm.acceptance" type="textarea" :rows="3" placeholder="每行一条，例如：修复空指针异常" />
        </el-form-item>
        <el-alert v-if="!currentModule?.repo" type="warning" :closable="false" show-icon
          title="当前项目尚未配置代码仓库，建议先在「系统管理 → 项目配置 → 代码仓库」中维护。" />
      </el-form>
      <template #footer>
        <el-button @click="createVisible = false">取消</el-button>
        <el-button type="primary" :loading="creating" @click="submitTask">创建并指派</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="reworkVisible" title="重新修改" width="520px">
      <el-form label-width="100px" v-if="reworkTarget">
        <el-form-item label="上一轮任务">
          <span>任务 #{{ reworkTarget.id }} · {{ statusLabel(reworkTarget.status) }}</span>
        </el-form-item>
        <el-form-item label="复核意见">
          <el-input
            v-model="reworkForm.comment"
            type="textarea"
            :rows="4"
            placeholder="写清楚上一轮哪里不对，例如：按钮点击后仍报空指针，需增加空值判断"
          />
        </el-form-item>
        <el-form-item label="本轮补充验收">
          <el-input
            v-model="reworkForm.acceptance"
            type="textarea"
            :rows="3"
            placeholder="可选；留空则继承上一轮验收标准"
          />
        </el-form-item>
        <el-alert type="info" :closable="false" show-icon
          title="将新建返工任务，旧任务与修复结果保留；改动仍只发生在本地工作副本，不自动提交或推送。" />
      </el-form>
      <template #footer>
        <el-button @click="reworkVisible = false">取消</el-button>
        <el-button type="warning" :loading="reworkingTaskId !== null" @click="submitRework">开始重新修改</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { ArrowLeft } from '@element-plus/icons-vue'
import {
  getBugs, getBugStats, getBugTasks, getModules,
  createTask, assignTask, autoFixBug, reworkTask, ignoreBug, resolveBug as resolveBugApi, runSync
} from '../../../api'
import AdvancedFilter from '../../../components/AdvancedFilter.vue'
import FuzzySearch from '../../../components/FuzzySearch.vue'
import { buildFilterParams } from '../../../config/listFilters'
import { useListDesign } from '../../../hooks/useListDesign'
import { userState } from '../../../store/user'
import type { AutoFixResult, BugItem, BugStats, FixTask, ProjectModule } from '../../../types'

const canManage = computed(() => ['admin', 'manager'].includes(userState.user?.role || ''))
const { settings, columns, filters, filterSettings, fuzzySettings } = useListDesign('bugs')
const fuzzyKeyword = ref('')

const modules = ref<ProjectModule[]>([])
const bugs = ref<BugItem[]>([])
const total = ref(0)
const stats = ref<BugStats>({ resolved: 0, unresolved: 0, confirmed: 0, unconfirmed: 0, total: 0 })
const loading = ref(false)
const syncing = ref(false)
const creating = ref(false)
const detailVisible = ref(false)
const createVisible = ref(false)
const imagePreview = ref(false)
const previewUrl = ref('')
const current = ref<BugItem | null>(null)
const bugTasks = ref<FixTask[]>([])
const autoFixingId = ref<number | null>(null)
const autoFixResult = ref<AutoFixResult | null>(null)
const autoFixElapsed = ref(0)
let autoFixTimer: ReturnType<typeof setInterval> | null = null
const reworkVisible = ref(false)
const reworkTarget = ref<FixTask | null>(null)
const reworkingTaskId = ref<number | null>(null)
const reworkForm = reactive({ comment: '', acceptance: '' })

const statuses = [
  { value: 'PENDING', label: '待处理' },
  { value: 'ASSIGNED', label: '已分派' },
  { value: 'FIXING', label: '修复中' },
  { value: 'RESOLVED', label: '已解决' },
  { value: 'REVIEWING', label: '待复核' },
  { value: 'FIXED', label: '已完成' },
  { value: 'FAILED', label: '失败' },
  { value: 'IGNORED', label: '已忽略' }
]

const statusLabels: Record<string, string> = Object.fromEntries(statuses.map(s => [s.value, s.label]))
const filterValues = ref<Record<string, unknown>>({})

const route = useRoute()
const router = useRouter()

/** 当前项目由 URL 的 moduleId 决定（从项目入口页点击卡片进入） */
const currentModuleId = computed<number | ''>(() => {
  const raw = route.query.moduleId
  return raw ? Number(raw) : ''
})
const currentModule = computed(() => modules.value.find(m => m.id === currentModuleId.value))

function backToProjects() {
  void router.push({ path: '/projects' })
}

// URL 上的项目变化时，同步到筛选条件并刷新；为空则查看全部（初始值在 onMounted 中设置）
watch(
  () => route.query.moduleId,
  moduleId => {
    filterValues.value = { ...filterValues.value, moduleId: moduleId ? Number(moduleId) : '' }
    reload()
  }
)

const query = reactive({
  pageNum: 1,
  pageSize: settings.value.pageSize
})
const taskForm = reactive({ acceptance: '' })

function statusLabel(s: string) {
  return statusLabels[s] || s
}

/** 禅道原始英文状态 -> 中文名（后端已带 sourceStatusName，此处仅作兜底） */
function sourceStatusLabel(s?: string) {
  if (!s) return ''
  const map: Record<string, string> = {
    active: '激活', confirmed: '已确认', resolved: '已解决', closed: '已关闭',
    delay: '过期Bug', reopened: '重新打开'
  }
  return map[s] || s
}

function sourceStatusType(s?: string): 'info' | 'primary' | 'success' | 'warning' | 'danger' {
  switch (s) {
    case 'closed': return 'success'
    case 'resolved': return 'primary'
    case 'confirmed': return 'warning'
    case 'delay': return 'danger'
    case 'reopened': return 'danger'
    default: return 'info'
  }
}

function statusType(s: string): 'info' | 'primary' | 'success' | 'warning' | 'danger' {
  const map: Record<string, 'info' | 'primary' | 'success' | 'warning' | 'danger'> = {
    PENDING: 'info', ASSIGNED: 'warning', CREATED: 'info', FIXING: 'primary',
    RESOLVED: 'primary', REVIEWING: 'warning', FIXED: 'success', FAILED: 'danger', IGNORED: 'info'
  }
  return map[s] || 'info'
}

function severityType(s?: string): 'info' | 'primary' | 'warning' | 'danger' {
  const map: Record<string, 'info' | 'primary' | 'warning' | 'danger'> = {
    致命: 'danger', 严重: 'warning', 一般: 'primary', 轻微: 'info'
  }
  return s ? map[s] || 'info' : 'info'
}

async function load() {
  loading.value = true
  try {
    const params = { ...buildFilterParams(filterValues.value), keyword: fuzzyKeyword.value, ...query }
    const [listRes, statsRes] = await Promise.all([getBugs(params), getBugStats(params)])
    bugs.value = listRes.data.records || []
    total.value = listRes.data.total || 0
    stats.value = statsRes.data || { resolved: 0, unresolved: 0, confirmed: 0, unconfirmed: 0, total: 0 }
  } finally {
    loading.value = false
  }
}

/** 统计卡点击：按禅道双维度的某一维度筛选，再次点击取消 */
function filterByStatus(field: 'resolveStatus' | 'confirmStatus', value: string) {
  filterValues.value = {
    ...filterValues.value,
    [field]: filterValues.value[field] === value ? '' : value
  }
  reload()
}

async function resolveBug(bug: BugItem) {
  await resolveBugApi(bug.id)
  ElMessage.success('已标记为已解决')
  await load()
}

function reload() {
  query.pageNum = 1
  load()
}

function onFuzzySearch(keyword: string) {
  fuzzyKeyword.value = keyword
  reload()
}

async function sync() {
  syncing.value = true
  try {
    const res = await runSync()
    const d = res.data
    const skipTip = d?.skippedProjects ? `，跳过 ${d.skippedProjects} 个未配置项目` : ''
    const countTip = `新增 ${d?.inserted ?? 0}，更新 ${d?.updated ?? 0}${skipTip}`
    if (d?.error) {
      ElMessage.warning(`部分项目同步失败：${d.error}（${countTip}）`)
    } else {
      ElMessage.success(`同步完成：${countTip}`)
    }
    await load()
  } finally {
    syncing.value = false
  }
}

async function openDetail(bug: BugItem) {
  current.value = bug
  detailVisible.value = true
  const res = await getBugTasks(bug.id)
  bugTasks.value = res.data || []
}

/** 点击复现步骤里的截图时放大预览 */
function onStepsClick(e: MouseEvent) {
  const target = e.target as HTMLElement
  if (target.tagName === 'IMG') {
    previewUrl.value = (target as HTMLImageElement).src
    imagePreview.value = true
  }
}

function openCreateTask(bug: BugItem) {
  current.value = bug
  taskForm.acceptance = ''
  createVisible.value = true
}

function goRepoConfig() {
  createVisible.value = false
  void router.push({ path: '/settings', query: { moduleId: currentModuleId.value } })
}

async function submitTask() {
  if (!current.value) return
  creating.value = true
  try {
    const res = await createTask({
      bugId: current.value.id,
      idempotencyKey: `web-${current.value.id}-${Date.now()}`,
      acceptance: taskForm.acceptance.split('\n').map(s => s.trim()).filter(Boolean)
    })
    await assignTask(res.data.id, 'bugflow-web')
    ElMessage.success('任务已创建并指派：#' + res.data.id)
    createVisible.value = false
    await load()
  } finally {
    creating.value = false
  }
}

function apiError(e: unknown): string {
  const err = e as { response?: { data?: { message?: string } }; message?: string }
  return err.response?.data?.message || err.message || '请求失败'
}

async function autoFix(bug: BugItem) {
  if (autoFixingId.value !== null || reworkingTaskId.value !== null) return
  autoFixingId.value = bug.id
  autoFixElapsed.value = 0
  const startedAt = Date.now()
  autoFixTimer = setInterval(() => {
    autoFixElapsed.value = Math.floor((Date.now() - startedAt) / 1000)
  }, 1000)
  try {
    const res = await autoFixBug(bug.id)
    autoFixResult.value = res.data
    if (res.data?.execSucceeded || res.data?.testPassed) {
      ElMessage.success(`自动修复完成：${res.data.message}`)
    } else {
      ElMessage.warning(res.data?.message || '自动修复已执行，需人工复核')
    }
    await load()
    if (detailVisible.value && current.value?.id === bug.id) {
      const tasksRes = await getBugTasks(bug.id)
      bugTasks.value = tasksRes.data || []
    }
  } catch (e: unknown) {
    ElMessage.error(apiError(e))
  } finally {
    if (autoFixTimer !== null) {
      clearInterval(autoFixTimer)
      autoFixTimer = null
    }
    autoFixingId.value = null
  }
}

function openRework(task: FixTask) {
  if (autoFixingId.value !== null || reworkingTaskId.value !== null) return
  reworkTarget.value = task
  reworkForm.comment = ''
  reworkForm.acceptance = ''
  reworkVisible.value = true
}

async function submitRework() {
  if (!reworkTarget.value || reworkingTaskId.value !== null || autoFixingId.value !== null) return
  const sourceTaskId = reworkTarget.value.id
  reworkingTaskId.value = sourceTaskId
  autoFixElapsed.value = 0
  const startedAt = Date.now()
  autoFixTimer = setInterval(() => {
    autoFixElapsed.value = Math.floor((Date.now() - startedAt) / 1000)
  }, 1000)
  try {
    const res = await reworkTask(sourceTaskId, {
      comment: reworkForm.comment.trim() || '人工复核未通过，需重新修改',
      acceptance: reworkForm.acceptance.split('\n').map(s => s.trim()).filter(Boolean)
    })
    autoFixResult.value = res.data
    reworkVisible.value = false
    if (res.data?.execSucceeded || res.data?.testPassed) {
      ElMessage.success(`重新修改完成：${res.data.message}`)
    } else {
      ElMessage.warning(res.data?.message || '重新修改已执行，需人工复核')
    }
    await load()
    if (detailVisible.value && current.value) {
      const tasksRes = await getBugTasks(current.value.id)
      bugTasks.value = tasksRes.data || []
    }
  } catch (e: unknown) {
    ElMessage.error(apiError(e))
  } finally {
    if (autoFixTimer !== null) {
      clearInterval(autoFixTimer)
      autoFixTimer = null
    }
    reworkingTaskId.value = null
  }
}

async function ignore(bug: BugItem) {
  await ignoreBug(bug.id)
  ElMessage.success('已标记为忽略')
  await load()
}

watch(
  () => settings.value.pageSize,
  size => {
    if (query.pageSize !== size) {
      query.pageSize = size
      reload()
    }
  }
)

onMounted(async () => {
  const res = await getModules()
  modules.value = res.data || []
  // 以 URL 上的 moduleId 作为初始筛选条件（从项目入口页点击进入）
  const moduleId = route.query.moduleId
  if (moduleId) {
    filterValues.value = { ...filterValues.value, moduleId: Number(moduleId) }
  }
  await load()
})
</script>

<style scoped>
.autofix-running {
  margin: 10px 0 14px;
}
.stats-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(120px, 1fr)) auto;
  gap: 12px;
  align-items: stretch;
  margin-bottom: 14px;
}
.stat-card {
  position: relative;
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 4px;
  padding: 12px 16px 12px 28px;
  text-align: left;
  cursor: pointer;
  background: var(--bf-card, #fff);
  border: 1px solid var(--bf-border, #e2e8f0);
  border-radius: var(--bf-radius, 8px);
  transition: border-color 0.15s ease, box-shadow 0.15s ease;
}
.stat-card:hover,
.stat-card.active {
  border-color: var(--el-color-primary);
  box-shadow: 0 2px 10px rgba(15, 23, 42, 0.06);
}
.stat-dot {
  position: absolute;
  left: 12px;
  top: 16px;
  width: 8px;
  height: 8px;
  border-radius: 50%;
}
.stat-dot.done { background: #18a058; }
.stat-dot.confirm { background: #e6a23c; }
.stat-dot.resolved { background: var(--el-color-primary); }
.stat-dot.open { background: #dc2626; }
.stat-value {
  font-size: 22px;
  font-weight: 700;
  line-height: 1.2;
  color: var(--bf-text, #0f172a);
}
.stat-name {
  font-size: 12px;
  color: var(--bf-muted, #64748b);
}
.stat-total {
  display: flex;
  flex-direction: column;
  justify-content: center;
  align-items: flex-end;
  padding: 0 16px;
  min-width: 110px;
}
.stat-total-label {
  font-size: 12px;
  color: var(--bf-muted, #64748b);
}
.stat-total-value {
  font-size: 20px;
  font-weight: 600;
  color: var(--bf-text, #0f172a);
}
@media (max-width: 1100px) {
  .stats-grid { grid-template-columns: repeat(2, minmax(120px, 1fr)); }
  .stat-total { align-items: flex-start; padding: 8px 0; }
}
.project-bar {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 10px 14px;
  margin-bottom: 14px;
  background: var(--bf-primary-soft, rgba(11, 114, 133, 0.06));
  border: 1px solid var(--bf-border);
  border-radius: var(--bf-radius);
}
.project-bar-label {
  font-size: 13px;
  font-weight: 600;
  color: var(--bf-text);
  white-space: nowrap;
}
.project-bar-name {
  font-size: 15px;
  font-weight: 600;
  color: var(--el-color-primary);
}
.project-bar-tip {
  font-size: 12px;
  color: #94a3b8;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
@media (max-width: 900px) {
  .project-bar-tip { display: none; }
}
.steps {
  white-space: pre-wrap;
  background: #f8fafc;
  border: 1px solid #e2e8f0;
  border-radius: 6px;
  padding: 12px;
  line-height: 1.7;
}
.steps-html {
  background: #f8fafc;
  border: 1px solid #e2e8f0;
  border-radius: 6px;
  padding: 12px;
  line-height: 1.7;
  font-size: 13px;
  word-break: break-word;
}
.steps-html :deep(img) {
  max-width: 100%;
  height: auto;
  border-radius: 4px;
  margin: 8px 0;
  cursor: zoom-in;
  border: 1px solid #e2e8f0;
}
.muted { color: #94a3b8; font-size: 12px; }
.status-tags { display: flex; gap: 4px; flex-wrap: wrap; }
.drawer-actions { display: flex; gap: 8px; margin: 14px 0; }
h4 { margin: 18px 0 8px; }
</style>
