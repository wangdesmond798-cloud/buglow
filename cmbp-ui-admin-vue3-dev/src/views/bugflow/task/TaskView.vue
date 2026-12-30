<template>
  <div class="page-card">
    <!-- 项目说明书：AI 执行时读取并遵守，与任务工作台同屏可见 -->
    <div class="workbench-info">
      <div class="workbench-info-head">
        <div class="workbench-info-title">
          <span>项目说明书</span>
          <el-select v-model="selectedModuleId" size="small" placeholder="选择项目" style="width: 180px; margin-left: 8px" @change="loadModuleAiConfig">
            <el-option v-for="m in modules" :key="m.id" :label="m.name" :value="m.id" />
          </el-select>
          <el-tag v-if="activeProviderLabel" size="small" type="primary" effect="plain">{{ activeProviderLabel }}</el-tag>
        </div>
        <el-button v-if="canManage && selectedModuleId" size="small" type="primary" :loading="savingInstructions" @click="saveInstructions">
          保存说明书
        </el-button>
      </div>
      <el-input
        v-model="instructionsDraft"
        type="textarea"
        :rows="2"
        :disabled="!canManage || !selectedModuleId"
        placeholder="填写 AI 修复约束，例如：不允许修改公共类、不允许直接修改数据库；保存后下一轮一键修复 / 继续修复 / 对话追问都会遵守。"
      />
    </div>

    <AdvancedFilter
      v-model="filterValues"
      :filters="filters"
      :settings="filterSettings"
      @search="load"
      @reset="load"
    >
      <template #leading>
        <FuzzySearch
          v-model="fuzzyKeyword"
          :settings="fuzzySettings"
          :loading="loading"
          embedded
          @search="onFuzzySearch"
        />
      </template>
      <template #actions>
        <el-button type="primary" :loading="claiming" @click="claim">领取下一个任务</el-button>
        <el-button @click="load">刷新</el-button>
      </template>
    </AdvancedFilter>

    <RunningTasks :items="liveTasks" :now="now" />

    <el-table
      :data="tasks"
      row-key="id"
      :row-class-name="rowClass"
      v-loading="loading"
      :stripe="settings.striped"
      :border="settings.border"
      :size="settings.size"
      style="width: 100%"
    >
      <el-table-column v-if="settings.showIndex" type="index" label="#" width="60" />
      <template v-for="column in columns" :key="column.key">
        <el-table-column v-if="column.key === 'title'" :label="column.label" :min-width="column.minWidth">
          <template #default="{ row }">
            <div class="title-cell" :class="{ follower: isFollower(row as FixTask) }">
              <el-tag v-if="row.round" size="small" type="info" effect="plain">{{ roundLabel(row as FixTask) }}</el-tag>
              <span v-if="isFollower(row as FixTask)" class="follower-text">同一缺陷的历史轮次</span>
              <el-link v-else type="primary" @click="openDetail(row as FixTask)">{{ row.bugTitle || '-' }}</el-link>
            </div>
          </template>
        </el-table-column>
        <el-table-column v-else-if="column.key === 'bugId'" :label="column.label" :width="column.width">
          <template #default="{ row }">
            {{ (row as FixTask).sourceBugId ?? (row as FixTask).bugId }}
          </template>
        </el-table-column>
        <el-table-column v-else-if="column.key === 'status'" :label="column.label" :width="column.width">
          <template #default="{ row }">
            <el-tag v-if="row.runState === 'QUEUED'" type="info" size="small">排队中</el-tag>
            <el-tag v-else :type="statusType(row.status)" size="small">{{ statusLabel(row.status) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column
          v-else-if="column.key === 'createdAt'"
          prop="createdAt"
          :label="column.label"
          :width="column.width || 160"
          class-name="col-time"
        >
          <template #default="{ row }">
            <span class="cell-time">{{ formatDateTime((row as FixTask).createdAt) }}</span>
          </template>
        </el-table-column>
        <el-table-column
          v-else-if="column.key === 'actions'"
          :label="column.label"
          :width="Math.max(column.width || 0, actionsWidth)"
          fixed="right"
          class-name="col-actions"
        >
          <template #default="{ row }">
            <div class="table-actions task-actions">
            <el-button link type="primary" @click="openDetail(row as FixTask)">详情</el-button>
            <el-button link type="primary" @click="openChat(row as FixTask)">AI 对话</el-button>
            <el-button
              v-if="canRework(row as FixTask)"
              link type="warning"
              :loading="reworkingId === (row as FixTask).id"
              @click="openRework(row as FixTask)"
            >{{ isReviewable(row.status) ? '重新修改' : '继续修复' }}</el-button>
            <el-button v-if="canSubmit(row as FixTask)" link type="warning" @click="openResult(row as FixTask)">提交结果</el-button>
            <el-button v-if="isReviewable(row.status)" link type="success" @click="openReview(row as FixTask)">复核</el-button>
            <el-button
              v-if="(row as FixTask).cancelable"
              link type="danger"
              :loading="cancelLoadingId === (row as FixTask).id"
              @click="openCancel(row as FixTask)"
            >取消修改</el-button>
            </div>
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

    <TaskDetailDrawer ref="detailRef" with-actions @chat="openChat" @rework="openRework" @review="openReview" />

    <el-dialog v-model="resultVisible" title="提交修复结果（模拟 Cursor 回传）" width="560px">
      <el-form label-width="100px">
        <el-form-item label="测试通过">
          <el-switch v-model="resultForm.testPassed" />
        </el-form-item>
        <el-form-item label="测试摘要">
          <el-input v-model="resultForm.testSummary" type="textarea" :rows="2" />
        </el-form-item>
        <el-form-item label="变更文件">
          <el-input v-model="resultForm.changedFiles" />
        </el-form-item>
        <el-form-item label="提交哈希">
          <el-input v-model="resultForm.commitList" />
        </el-form-item>
        <el-form-item label="错误信息">
          <el-input v-model="resultForm.errorMessage" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="resultVisible = false">取消</el-button>
        <el-button type="primary" @click="submitResult">提交</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="reviewVisible" :title="`人工复核 · 任务 #${currentTask?.id ?? ''}`" width="600px">
      <div v-if="currentTask?.bugTitle" class="review-title">{{ currentTask.bugTitle }}</div>
      <div v-if="reviewPkg && currentTask" class="review-box">
        <ReviewChecks :task-id="currentTask.id" :pkg="reviewPkg" editable />
      </div>
      <el-radio-group v-model="reviewForm.approved">
        <el-radio :value="true">通过，标记为已修复（仅本地）</el-radio>
        <el-radio :value="false">驳回，重新进入候选池</el-radio>
      </el-radio-group>
      <el-input v-model="reviewForm.comment" type="textarea" :rows="3" placeholder="复核意见，提交后可在任务详情中查看" style="margin-top: 12px" />
      <el-alert v-if="needForce" type="warning" :closable="false" show-icon style="margin-top: 12px"
        :title="`还有 ${uncheckedCount} 项验收未勾选。全部确认后可通过，也可以强制通过。`" />
      <template #footer>
        <el-button @click="reviewVisible = false">取消</el-button>
        <el-button v-if="needForce" type="warning" :loading="reviewing" @click="submitReview(true)">强制通过</el-button>
        <el-button v-else type="primary" :loading="reviewing" @click="submitReview(false)">确认</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="reworkVisible" title="继续修复（沿用 AI 会话）" width="540px">
      <el-form label-width="100px" v-if="reworkTarget">
        <el-form-item label="原任务">
          <span>任务 #{{ reworkTarget.id }} · {{ statusLabel(reworkTarget.status) }}</span>
          <el-tag v-if="reworkTarget.chatId" size="small" type="success" effect="plain" style="margin-left: 8px">将续接同一 AI 会话</el-tag>
        </el-form-item>
        <el-form-item label="补充意见">
          <el-input
            v-model="reworkForm.comment"
            type="textarea"
            :rows="4"
            placeholder="写清楚上一轮哪里不对或还需怎么改，例如：按钮点击后仍报空指针，需增加空值判断"
          />
        </el-form-item>
        <el-form-item label="补充验收">
          <el-input v-model="reworkForm.acceptance" type="textarea" :rows="2" placeholder="可选；留空则继承上一轮验收标准" />
        </el-form-item>
        <el-alert type="info" :closable="false" show-icon
          title="将基于原任务创建续轮任务并在后台执行，原任务标为「已替代」且保留历史记录；沿用同一 Cursor 会话 --resume 保留上下文，只改本地工作副本，不自动提交或推送。" />
      </el-form>
      <template #footer>
        <el-button @click="reworkVisible = false">取消</el-button>
        <el-button type="warning" :loading="reworkingId !== null" @click="submitRework">开始继续修复</el-button>
      </template>
    </el-dialog>

    <el-dialog
      v-model="cancelVisible"
      :title="`取消修改 · 任务 #${cancelPreview?.taskId ?? ''}`"
      width="680px"
      :close-on-click-modal="false"
      :close-on-press-escape="!cancelling"
      :show-close="!cancelling"
    >
      <template v-if="cancelPreview">
        <el-alert
          :type="cancelPreview.allowed ? 'warning' : 'error'"
          :closable="false"
          show-icon
          :title="cancelPreview.message || '以下文件将恢复到本轮修改前的状态，包含本轮的 AI 对话追问。同一缺陷的其他轮次不受影响。'"
        />
        <div class="cancel-workspace">工作副本：{{ cancelPreview.workspace }}</div>
        <el-table v-if="cancelPreview.files.length" :data="cancelPreview.files" size="small" max-height="360" border>
          <el-table-column label="操作" width="100">
            <template #default="{ row }">
              <el-tag size="small" :type="row.action === 'DELETE' ? 'danger' : 'primary'">{{ cancelActionLabels[row.action] }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column label="文件" prop="path" />
          <el-table-column v-if="!cancelPreview.allowed" label="冲突" width="200">
            <template #default="{ row }">{{ row.conflict || '-' }}</template>
          </el-table-column>
        </el-table>
      </template>
      <template #footer>
        <el-button :disabled="cancelling" @click="cancelVisible = false">返回</el-button>
        <el-button type="danger" :disabled="!cancelPreview?.allowed" :loading="cancelling" @click="submitCancel">确认取消修改</el-button>
      </template>
    </el-dialog>

    <AiChatDrawer ref="chatDrawerRef" />
  </div>
</template>

<script setup lang="ts">
import { computed, onActivated, onMounted, onUnmounted, reactive, ref } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage } from 'element-plus'
import {
  getTasks, getTask, claimNext, submitResult as apiSubmitResult, reviewTask, reworkTask, previewCancelChanges, cancelChanges,
  getModules, getModuleAiConfig, saveModuleAiConfig, getAiProviders
} from '../../../api'
import AdvancedFilter from '../../../components/AdvancedFilter.vue'
import FuzzySearch from '../../../components/FuzzySearch.vue'
import AiChatDrawer from '../../../components/AiChatDrawer.vue'
import TaskDetailDrawer from '../../../components/TaskDetailDrawer.vue'
import RunningTasks from '../../../components/RunningTasks.vue'
import ReviewChecks from '../../../components/ReviewChecks.vue'
import { buildFilterParams, TASK_STATUS_OPTIONS } from '../../../config/listFilters'
import { useListDesign } from '../../../hooks/useListDesign'
import { trackTask, useTaskProgress } from '../../../hooks/useTaskProgress'
import type { AiProvider, CancelChangesResult, FixTask, ProjectModule, ReviewPackage } from '../../../types'
import { formatDateTime } from '../../../utils'
import { isBugDone, isChatReadonly, isReviewable, isReworkable, roundLabel, taskStatusLabel as statusLabel, taskStatusType as statusType } from '../../../utils/task'
import { userState } from '../../../store/user'

const { settings, columns, filters, filterSettings, fuzzySettings } = useListDesign('tasks')

// 从工作台概览进入时可带上初始状态筛选
const initialStatus = useRoute().query.status
const filterValues = ref<Record<string, unknown>>(
  typeof initialStatus === 'string' && TASK_STATUS_OPTIONS.some(o => o.value === initialStatus) ? { status: initialStatus } : {}
)
const fuzzyKeyword = ref('')

const tasks = ref<FixTask[]>([])
const loading = ref(false)
const claiming = ref(false)
const detailRef = ref<InstanceType<typeof TaskDetailDrawer> | null>(null)
const resultVisible = ref(false)
const reviewVisible = ref(false)
const currentTask = ref<FixTask | null>(null)
const resultForm = reactive({
  testPassed: true,
  testSummary: '',
  changedFiles: '',
  commitList: '',
  errorMessage: ''
})
const reviewForm = reactive({ approved: true, comment: '' })
const reviewPkg = ref<ReviewPackage | null>(null)
const reviewing = ref(false)
const uncheckedCount = computed(() => reviewPkg.value?.checks.filter(c => !c.checked).length || 0)
const needForce = computed(() => reviewForm.approved && uncheckedCount.value > 0)
const chatDrawerRef = ref<InstanceType<typeof AiChatDrawer> | null>(null)

const canManage = computed(() => ['admin', 'manager'].includes(userState.user?.role || ''))
const modules = ref<ProjectModule[]>([])
const providers = ref<AiProvider[]>([])
const selectedModuleId = ref<number | null>(null)
const instructionsDraft = ref('')
const savingInstructions = ref(false)
const activeProviderLabel = computed(() => {
  const module = modules.value.find(m => m.id === selectedModuleId.value)
  const code = module?.defaultProvider
  if (!code) return ''
  const found = providers.value.find(p => p.code === code)
  return found ? `${found.name}（${code}）` : code
})

const reworkVisible = ref(false)
const reworkTarget = ref<FixTask | null>(null)
const reworkForm = reactive({ comment: '', acceptance: '' })
const reworkingId = ref<number | null>(null)

async function loadModuleAiConfig() {
  if (!selectedModuleId.value) {
    instructionsDraft.value = ''
    return
  }
  try {
    const res = await getModuleAiConfig(selectedModuleId.value)
    instructionsDraft.value = res.data?.agentInstructions || ''
    const target = modules.value.find(m => m.id === selectedModuleId.value)
    if (target) target.defaultProvider = res.data?.defaultProvider || undefined
  } catch {
    instructionsDraft.value = ''
  }
}

async function saveInstructions() {
  if (!selectedModuleId.value) return
  savingInstructions.value = true
  try {
    await saveModuleAiConfig(selectedModuleId.value, { agentInstructions: instructionsDraft.value.trim() })
    ElMessage.success('项目说明书已保存，下一轮 AI 修复将严格遵守')
  } catch (e: unknown) {
    const err = e as { response?: { data?: { message?: string } }; message?: string }
    ElMessage.error(err.response?.data?.message || err.message || '保存失败')
  } finally {
    savingInstructions.value = false
  }
}

function openRework(task: FixTask) {
  if (reworkingId.value !== null || claiming.value) return
  reworkTarget.value = task
  reworkForm.comment = ''
  reworkForm.acceptance = ''
  reworkVisible.value = true
}

async function submitRework() {
  if (!reworkTarget.value || reworkingId.value !== null) return
  const sourceId = reworkTarget.value.id
  reworkingId.value = sourceId
  try {
    const res = await reworkTask(sourceId, {
      comment: reworkForm.comment.trim() || '上一轮修复未通过，请继续修正',
      acceptance: reworkForm.acceptance.split('\n').map(s => s.trim()).filter(Boolean)
    })
    reworkVisible.value = false
    if (res.data?.async) {
      ElMessage.success(res.data.message)
      await trackTask(res.data.task.id)
    } else if (res.data?.execSucceeded || res.data?.testPassed) {
      ElMessage.success(`继续修复完成：${res.data.message}`)
    } else {
      ElMessage.warning(res.data?.message || '继续修复已执行，需人工复核')
    }
    await load()
  } catch (e: unknown) {
    ElMessage.error(errorText(e, '继续修复失败'))
  } finally {
    reworkingId.value = null
  }
}

const cancelActionLabels: Record<string, string> = { RESTORE: '恢复内容', DELETE: '删除新增', RECREATE: '找回删除' }
const cancelVisible = ref(false)
const cancelPreview = ref<CancelChangesResult | null>(null)
const cancelLoadingId = ref<number | null>(null)
const cancelling = ref(false)
const canRework = (t: FixTask) => isReworkable(t.status) && !isBugDone(t.bugFixStatus)
const canSubmit = (t: FixTask) => t.status === 'FIXING' && !t.runState

/** 按按钮最多的一行计算操作列宽度；窄屏时收窄，按钮自动换行 */
const narrowQuery = window.matchMedia('(max-width: 900px)')
const narrow = ref(narrowQuery.matches)
const onNarrowChange = (e: MediaQueryListEvent) => { narrow.value = e.matches }
narrowQuery.addEventListener('change', onNarrowChange)
onUnmounted(() => narrowQuery.removeEventListener('change', onNarrowChange))

const actionsWidth = computed(() => {
  if (narrow.value) return 180
  // 按钮文字固定 14px，每颗按钮另占约 14px 的内边距和间距
  const button = (chars: number) => chars * 14 + 14
  let widest = 0
  for (const t of tasks.value) {
    let width = button(2) + button(3.6)
    if (canRework(t)) width += button(4)
    if (canSubmit(t)) width += button(4)
    if (isReviewable(t.status)) width += button(2)
    if (t.cancelable) width += button(4)
    widest = Math.max(widest, width)
  }
  return Math.ceil(widest + 32)
})

function errorText(e: unknown, fallback: string) {
  const err = e as { response?: { data?: { message?: string } }; message?: string }
  return err.response?.data?.message || err.message || fallback
}

async function openCancel(task: FixTask) {
  if (cancelLoadingId.value !== null) return
  cancelLoadingId.value = task.id
  try {
    const res = await previewCancelChanges(task.id)
    if (res.code !== 0 || !res.data) throw new Error(res.message || '读取改动失败')
    cancelPreview.value = res.data
    cancelVisible.value = true
  } catch (e: unknown) {
    ElMessage.error(errorText(e, '读取改动失败'))
  } finally {
    cancelLoadingId.value = null
  }
}

async function submitCancel() {
  const preview = cancelPreview.value
  if (!preview?.allowed || cancelling.value) return
  cancelling.value = true
  try {
    const res = await cancelChanges(preview.taskId, preview.token || '')
    if (res.code !== 0 || !res.data) throw new Error(res.message || '取消修改失败')
    ElMessage.success(res.data.message || '已取消本轮修改')
    cancelVisible.value = false
    await load()
  } catch (e: unknown) {
    ElMessage.error(errorText(e, '取消修改失败'))
    // 刷新预览，展示最新的冲突情况
    try {
      const latest = await previewCancelChanges(preview.taskId)
      if (latest.code !== 0 || !latest.data) throw new Error(latest.message)
      cancelPreview.value = latest.data
    } catch {
      cancelVisible.value = false
      await refreshQuietly()
    }
  } finally {
    cancelling.value = false
  }
}

function openChat(task: FixTask) {
  chatDrawerRef.value?.open(task.id, task.chatId, isChatReadonly(task.status))
}

/** 列表按缺陷聚合，组内第二行起为跟随行 */
const followerIds = computed(() => new Set(
  tasks.value.filter((t, i) => i > 0 && tasks.value[i - 1].bugId === t.bugId).map(t => t.id)
))
const isFollower = (t: FixTask) => followerIds.value.has(t.id)
const rowClass = ({ row }: { row: FixTask }) => row.status === 'SUPERSEDED' || row.status === 'CANCELLED' ? 'row-history' : ''

function onFuzzySearch(keyword: string) {
  fuzzyKeyword.value = keyword
  load()
}

const queryParams = () => ({ ...buildFilterParams(filterValues.value), keyword: fuzzyKeyword.value })

async function load() {
  loading.value = true
  try {
    const res = await getTasks(queryParams())
    tasks.value = res.data || []
  } finally {
    loading.value = false
  }
}

async function refreshQuietly() {
  try {
    tasks.value = (await getTasks(queryParams())).data || []
    await detailRef.value?.reload()
  } catch {
    // 后台刷新失败时保留当前列表
  }
}

const { live: liveTasks, now } = useTaskProgress(refreshQuietly)
let activated = false
onActivated(() => {
  if (activated) void refreshQuietly()
  activated = true
})

async function claim() {
  claiming.value = true
  try {
    const res = await claimNext()
    if (!res.data) {
      ElMessage.info('暂无可领取的已分派任务')
    } else {
      ElMessage.success('已领取任务 #' + res.data.id)
      await load()
    }
  } finally {
    claiming.value = false
  }
}

async function openDetail(task: FixTask) {
  await detailRef.value?.open(task.id)
}

function openResult(task: FixTask) {
  currentTask.value = task
  resultForm.testPassed = true
  resultForm.testSummary = ''
  resultForm.changedFiles = ''
  resultForm.commitList = ''
  resultForm.errorMessage = ''
  resultVisible.value = true
}

async function submitResult() {
  if (!currentTask.value) return
  await apiSubmitResult(currentTask.value.id, {
    idempotencyKey: `web-result-${currentTask.value.id}-${Date.now()}`,
    testPassed: resultForm.testPassed,
    testSummary: resultForm.testSummary,
    changedFiles: resultForm.changedFiles,
    commitList: resultForm.commitList,
    errorMessage: resultForm.errorMessage,
    durationMs: 0
  })
  ElMessage.success('结果已回传')
  resultVisible.value = false
  await load()
}

async function openReview(task: FixTask) {
  const res = await getTask(task.id)
  currentTask.value = res.data.task
  reviewPkg.value = res.data.reviewPackage || null
  reviewForm.approved = true
  reviewForm.comment = ''
  reviewVisible.value = true
}

async function submitReview(force: boolean) {
  if (!currentTask.value || reviewing.value) return
  reviewing.value = true
  try {
    await reviewTask(currentTask.value.id, {
      ...reviewForm,
      checks: reviewPkg.value?.checks.filter(c => c.checked).map(c => c.id),
      force
    })
    ElMessage.success('复核已提交')
    reviewVisible.value = false
    await load()
  } finally {
    reviewing.value = false
  }
}

onMounted(async () => {
  await load()
  try {
    const [moduleRes, providerRes] = await Promise.all([getModules(), getAiProviders()])
    modules.value = moduleRes.data || []
    providers.value = providerRes.data || []
    if (modules.value.length) {
      selectedModuleId.value = modules.value[0].id
      await loadModuleAiConfig()
    }
  } catch {
    // 说明书面板加载失败不阻断任务列表
  }
})
</script>

<style scoped>
.workbench-info {
  margin-bottom: 14px;
  padding: 12px 14px;
  border-radius: calc(var(--bf-radius, 8px) + 2px);
  background: color-mix(in srgb, var(--bf-primary) 4%, var(--bf-card-bg, #151e2e));
  border: 1px solid color-mix(in srgb, var(--bf-primary) 16%, var(--bf-border, #e2e8f0));
}
.workbench-info-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  margin-bottom: 8px;
}
.workbench-info-title {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 14px;
  font-weight: 600;
  color: var(--bf-text, #0f172a);
}
.title-cell { display: flex; align-items: center; gap: 8px; }
.title-cell .el-tag { flex: none; }
.title-cell.follower { padding-left: 16px; }
.follower-text { color: var(--bf-muted, #64748b); font-size: 13px; }
/* 空间不足时整颗按钮换到下一行，避免被单元格裁掉 */
.task-actions { display: flex; flex-wrap: wrap; gap: 6px 4px; }
.task-actions .el-button.is-link { flex: none; padding: 0 4px; }
:deep(.row-history td) { color: var(--bf-muted, #64748b); }
.review-title { font-weight: 600; margin-bottom: 12px; }
.review-box { padding: 12px 14px 4px; margin-bottom: 12px; border: 1px solid var(--bf-border, #e2e8f0); border-radius: var(--bf-radius, 8px); max-height: 300px; overflow-y: auto; }
.cancel-workspace { margin: 12px 0 8px; font-size: 13px; word-break: break-all; color: var(--bf-muted, #64748b); }
</style>
