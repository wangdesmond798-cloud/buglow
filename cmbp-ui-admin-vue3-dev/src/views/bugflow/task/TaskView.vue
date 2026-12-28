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

    <el-table
      :data="tasks"
      v-loading="loading"
      :stripe="settings.striped"
      :border="settings.border"
      :size="settings.size"
      style="width: 100%"
    >
      <el-table-column v-if="settings.showIndex" type="index" label="#" width="60" />
      <template v-for="column in columns" :key="column.key">
        <el-table-column v-if="column.key === 'bugId'" :label="column.label" :width="column.width">
          <template #default="{ row }">
            {{ (row as FixTask).sourceBugId ?? (row as FixTask).bugId }}
          </template>
        </el-table-column>
        <el-table-column v-else-if="column.key === 'status'" :label="column.label" :width="column.width">
          <template #default="{ row }">
            <el-tag :type="statusType(row.status)" size="small">{{ statusLabel(row.status) }}</el-tag>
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
          :width="Math.max(column.width || 0, 240)"
          :min-width="240"
          fixed="right"
          class-name="col-actions"
        >
          <template #default="{ row }">
            <div class="table-actions">
            <el-button link type="primary" @click="openDetail(row as FixTask)">详情</el-button>
            <el-button link type="primary" @click="openChat(row as FixTask)">AI 对话</el-button>
            <el-button
              v-if="row.status === 'FAILED' || row.status === 'PENDING'"
              link type="warning"
              :loading="reworkingId === (row as FixTask).id"
              @click="openRework(row as FixTask)"
            >继续修复</el-button>
            <el-button
              v-if="row.status === 'LOCAL_FIXED' || row.status === 'REVIEWING'"
              link type="warning"
              :loading="reworkingId === (row as FixTask).id"
              @click="openRework(row as FixTask)"
            >重新修改</el-button>
            <el-button link type="warning" :disabled="row.status !== 'FIXING'" @click="openResult(row as FixTask)">提交结果</el-button>
            <el-button link type="success" :disabled="row.status !== 'REVIEWING' && row.status !== 'LOCAL_FIXED'" @click="openReview(row as FixTask)">复核</el-button>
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

    <el-drawer v-model="detailVisible" title="任务详情" size="560px">
      <template v-if="detail">
        <el-descriptions :column="2" border size="small">
          <el-descriptions-item label="任务 ID">{{ detail.task.id }}</el-descriptions-item>
          <el-descriptions-item label="缺陷 ID">{{ detail.task.sourceBugId ?? detail.task.bugId }}</el-descriptions-item>
          <el-descriptions-item label="状态">{{ statusLabel(detail.task.status) }}</el-descriptions-item>
          <el-descriptions-item label="执行人">{{ detail.task.assignee }}</el-descriptions-item>
          <el-descriptions-item label="基准分支" :span="2">{{ detail.task.baseBranch }}</el-descriptions-item>
          <el-descriptions-item label="工作分支" :span="2">{{ detail.task.workBranch }}</el-descriptions-item>
          <el-descriptions-item label="验收标准" :span="2">{{ detail.task.acceptance || '-' }}</el-descriptions-item>
        </el-descriptions>
        <h4>修复结果</h4>
        <template v-if="detail.result">
          <el-descriptions :column="1" border size="small">
            <el-descriptions-item label="测试">{{ detail.result.testPassed === 1 ? '通过' : '未通过' }}</el-descriptions-item>
            <el-descriptions-item label="测试摘要">{{ detail.result.testSummary }}</el-descriptions-item>
            <el-descriptions-item label="变更文件">{{ detail.result.changedFiles }}</el-descriptions-item>
            <el-descriptions-item label="提交">{{ detail.result.commitList }}</el-descriptions-item>
            <el-descriptions-item label="错误信息">{{ detail.result.errorMessage || '-' }}</el-descriptions-item>
          </el-descriptions>
        </template>
        <el-empty v-else description="尚未回传修复结果" :image-size="60" />
      </template>
    </el-drawer>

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

    <el-dialog v-model="reviewVisible" title="人工复核" width="460px">
      <el-radio-group v-model="reviewForm.approved">
        <el-radio :value="true">通过，标记为已修复（仅本地）</el-radio>
        <el-radio :value="false">驳回，重新进入候选池</el-radio>
      </el-radio-group>
      <el-input v-model="reviewForm.comment" type="textarea" :rows="3" placeholder="复核意见" style="margin-top: 16px" />
      <template #footer>
        <el-button @click="reviewVisible = false">取消</el-button>
        <el-button type="primary" @click="submitReview">确认</el-button>
      </template>
    </el-dialog>

    <el-alert
      v-if="reworkingId !== null"
      class="rework-running"
      type="info"
      :closable="false"
      show-icon
      :title="`继续修复执行中 · 任务 #${reworkingId} · 已用时 ${reworkElapsed} 秒`"
    >
      <template #default>沿用上一轮 AI 会话（--resume）在当前本地工作副本继续修改；执行完成后自动刷新任务状态。</template>
    </el-alert>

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
          title="将基于原任务创建续轮任务，保留历史记录；沿用同一 Cursor 会话 --resume 保留上下文，只改本地工作副本，不自动提交或推送。" />
      </el-form>
      <template #footer>
        <el-button @click="reworkVisible = false">取消</el-button>
        <el-button type="warning" :loading="reworkingId !== null" @click="submitRework">开始继续修复</el-button>
      </template>
    </el-dialog>

    <AiChatDrawer ref="chatDrawerRef" />
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, onUnmounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import {
  getTasks, getTask, claimNext, submitResult as apiSubmitResult, reviewTask, reworkTask,
  getModules, getModuleAiConfig, saveModuleAiConfig, getAiProviders
} from '../../../api'
import AdvancedFilter from '../../../components/AdvancedFilter.vue'
import FuzzySearch from '../../../components/FuzzySearch.vue'
import AiChatDrawer from '../../../components/AiChatDrawer.vue'
import { buildFilterParams, TASK_STATUS_OPTIONS } from '../../../config/listFilters'
import { useListDesign } from '../../../hooks/useListDesign'
import type { AiProvider, FixResult, FixTask, ProjectModule } from '../../../types'
import { formatDateTime } from '../../../utils'
import { userState } from '../../../store/user'

const statusLabels: Record<string, string> = Object.fromEntries(
  TASK_STATUS_OPTIONS.map(s => [s.value, s.label])
)

const { settings, columns, filters, filterSettings, fuzzySettings } = useListDesign('tasks')

const filterValues = ref<Record<string, unknown>>({})
const fuzzyKeyword = ref('')

const tasks = ref<FixTask[]>([])
const loading = ref(false)
const claiming = ref(false)
const detailVisible = ref(false)
const resultVisible = ref(false)
const reviewVisible = ref(false)
const detail = ref<{ task: FixTask; result: FixResult | null } | null>(null)
const currentTask = ref<FixTask | null>(null)
const resultForm = reactive({
  testPassed: true,
  testSummary: '',
  changedFiles: '',
  commitList: '',
  errorMessage: ''
})
const reviewForm = reactive({ approved: true, comment: '' })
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
const reworkElapsed = ref(0)
let reworkTimer: ReturnType<typeof setInterval> | null = null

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
  reworkElapsed.value = 0
  const startedAt = Date.now()
  reworkTimer = setInterval(() => {
    reworkElapsed.value = Math.floor((Date.now() - startedAt) / 1000)
  }, 1000)
  try {
    const res = await reworkTask(sourceId, {
      comment: reworkForm.comment.trim() || '上一轮修复未通过，请继续修正',
      acceptance: reworkForm.acceptance.split('\n').map(s => s.trim()).filter(Boolean)
    })
    reworkVisible.value = false
    if (res.data?.execSucceeded || res.data?.testPassed) {
      ElMessage.success(`继续修复完成：${res.data.message}`)
    } else {
      ElMessage.warning(res.data?.message || '继续修复已执行，需人工复核')
    }
    await load()
    if (res.data?.task?.id) {
      openChat(res.data.task)
    }
  } catch (e: unknown) {
    const err = e as { response?: { data?: { message?: string } }; message?: string }
    ElMessage.error(err.response?.data?.message || err.message || '继续修复失败')
  } finally {
    if (reworkTimer !== null) {
      clearInterval(reworkTimer)
      reworkTimer = null
    }
    reworkingId.value = null
  }
}

function openChat(task: FixTask) {
  chatDrawerRef.value?.open(task.id, task.chatId)
}

function statusType(s: string): 'info' | 'primary' | 'success' | 'warning' | 'danger' {
  const map: Record<string, 'info' | 'primary' | 'success' | 'warning' | 'danger'> = {
    CREATED: 'info', ASSIGNED: 'warning', FIXING: 'primary',
    REVIEWING: 'success', LOCAL_FIXED: 'success', FIXED: 'success', FAILED: 'danger', PENDING: 'info'
  }
  return map[s] || 'info'
}

function statusLabel(s: string) {
  return statusLabels[s] || s || '-'
}

function onFuzzySearch(keyword: string) {
  fuzzyKeyword.value = keyword
  load()
}

async function load() {
  loading.value = true
  try {
    const res = await getTasks({ ...buildFilterParams(filterValues.value), keyword: fuzzyKeyword.value })
    tasks.value = res.data || []
  } finally {
    loading.value = false
  }
}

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
  const res = await getTask(task.id)
  detail.value = res.data
  detailVisible.value = true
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

function openReview(task: FixTask) {
  currentTask.value = task
  reviewForm.approved = true
  reviewForm.comment = ''
  reviewVisible.value = true
}

async function submitReview() {
  if (!currentTask.value) return
  await reviewTask(currentTask.value.id, { ...reviewForm })
  ElMessage.success('复核已提交')
  reviewVisible.value = false
  await load()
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

onUnmounted(() => {
  if (reworkTimer !== null) clearInterval(reworkTimer)
})
</script>

<style scoped>
h4 { margin: 18px 0 8px; }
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
.rework-running { margin-bottom: 12px; }
</style>
