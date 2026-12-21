<template>
  <div class="page-card">
    <el-tabs v-model="activeTab" @tab-change="onTabChange">
      <el-tab-pane label="任务列表" name="jobs">
        <FuzzySearch
          v-model="jobKeyword"
          :settings="fuzzySettings"
          :loading="loading"
          @search="loadJobs"
        />
        <div class="toolbar">
          <el-select v-model="jobQuery.status" placeholder="全部状态" clearable style="width: 140px" @change="reloadJobs">
            <el-option label="正常" :value="1" />
            <el-option label="暂停" :value="0" />
          </el-select>
          <el-button v-if="isAdmin" type="success" @click="openCreate">新增任务</el-button>
          <el-button v-if="isAdmin" @click="syncScheduler">同步调度器</el-button>
        </div>

        <el-table :data="jobRows" v-loading="loading" stripe border style="width: 100%">
          <el-table-column prop="id" label="编号" width="80" />
          <el-table-column prop="name" label="任务名称" min-width="160" />
          <el-table-column label="状态" width="100">
            <template #default="{ row }">
              <el-tag :type="row.status === 1 ? 'success' : 'info'" size="small">{{ row.status === 1 ? '正常' : '暂停' }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="handlerName" label="处理器" width="180" />
          <el-table-column prop="handlerParam" label="参数" width="140" show-overflow-tooltip />
          <el-table-column prop="cronExpression" label="CRON" width="170" />
          <el-table-column label="重试" width="100">
            <template #default="{ row }">{{ row.retryCount }} 次 / {{ row.retryInterval }}ms</template>
          </el-table-column>
          <el-table-column label="操作" width="320" min-width="280" fixed="right" class-name="col-actions">
            <template #default="{ row }">
              <div v-if="isAdmin" class="table-actions">
                <el-button link type="primary" @click="openEdit(row as JobInfo)">编辑</el-button>
                <el-button link :type="row.status === 1 ? 'warning' : 'success'" @click="toggleStatus(row as JobInfo)">
                  {{ row.status === 1 ? '暂停' : '开启' }}
                </el-button>
                <el-button link type="primary" @click="runOnce(row as JobInfo)">执行一次</el-button>
                <el-button link type="info" @click="showNext(row as JobInfo)">下次执行</el-button>
                <el-button link type="danger" @click="removeJob(row as JobInfo)">删除</el-button>
              </div>
              <div v-else class="table-actions">
                <el-button link type="primary" @click="openLogs(row as JobInfo)">执行日志</el-button>
              </div>
            </template>
          </el-table-column>
        </el-table>
        <div class="pager">
          <el-pagination background layout="total, sizes, prev, pager, next" :total="jobTotal"
            v-model:current-page="jobQuery.pageNum" v-model:page-size="jobQuery.pageSize"
            :page-sizes="[10, 20, 50]" @current-change="loadJobs" @size-change="loadJobs" />
        </div>
      </el-tab-pane>

      <el-tab-pane label="调度日志" name="logs">
        <FuzzySearch
          v-model="logKeyword"
          :settings="fuzzySettings"
          :loading="loading"
          @search="loadLogs"
        />
        <div class="toolbar">
          <el-select v-model="logQuery.jobId" placeholder="全部任务" clearable filterable style="width: 200px" @change="reloadLogs">
            <el-option v-for="job in jobRows" :key="job.id" :label="job.name" :value="job.id!" />
          </el-select>
          <el-select v-model="logQuery.status" placeholder="全部结果" clearable style="width: 140px" @change="reloadLogs">
            <el-option label="成功" :value="1" />
            <el-option label="失败" :value="0" />
          </el-select>
        </div>
        <el-table :data="logRows" v-loading="loading" stripe border style="width: 100%">
          <el-table-column prop="id" label="编号" width="80" />
          <el-table-column prop="jobId" label="任务" width="100" />
          <el-table-column prop="handlerName" label="处理器" width="180" />
          <el-table-column label="结果" width="100">
            <template #default="{ row }">
              <el-tag :type="row.status === 1 ? 'success' : 'danger'" size="small">{{ row.status === 1 ? '成功' : '失败' }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="duration" label="耗时(ms)" width="110" />
          <el-table-column prop="beginTime" label="开始时间" width="180" />
          <el-table-column prop="result" label="执行结果" min-width="300" show-overflow-tooltip />
        </el-table>
        <div class="pager">
          <el-pagination background layout="total, sizes, prev, pager, next" :total="logTotal"
            v-model:current-page="logQuery.pageNum" v-model:page-size="logQuery.pageSize"
            :page-sizes="[10, 20, 50]" @current-change="loadLogs" @size-change="loadLogs" />
        </div>
      </el-tab-pane>
    </el-tabs>

    <el-dialog v-model="formDialog" :title="form.id ? '编辑定时任务' : '新增定时任务'" width="600px">
      <el-form :model="form" label-width="110px">
        <el-form-item label="任务名称" required><el-input v-model="form.name" /></el-form-item>
        <el-form-item label="处理器" required>
          <el-select v-model="form.handlerName" filterable allow-create placeholder="选择或输入处理器名称" style="width: 100%">
            <el-option v-for="handler in handlers" :key="handler" :label="handler" :value="handler" />
          </el-select>
        </el-form-item>
        <el-form-item label="CRON 表达式" required>
          <el-input v-model="form.cronExpression" placeholder="例如 0 0/15 * * * ?" />
        </el-form-item>
        <el-form-item label="处理器参数"><el-input v-model="form.handlerParam" /></el-form-item>
        <el-form-item label="重试次数"><el-input-number v-model="form.retryCount" :min="0" :max="10" /></el-form-item>
        <el-form-item label="重试间隔(ms)"><el-input-number v-model="form.retryInterval" :min="0" :step="500" /></el-form-item>
        <el-form-item label="监控超时(ms)"><el-input-number v-model="form.monitorTimeout" :min="0" :step="1000" /></el-form-item>
        <el-form-item label="状态">
          <el-switch v-model="form.status" :active-value="1" :inactive-value="0" active-text="正常" inactive-text="暂停" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="formDialog = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="save">保存</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="nextDialog" title="接下来 5 次执行时间" width="480px">
      <ol class="next-list">
        <li v-for="(time, index) in nextTimes" :key="index">{{ time }}</li>
      </ol>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import type { JobInfo, JobLog, JobLogQuery, PageQuery } from '../../types'
import {
  deleteJob, jobHandlers, nextJobTimes, pageJobLogs, pageJobs, saveJob,
  syncJobs, triggerJob, updateJobStatus
} from '../../api'
import FuzzySearch from '../../components/FuzzySearch.vue'
import { globalFuzzyConfig } from '../../store/theme'
import { userState } from '../../store/user'

const fuzzySettings = computed(() => globalFuzzyConfig())
const isAdmin = computed(() => userState.user?.role === 'admin')
const activeTab = ref('jobs')
const loading = ref(false)
const saving = ref(false)

const jobKeyword = ref('')
const logKeyword = ref('')
const jobRows = ref<JobInfo[]>([])
const logRows = ref<JobLog[]>([])
const jobTotal = ref(0)
const logTotal = ref(0)
const handlers = ref<string[]>([])
const nextTimes = ref<string[]>([])
const nextDialog = ref(false)

const jobQuery = reactive<PageQuery & { status?: number }>({ pageNum: 1, pageSize: 10, keyword: '', status: undefined })
const logQuery = reactive<JobLogQuery>({ pageNum: 1, pageSize: 10, keyword: '', jobId: undefined, status: undefined })
const formDialog = ref(false)
const form = reactive<JobInfo>({
  name: '', status: 1, handlerName: '', handlerParam: '',
  cronExpression: '0 0/15 * * * ?', retryCount: 0, retryInterval: 0
})

function loadJobs() {
  loading.value = true
  pageJobs({ ...jobQuery, keyword: jobKeyword.value }).then(r => {
    jobRows.value = r.data.records || []
    jobTotal.value = r.data.total || 0
  }).finally(() => { loading.value = false })
}

function reloadJobs() {
  jobQuery.pageNum = 1
  loadJobs()
}

function loadLogs() {
  loading.value = true
  pageJobLogs({ ...logQuery, keyword: logKeyword.value }).then(r => {
    logRows.value = r.data.records || []
    logTotal.value = r.data.total || 0
  }).finally(() => { loading.value = false })
}

function reloadLogs() {
  logQuery.pageNum = 1
  loadLogs()
}

function onTabChange(name: string | number) {
  if (name === 'jobs') loadJobs()
  if (name === 'logs') loadLogs()
}

function openCreate() {
  Object.assign(form, {
    id: undefined, name: '', status: 1, handlerName: handlers.value[0] || 'demoJob',
    handlerParam: '', cronExpression: '0 0/15 * * * ?', retryCount: 0, retryInterval: 0, monitorTimeout: undefined
  })
  formDialog.value = true
}

function openEdit(row: JobInfo) {
  Object.assign(form, row)
  formDialog.value = true
}

async function save() {
  saving.value = true
  try {
    const payload: JobInfo = { ...form }
    await saveJob(payload)
    ElMessage.success('任务已保存')
    formDialog.value = false
    loadJobs()
  } finally {
    saving.value = false
  }
}

async function toggleStatus(row: JobInfo) {
  const next = row.status === 1 ? 0 : 1
  await updateJobStatus(row.id!, next)
  ElMessage.success(next === 1 ? '任务已开启' : '任务已暂停')
  loadJobs()
}

async function runOnce(row: JobInfo) {
  await ElMessageBox.confirm(`确认立即执行「${row.name}」？`, '提示', { type: 'warning' })
  const result = await triggerJob(row.id!)
  ElMessage.success(result.data || '执行完成')
  loadJobs()
  loadLogs()
}

async function showNext(row: JobInfo) {
  const res = await nextJobTimes(row.id!, 5)
  nextTimes.value = (res.data || []).map(item => String(item).replace('T', ' ').slice(0, 19))
  nextDialog.value = true
}

async function removeJob(row: JobInfo) {
  await ElMessageBox.confirm(`确认删除任务「${row.name}」？执行日志也会一并删除。`, '提示', { type: 'warning' })
  await deleteJob(row.id!)
  ElMessage.success('已删除')
  loadJobs()
}

async function syncScheduler() {
  await syncJobs()
  ElMessage.success('调度器已按数据库任务重新加载')
}

function openLogs(row: JobInfo) {
  logQuery.jobId = row.id!
  activeTab.value = 'logs'
  loadLogs()
}

onMounted(() => {
  loadJobs()
  jobHandlers().then(r => { handlers.value = r.data || [] }).catch(() => { handlers.value = [] })
})
</script>

<style scoped>
.toolbar {
  display: flex;
  gap: 8px;
  align-items: center;
  margin-bottom: 14px;
  flex-wrap: wrap;
}
.pager {
  display: flex;
  justify-content: flex-end;
  margin-top: 14px;
}
.next-list {
  padding-left: 22px;
  line-height: 2;
}
</style>
