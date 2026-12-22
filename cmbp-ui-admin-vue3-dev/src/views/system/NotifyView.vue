<template>
  <div class="page-card">
    <el-tabs v-model="activeTab" @tab-change="onTabChange">
      <el-tab-pane label="我的消息" name="my">
        <FuzzySearch
          v-model="myKeyword"
          :settings="fuzzySettings"
          :loading="loading"
          @search="loadMy"
        />
        <div class="toolbar">
          <el-select v-model="myQuery.readStatus" placeholder="全部状态" clearable style="width: 140px" @change="reloadMy">
            <el-option label="未读" :value="0" />
            <el-option label="已读" :value="1" />
          </el-select>
          <el-button :loading="loading" @click="markAll">全部标为已读</el-button>
        </div>

        <el-table :data="myRows" v-loading="loading" stripe border style="width: 100%">
          <el-table-column prop="id" label="编号" width="80" />
          <el-table-column prop="templateNickname" label="发送人" width="120" />
          <el-table-column prop="templateContent" label="消息内容" min-width="320" show-overflow-tooltip />
          <el-table-column label="类型" width="110">
            <template #default="{ row }"><el-tag size="small" effect="plain">{{ typeLabel(row.templateType) }}</el-tag></template>
          </el-table-column>
          <el-table-column label="状态" width="90">
            <template #default="{ row }">
              <el-tag :type="row.readStatus === 1 ? 'info' : 'danger'" size="small">{{ row.readStatus === 1 ? '已读' : '未读' }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="createdAt" label="时间" width="180" />
          <el-table-column label="操作" width="150" fixed="right">
            <template #default="{ row }">
              <el-button link type="primary" @click="openDetail(row as NotifyMessage)">查看</el-button>
              <el-button v-if="row.readStatus === 0" link type="warning" @click="markOne(row as NotifyMessage)">标为已读</el-button>
            </template>
          </el-table-column>
        </el-table>
        <div class="pager">
          <el-pagination background layout="total, sizes, prev, pager, next" :total="myTotal"
            v-model:current-page="myQuery.pageNum" v-model:page-size="myQuery.pageSize"
            :page-sizes="[10, 20, 50]" @current-change="loadMy" @size-change="loadMy" />
        </div>
      </el-tab-pane>

      <el-tab-pane v-if="isAdmin" label="消息模板" name="templates">
        <FuzzySearch
          v-model="templateKeyword"
          :settings="fuzzySettings"
          :loading="loading"
          @search="loadTemplates"
        />
        <div class="toolbar">
          <el-button type="success" @click="openTemplateCreate">新增模板</el-button>
          <el-button @click="sendDialog = true">发送站内信</el-button>
          <el-button @click="syncHint">同步调度器</el-button>
        </div>
        <el-table :data="templateRows" v-loading="loading" stripe border style="width: 100%">
          <el-table-column prop="id" label="编号" width="80" />
          <el-table-column prop="name" label="模板名称" width="160" />
          <el-table-column prop="code" label="模板编码" width="200" />
          <el-table-column label="类型" width="110">
            <template #default="{ row }"><el-tag size="small" effect="plain">{{ typeLabel(row.type) }}</el-tag></template>
          </el-table-column>
          <el-table-column prop="content" label="内容" min-width="260" show-overflow-tooltip />
          <el-table-column label="状态" width="90">
            <template #default="{ row }">
              <el-tag :type="row.status === 1 ? 'success' : 'danger'" size="small">{{ row.status === 1 ? '启用' : '停用' }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="150" fixed="right">
            <template #default="{ row }">
              <el-button link type="primary" @click="openTemplateEdit(row as NotifyTemplate)">编辑</el-button>
              <el-button link type="danger" @click="removeTemplate(row as NotifyTemplate)">删除</el-button>
            </template>
          </el-table-column>
        </el-table>
        <div class="pager">
          <el-pagination background layout="total, sizes, prev, pager, next" :total="templateTotal"
            v-model:current-page="templateQuery.pageNum" v-model:page-size="templateQuery.pageSize"
            :page-sizes="[10, 20, 50]" @current-change="loadTemplates" @size-change="loadTemplates" />
        </div>
      </el-tab-pane>

      <el-tab-pane v-if="isAdmin" label="全部消息" name="all">
        <FuzzySearch
          v-model="allKeyword"
          :settings="fuzzySettings"
          :loading="loading"
          @search="loadAll"
        />
        <el-table :data="allRows" v-loading="loading" stripe border style="width: 100%">
          <el-table-column prop="id" label="编号" width="80" />
          <el-table-column prop="userId" label="用户" width="100" />
          <el-table-column prop="templateCode" label="模板编码" width="180" />
          <el-table-column prop="templateContent" label="内容" min-width="320" show-overflow-tooltip />
          <el-table-column label="状态" width="90">
            <template #default="{ row }">{{ row.readStatus === 1 ? '已读' : '未读' }}</template>
          </el-table-column>
          <el-table-column prop="createdAt" label="时间" width="180" />
        </el-table>
        <div class="pager">
          <el-pagination background layout="total, sizes, prev, pager, next" :total="allTotal"
            v-model:current-page="allQuery.pageNum" v-model:page-size="allQuery.pageSize"
            :page-sizes="[10, 20, 50]" @current-change="loadAll" @size-change="loadAll" />
        </div>
      </el-tab-pane>
    </el-tabs>

    <el-dialog v-model="detailDialog" title="消息详情" width="560px">
      <div class="detail-row"><span>发送人：</span>{{ detail?.templateNickname || '系统' }}</div>
      <div class="detail-row"><span>模板编码：</span>{{ detail?.templateCode }}</div>
      <div class="detail-row"><span>时间：</span>{{ detail?.createdAt }}</div>
      <div class="detail-content">{{ detail?.templateContent }}</div>
    </el-dialog>

    <el-dialog v-model="templateDialog" :title="templateForm.id ? '编辑模板' : '新增模板'" width="560px">
      <el-form :model="templateForm" label-width="90px">
        <el-form-item label="名称" required><el-input v-model="templateForm.name" /></el-form-item>
        <el-form-item label="编码" required><el-input v-model="templateForm.code" :disabled="!!templateForm.id" /></el-form-item>
        <el-form-item label="类型">
          <el-select v-model="templateForm.type" style="width: 100%">
            <el-option label="系统通知" :value="1" />
            <el-option label="业务提醒" :value="2" />
            <el-option label="公告" :value="3" />
          </el-select>
        </el-form-item>
        <el-form-item label="发送人"><el-input v-model="templateForm.nickname" /></el-form-item>
        <el-form-item label="内容" required>
          <el-input v-model="templateForm.content" type="textarea" :rows="4" placeholder="支持 ${count} 这类占位符" />
        </el-form-item>
        <el-form-item label="状态">
          <el-switch v-model="templateForm.status" :active-value="1" :inactive-value="0" active-text="启用" inactive-text="停用" />
        </el-form-item>
        <el-form-item label="备注"><el-input v-model="templateForm.remark" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="templateDialog = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="saveTemplate">保存</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="sendDialog" title="发送站内信" width="560px">
      <el-form :model="sendForm" label-width="90px">
        <el-form-item label="接收用户" required>
          <el-select v-model="sendForm.userId" filterable placeholder="选择用户" style="width: 100%">
            <el-option v-for="user in users" :key="user.id" :label="`${user.nickname || user.username}（${user.username}）`" :value="user.id!" />
          </el-select>
        </el-form-item>
        <el-form-item label="模板">
          <el-select v-model="sendForm.templateCode" clearable placeholder="可直接填写内容" style="width: 100%">
            <el-option v-for="t in templateRows" :key="t.id" :label="t.name" :value="t.code" />
          </el-select>
        </el-form-item>
        <el-form-item label="内容"><el-input v-model="sendForm.content" type="textarea" :rows="3" placeholder="不使用模板时填写" /></el-form-item>
        <el-form-item label="参数 JSON"><el-input v-model="paramsText" placeholder='例如 {"count": 3}' /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="sendDialog = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="sendMessage">发送</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import type { NotifyMessage, NotifyMessageQuery, NotifySendRequest, NotifyTemplate, PageQuery, SysUser } from '../../types'
import {
  deleteNotifyTemplate, markAllNotifyRead, markNotifyRead, pageMyNotifyMessages,
  pageNotifyMessages, pageNotifyTemplates, pageUsers, saveNotifyTemplate, sendNotify
} from '../../api'
import FuzzySearch from '../../components/FuzzySearch.vue'
import { globalFuzzyConfig } from '../../store/theme'
import { userState } from '../../store/user'

const fuzzySettings = computed(() => globalFuzzyConfig())
const isAdmin = computed(() => userState.user?.role === 'admin')
const activeTab = ref('my')
const loading = ref(false)
const saving = ref(false)

const myKeyword = ref('')
const templateKeyword = ref('')
const allKeyword = ref('')
const myRows = ref<NotifyMessage[]>([])
const templateRows = ref<NotifyTemplate[]>([])
const allRows = ref<NotifyMessage[]>([])
const myTotal = ref(0)
const templateTotal = ref(0)
const allTotal = ref(0)
const users = ref<SysUser[]>([])

const myQuery = reactive<NotifyMessageQuery>({ pageNum: 1, pageSize: 10, keyword: '', readStatus: undefined })
const templateQuery = reactive<PageQuery>({ pageNum: 1, pageSize: 10, keyword: '' })
const allQuery = reactive<NotifyMessageQuery>({ pageNum: 1, pageSize: 10, keyword: '' })

const detailDialog = ref(false)
const detail = ref<NotifyMessage | null>(null)
const templateDialog = ref(false)
const sendDialog = ref(false)
const paramsText = ref('{}')
const templateForm = reactive<NotifyTemplate>({ name: '', code: '', type: 1, nickname: 'BugFlow', content: '', status: 1 })
const sendForm = reactive<NotifySendRequest>({ userId: 0, templateCode: '', content: '', type: 1, params: {} })

function typeLabel(type?: number): string {
  return type === 2 ? '业务提醒' : type === 3 ? '公告' : '系统通知'
}

function loadMy() {
  loading.value = true
  pageMyNotifyMessages({ ...myQuery, keyword: myKeyword.value }).then(r => {
    myRows.value = r.data.records || []
    myTotal.value = r.data.total || 0
  }).finally(() => { loading.value = false })
}

function reloadMy() {
  myQuery.pageNum = 1
  loadMy()
}

function loadTemplates() {
  if (!isAdmin.value) return
  loading.value = true
  pageNotifyTemplates({ ...templateQuery, keyword: templateKeyword.value }).then(r => {
    templateRows.value = r.data.records || []
    templateTotal.value = r.data.total || 0
  }).finally(() => { loading.value = false })
}

function loadAll() {
  if (!isAdmin.value) return
  loading.value = true
  pageNotifyMessages({ ...allQuery, keyword: allKeyword.value }).then(r => {
    allRows.value = r.data.records || []
    allTotal.value = r.data.total || 0
  }).finally(() => { loading.value = false })
}

function onTabChange(name: string | number) {
  if (name === 'my') loadMy()
  if (name === 'templates') loadTemplates()
  if (name === 'all') loadAll()
}

async function markOne(row: NotifyMessage) {
  await markNotifyRead([row.id])
  ElMessage.success('已标记为已读')
  loadMy()
}

async function markAll() {
  await markAllNotifyRead()
  ElMessage.success('已全部标记为已读')
  reloadMy()
}

function openDetail(row: NotifyMessage) {
  detail.value = row
  detailDialog.value = true
  if (row.readStatus === 0) void markNotifyRead([row.id]).then(() => loadMy())
}

function openTemplateCreate() {
  Object.assign(templateForm, { id: undefined, name: '', code: '', type: 1, nickname: 'BugFlow', content: '', status: 1, remark: '' })
  templateDialog.value = true
}

function openTemplateEdit(row: NotifyTemplate) {
  Object.assign(templateForm, row)
  templateDialog.value = true
}

async function saveTemplate() {
  saving.value = true
  try {
    await saveNotifyTemplate({ ...templateForm })
    ElMessage.success('模板已保存')
    templateDialog.value = false
    loadTemplates()
  } finally {
    saving.value = false
  }
}

async function removeTemplate(row: NotifyTemplate) {
  await ElMessageBox.confirm(`确认删除模板 ${row.name}？`, '提示', { type: 'warning' })
  await deleteNotifyTemplate(row.id!)
  ElMessage.success('已删除')
  loadTemplates()
}

function syncHint() {
  ElMessage.info('任务调度器随任务保存自动同步；消息模板保存无需重启')
}

async function sendMessage() {
  try {
    sendForm.params = JSON.parse(paramsText.value || '{}')
  } catch {
    ElMessage.error('参数必须是合法 JSON')
    return
  }
  saving.value = true
  try {
    await sendNotify(sendForm)
    ElMessage.success('消息已发送')
    sendDialog.value = false
  } finally {
    saving.value = false
  }
}

onMounted(() => {
  loadMy()
  if (isAdmin.value) {
    loadTemplates()
    loadAll()
    pageUsers({ pageNum: 1, pageSize: 100 }).then(r => { users.value = r.data.records || [] })
  }
})
</script>

<style scoped>
.toolbar {
  display: flex;
  gap: 8px;
  align-items: center;
  margin-bottom: 14px;
}
.pager {
  display: flex;
  justify-content: flex-end;
  margin-top: 14px;
}
.detail-row {
  margin-bottom: 8px;
  font-size: 13px;
}
.detail-row span {
  color: var(--bf-muted, #94a3b8);
}
.detail-content {
  margin-top: 12px;
  padding: 12px;
  border-radius: var(--bf-radius);
  background: var(--bf-primary-soft, rgba(11, 114, 133, 0.06));
  border: 1px solid var(--bf-border);
  white-space: pre-wrap;
}
</style>
