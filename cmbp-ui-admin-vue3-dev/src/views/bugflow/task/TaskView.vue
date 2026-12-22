<template>
  <div class="page-card">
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
      @search="load"
      @reset="load"
    />

    <div class="toolbar">
      <el-button type="primary" :loading="claiming" @click="claim">领取下一个任务</el-button>
      <el-button @click="load">刷新列表</el-button>
      <el-tag type="info" effect="plain">执行器默认关闭，提交结果用于模拟 Cursor 回传</el-tag>
    </div>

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
        <el-table-column v-if="column.key === 'status'" :label="column.label" :width="column.width">
          <template #default="{ row }">
            <el-tag :type="statusType(row.status)" size="small">{{ row.status }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column v-else-if="column.key === 'actions'" :label="column.label" :width="column.width" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="openDetail(row as FixTask)">详情</el-button>
            <el-button link type="warning" :disabled="row.status !== 'FIXING'" @click="openResult(row as FixTask)">提交结果</el-button>
            <el-button link type="success" :disabled="row.status !== 'REVIEWING'" @click="openReview(row as FixTask)">复核</el-button>
            <el-button
              link type="danger"
              :disabled="!['REVIEWING', 'FAILED', 'PENDING'].includes(row.status) || reworkingTaskId === row.id"
              :loading="reworkingTaskId === row.id"
              @click="openReworkDialog(row as FixTask)"
            >重新修改</el-button>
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
          <el-descriptions-item label="缺陷 ID">{{ detail.task.bugId }}</el-descriptions-item>
          <el-descriptions-item label="状态">{{ detail.task.status }}</el-descriptions-item>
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
        <el-radio :value="true">通过，标记为已修复</el-radio>
        <el-radio :value="false">驳回，重新进入候选池</el-radio>
      </el-radio-group>
      <el-input v-model="reviewForm.comment" type="textarea" :rows="3" placeholder="复核意见" style="margin-top: 16px" />
      <template #footer>
        <el-button @click="reviewVisible = false">取消</el-button>
        <el-button type="primary" @click="submitReview">确认</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="reworkDialogVisible" title="重新修改" width="460px">
      <el-input
        v-model="reworkComment"
        type="textarea"
        :rows="4"
        placeholder="复核意见：上一轮哪里不对，本轮需要改什么"
      />
      <template #footer>
        <el-button @click="reworkDialogVisible = false">取消</el-button>
        <el-button type="warning" :loading="reworkingTaskId !== null" @click="submitRework">开始重新修改</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { getTasks, getTask, claimNext, submitResult as apiSubmitResult, reviewTask, reworkTask } from '../../../api'
import AdvancedFilter from '../../../components/AdvancedFilter.vue'
import FuzzySearch from '../../../components/FuzzySearch.vue'
import { buildFilterParams } from '../../../config/listFilters'
import { useListDesign } from '../../../hooks/useListDesign'
import type { FixResult, FixTask } from '../../../types'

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
const reworkDialogVisible = ref(false)
const reworkComment = ref('')
const reworkingTaskId = ref<number | null>(null)

function statusType(s: string): 'info' | 'primary' | 'success' | 'warning' | 'danger' {
  const map: Record<string, 'info' | 'primary' | 'success' | 'warning' | 'danger'> = {
    CREATED: 'info', ASSIGNED: 'warning', FIXING: 'primary',
    REVIEWING: 'warning', FIXED: 'success', FAILED: 'danger', PENDING: 'info'
  }
  return map[s] || 'info'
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

function openReworkDialog(task: FixTask) {
  currentTask.value = task
  reworkComment.value = ''
  reworkDialogVisible.value = true
}

async function submitRework() {
  if (!currentTask.value || reworkingTaskId.value !== null) return
  reworkingTaskId.value = currentTask.value.id
  try {
    const res = await reworkTask(currentTask.value.id, {
      comment: reworkComment.value.trim() || '人工复核未通过，需重新修改'
    })
    ElMessage.success(`重新修改已启动，新任务 #${res.data.task.id}`)
    reworkDialogVisible.value = false
    await load()
  } catch (e: unknown) {
    const err = e as { response?: { data?: { message?: string } }; message?: string }
    ElMessage.error(err.response?.data?.message || err.message || '重新修改失败')
  } finally {
    reworkingTaskId.value = null
  }
}

onMounted(load)
</script>

<style scoped>
h4 { margin: 18px 0 8px; }
</style>
