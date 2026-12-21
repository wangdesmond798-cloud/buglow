<template>
  <div class="page-card">
    <h3>问题记录系统连接</h3>
    <el-alert type="info" :closable="false" show-icon>
      优先使用每个项目自己配置的「问题记录地址 / 账号 / 密码」；未填写时回退到后端全局环境变量
      ZENTAO_BASE_URL、ZENTAO_ACCOUNT、ZENTAO_PASSWORD。修改项目凭证后无需重启后端。
    </el-alert>
    <el-alert type="warning" :closable="false" show-icon style="margin-top: 8px">
      「问题记录地址」请填禅道根地址（如 http://10.10.7.161/zentao），不要填具体的 bug 列表页或详情页地址；后端会在根地址后自动拼接 REST 接口路径。
    </el-alert>

    <h3>项目配置</h3>
    <div class="toolbar">
      <el-button v-if="canManage" type="primary" @click="openModule()">新增项目</el-button>
      <span class="muted">一个项目对应一个禅道产品；负责人可新增项目、维护连接配置与项目成员。</span>
    </div>
    <el-table :data="modules" stripe border style="width: 100%">
      <el-table-column prop="id" label="ID" width="70" />
      <el-table-column prop="code" label="编码" width="110" />
      <el-table-column prop="name" label="项目名称" min-width="150" />
      <el-table-column prop="owner" label="负责人" width="110" />
      <el-table-column prop="issueUrl" label="问题记录地址" min-width="180">
        <template #default="{ row }">
          <span class="muted">{{ row.issueUrl || '使用全局配置' }}</span>
        </template>
      </el-table-column>
      <el-table-column prop="zentaoProductId" label="产品 ID" width="90" />
      <el-table-column label="状态" width="90">
        <template #default="{ row }">
          <el-tag :type="row.enabled === 1 ? 'success' : 'info'" size="small">{{ row.enabled === 1 ? '启用' : '停用' }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column v-if="canManage" label="操作" width="90">
        <template #default="{ row }">
          <el-button link type="primary" @click="openModule(row as ProjectModule)">编辑</el-button>
        </template>
      </el-table-column>
    </el-table>

    <h3>最近同步日志</h3>
    <el-table :data="logs" stripe border style="width: 100%">
      <el-table-column prop="startedAt" label="开始时间" width="180" />
      <el-table-column prop="finishedAt" label="结束时间" width="180" />
      <el-table-column prop="fetched" label="拉取" width="90" />
      <el-table-column prop="inserted" label="新增" width="90" />
      <el-table-column prop="updatedCount" label="更新" width="90" />
      <el-table-column prop="error" label="错误" min-width="200" />
    </el-table>
    <el-empty v-if="!logs.length" description="暂无同步日志" :image-size="60" />

    <el-dialog v-model="moduleVisible" :title="form.id ? '编辑项目' : '新增项目'" width="760px">
      <el-tabs v-model="activeTab">
        <el-tab-pane label="基础信息" name="base">
          <el-form label-width="110px">
            <el-form-item label="编码" required><el-input v-model="form.code" placeholder="如 ORDER" /></el-form-item>
            <el-form-item label="项目名称" required><el-input v-model="form.name" /></el-form-item>
            <el-form-item label="同步维度">
              <el-radio-group v-model="form.sourceType">
                <el-radio value="product">按产品</el-radio>
                <el-radio value="project">按项目</el-radio>
              </el-radio-group>
              <div class="form-hint">禅道 bug 挂在产品下选「按产品」；挂在项目/执行下（产品维度查不到）选「按项目」。</div>
            </el-form-item>
            <el-form-item :label="form.sourceType === 'project' ? '禅道项目 ID' : '禅道产品 ID'">
              <el-input-number v-model="form.zentaoProductId" :min="1" />
            </el-form-item>
            <el-form-item label="负责人"><el-input v-model="form.owner" placeholder="留空则取当前用户" /></el-form-item>
            <el-form-item label="描述"><el-input v-model="form.description" type="textarea" :rows="2" /></el-form-item>
            <el-form-item label="启用"><el-switch v-model="enabled" /></el-form-item>
          </el-form>
        </el-tab-pane>
        <el-tab-pane label="问题记录连接" name="connection">
          <el-form label-width="110px">
            <el-form-item label="问题记录地址">
              <el-input v-model="credential.issueUrl" placeholder="如 https://zentao.example.com" />
            </el-form-item>
            <el-form-item label="账号"><el-input v-model="credential.issueAccount" autocomplete="off" /></el-form-item>
            <el-form-item label="密码">
              <el-input v-model="credential.issuePassword" type="password" show-password autocomplete="new-password"
                :placeholder="form.id ? '留空表示不修改密码' : '问题记录系统密码'" />
            </el-form-item>
            <el-form-item label="扩展配置">
              <el-input v-model="credential.configJson" type="textarea" :rows="3"
                placeholder='其他扩展配置 JSON（可选）' />
            </el-form-item>
          </el-form>
          <div class="form-hint">密码加密存储；地址、账号、密码仅项目负责人和管理员可查看。</div>
        </el-tab-pane>
        <el-tab-pane label="代码仓库" name="repo">
          <el-form label-width="110px">
            <el-form-item label="仓库地址">
              <el-input v-model="credential.repo" placeholder="如 team/order-service 或 https://git.example.com/team/order-service.git" />
            </el-form-item>
            <el-form-item label="默认基准分支">
              <el-input v-model="credential.defaultBranch" placeholder="如 main / master，留空默认 main" />
            </el-form-item>
            <el-form-item label="本地工作副本">
              <el-input v-model="credential.localPath" placeholder="如 F:\BUGFLOW 或 /home/me/bugflow" />
            </el-form-item>
            <el-form-item>
              <el-button v-if="form.id" :loading="testingRepo" @click="testLocalRepo">测试连接</el-button>
              <span v-if="repoTest.message" class="repo-test" :class="repoTest.connected ? 'ok' : 'bad'">
                {{ repoTest.message }}
                <template v-if="repoTest.connected">
                  · 当前分支 {{ repoTest.branch || '-' }}
                  <template v-if="repoTest.remote"> · {{ repoTest.remote }}</template>
                </template>
              </span>
            </el-form-item>
          </el-form>
          <div class="form-hint">
            此处是项目级配置。创建修复任务时后端自动按缺陷所属项目读取仓库、基准分支与本机工作副本路径；AI 执行器启用后会以该目录作为工作目录。只保存配置不会自动拉取代码或修改代码。
          </div>
        </el-tab-pane>
        <el-tab-pane v-if="form.id" label="项目成员" name="members">
          <div class="form-hint">负责人固定保留，只能调整普通成员；成员可在「我的项目」中看到该项目。</div>
          <el-transfer
            v-model="transferValue"
            :data="candidateOptions"
            :titles="['候选人员', '项目成员']"
            filterable
            filter-placeholder="搜索账号或昵称"
            style="width: 100%"
          />
        </el-tab-pane>
      </el-tabs>
      <template #footer>
        <el-button @click="moduleVisible = false">关闭</el-button>
        <el-button v-if="canManage" type="primary" :loading="saving" @click="submitModule">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage } from 'element-plus'
import {
  getModulesForEdit, getSyncLogs, saveModule, getProjectCredentials,
  getProjectMembers, saveProjectMembers, listCandidateUsers, testRepoConnection
} from '../../../api'
import type { ProjectCredential, ProjectMemberVO, ProjectModule, RepoTestResult, SyncLog, SysUser } from '../../../types'
import { userState } from '../../../store/user'

const canManage = computed(() => ['admin', 'manager'].includes(userState.user?.role || ''))
const route = useRoute()

const modules = ref<ProjectModule[]>([])
const logs = ref<SyncLog[]>([])
const candidateUsers = ref<SysUser[]>([])
const members = ref<ProjectMemberVO[]>([])
const transferValue = ref<number[]>([])
const moduleVisible = ref(false)
const activeTab = ref('base')
const enabled = ref(true)
const saving = ref(false)
const testingRepo = ref(false)
const repoTest = reactive<RepoTestResult>({ connected: false })

const emptyForm = (): ProjectModule => ({
  id: 0, code: '', name: '', description: '', deptId: undefined,
  zentaoProductId: 1, sourceType: 'product', owner: '', enabled: 1, issueUrl: '', issueAccount: '', configJson: '',
  repo: '', defaultBranch: '', localPath: ''
})

const form = reactive<ProjectModule>(emptyForm())
const credential = reactive<ProjectCredential>({
  moduleId: 0, issueUrl: '', issueAccount: '', issuePassword: '', configJson: '',
  repo: '', defaultBranch: '', localPath: ''
})

const candidateOptions = computed(() => candidateUsers.value.map(user => ({
  key: user.id!,
  label: `${user.nickname || user.username}（${user.username}）`,
  disabled: members.value.some(m => m.userId === user.id && m.role === 'OWNER')
})))

async function load() {
  const [moduleRes, logRes] = await Promise.all([getModulesForEdit(), getSyncLogs()])
  modules.value = moduleRes.data || []
  logs.value = logRes.data || []
  if (canManage.value) {
    const userRes = await listCandidateUsers()
    candidateUsers.value = userRes.data || []
  }
}

async function openModule(module?: ProjectModule) {
  Object.assign(form, emptyForm(), module || {})
  if (!form.sourceType) form.sourceType = 'product'
  enabled.value = (module?.enabled ?? 1) === 1
  activeTab.value = 'base'
  Object.assign(credential, {
    moduleId: module?.id || 0,
    issueUrl: module?.issueUrl || '',
    issueAccount: module?.issueAccount || '',
    issuePassword: '',
    configJson: module?.configJson || '',
    repo: module?.repo || '',
    defaultBranch: module?.defaultBranch || '',
    localPath: module?.localPath || ''
  })
  Object.assign(repoTest, { connected: false, message: undefined, branch: undefined, remote: undefined, localPath: undefined })
  members.value = []
  transferValue.value = []
  if (module?.id) {
    const [credRes, memberRes] = await Promise.all([
      getProjectCredentials(module.id), getProjectMembers(module.id)
    ])
    Object.assign(credential, credRes.data || {})
    members.value = memberRes.data || []
    transferValue.value = members.value.map(m => m.userId)
  }
  moduleVisible.value = true
}

async function testLocalRepo() {
  if (!form.id) return
  if (!credential.localPath || !credential.localPath.trim()) {
    ElMessage.warning('请先填写本地工作副本路径')
    return
  }
  testingRepo.value = true
  try {
    const res = await testRepoConnection(form.id, {
      repo: credential.repo,
      localPath: credential.localPath,
      defaultBranch: credential.defaultBranch
    })
    Object.assign(repoTest, res.data || { connected: false })
    if (res.data?.connected) {
      ElMessage.success('本地仓库连接成功')
    } else {
      ElMessage.warning(res.data?.message || '本地仓库连接失败')
    }
  } catch (e: unknown) {
    const message = e instanceof Error ? e.message : '连接失败'
    Object.assign(repoTest, { connected: false, message })
  } finally {
    testingRepo.value = false
  }
}

async function submitModule() {
  if (!form.code.trim() || !form.name.trim()) {
    ElMessage.warning('请填写项目编码和名称')
    return
  }
  saving.value = true
  try {
    const saved = await saveModule({
      ...form,
      enabled: enabled.value ? 1 : 0,
      issueUrl: credential.issueUrl,
      issueAccount: credential.issueAccount,
      issuePassword: credential.issuePassword,
      configJson: credential.configJson,
      repo: credential.repo,
      defaultBranch: credential.defaultBranch,
      localPath: credential.localPath
    })
    if (form.id && saved.data?.id) {
      await saveProjectMembers(saved.data.id, transferValue.value)
    }
    ElMessage.success('已保存')
    moduleVisible.value = false
    await load()
  } finally {
    saving.value = false
  }
}

onMounted(async () => {
  await load()
  // 从缺陷页「去配置」跳转过来时，自动打开对应项目的代码仓库页签
  const moduleId = Number(route.query.moduleId)
  if (moduleId && canManage.value) {
    const target = modules.value.find(m => m.id === moduleId)
    if (target) {
      await openModule(target)
      activeTab.value = 'repo'
    }
  }
})
</script>

<style scoped>
h3 { margin: 4px 0 14px; }
.muted { color: #94a3b8; font-size: 12px; }
.form-hint { color: #94a3b8; font-size: 12px; margin: 4px 0 10px; }
.repo-test { margin-left: 12px; font-size: 12px; }
.repo-test.ok { color: #16a34a; }
.repo-test.bad { color: #dc2626; }
</style>
