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
            此处是项目级默认工作副本路径。本机后端未设置环境变量 <code>BUGFLOW_LOCAL_PATH</code> 时使用该目录。只保存配置不会自动拉取代码或修改代码。
          </div>

          <el-divider content-position="left">我的本机执行位置（由本机后端配置决定）</el-divider>
          <el-alert type="info" :closable="false" show-icon
            title="你和同事各在本机运行后端与 Cursor，仅数据库在服务器共享。每人本机路径写在自己电脑的后端环境变量 BUGFLOW_LOCAL_PATH 中，不写入共享数据库，因此两人可同时修复各自本地副本而互不覆盖。" />
          <el-form label-width="110px" style="margin-top: 10px">
            <el-form-item label="当前本机目录">
              <el-tag v-if="myWs?.localPath" type="success" size="small">{{ myWs.localPath }}</el-tag>
              <el-tag v-else type="warning" size="small">未配置</el-tag>
              <el-tag v-if="myWs?.source === 'env'" type="primary" size="small" effect="plain" style="margin-left: 6px">来自 BUGFLOW_LOCAL_PATH</el-tag>
              <el-tag v-else-if="myWs?.source === 'project'" size="small" effect="plain" style="margin-left: 6px">项目默认路径</el-tag>
              <el-button link type="primary" style="margin-left: 8px" @click="loadMyWorkspace">刷新</el-button>
            </el-form-item>
          </el-form>
          <div v-if="form.id" class="form-hint agent-cmd">
            <div>修改本机目录：在自己电脑的后端启动环境中设置 <code>BUGFLOW_LOCAL_PATH=D:\NFProject\NF-RDPM</code>（或在本地 <code>application-local.yml</code> 中配置 <code>ai.cursor.local-path</code>），然后重启<strong>本机后端</strong>即可生效。无需运行任何代理程序。</div>
          </div>
        </el-tab-pane>
        <el-tab-pane v-if="form.id" label="AI 与说明书" name="ai">
          <div class="ai-layout">
            <div class="ai-panel">
              <h4>项目说明书</h4>
              <p class="form-hint">AI 执行一键修复、继续修复与对话追问时都会读取并严格遵守以下说明，例如：不允许修改公共类、不允许直接修改数据库。</p>
              <el-input
                v-model="aiConfig.agentInstructions"
                type="textarea"
                :rows="9"
                :disabled="!canManage"
                placeholder="不允许修改公共类&#10;不允许直接修改数据库"
              />
              <div class="ai-panel-actions">
                <el-button v-if="canManage" type="primary" :loading="savingAi" @click="saveProjectAi">保存说明书</el-button>
              </div>
            </div>
            <div class="ai-panel">
              <h4>AI 热切换</h4>
              <p class="form-hint">改这里即可换 Provider，保存后无需重启本机后端，下一轮「一键修复 / 继续修复」就会用新的 Provider。选择 Orca ADE 时，所有缺陷统一由 Orca 统筹隔离工作树，由 Codex 无头决策者按缺陷特征从 <code>agentPool</code> 判断执行 Agent，并在工作树内以该 Agent 的无头 CLI 执行；额度/积分不足会自动冷却并切换候选 Agent。需本机已启动 Orca 桌面端（未注册到 PATH 时会自动探测安装目录自带 CLI），且项目仓库已在 Orca 中登记（或通过 <code>ORCA_REPO</code> 指定）。</p>
              <el-alert type="info" :closable="false" show-icon class="ai-current">
                当前默认 AI：<strong>{{ currentProviderLabel }}</strong>
              </el-alert>
              <el-form label-width="90px" style="margin-top: 12px">
                <el-form-item label="选择 Provider">
                  <el-select v-model="aiConfig.defaultProvider" :disabled="!canManage" clearable placeholder="使用全局默认" style="width: 100%">
                    <el-option
                      v-for="p in enabledProviders"
                      :key="p.code"
                      :label="`${p.name}（${p.code}）`"
                      :value="p.code"
                    />
                  </el-select>
                </el-form-item>
                <el-form-item>
                  <el-button v-if="canManage" type="primary" :loading="savingAi" @click="saveProjectAi">设为该项目默认 AI</el-button>
                </el-form-item>
              </el-form>
              <p class="form-hint">若列表为空，请执行 <code>sql/patch_ai_console.sql</code> 初始化 AI Provider；本项目成员的本地工作副本路径仍由各自电脑的 <code>BUGFLOW_LOCAL_PATH</code> 决定。</p>
            </div>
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
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  getModulesForEdit, getSyncLogs, saveModule, getProjectCredentials,
  getProjectMembers, saveProjectMembers, listCandidateUsers, testRepoConnection,
  getLocalWorkspace, getAiProviders, saveModuleAiConfig
} from '../../../api'
import type { AiProvider, LocalWorkspaceVO, ProjectCredential, ProjectMemberVO, ProjectModule, RepoTestResult, SyncLog, SysUser } from '../../../types'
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
const myWs = ref<LocalWorkspaceVO | null>(null)
const providers = ref<AiProvider[]>([])
const savingAi = ref(false)
const aiConfig = reactive({ agentInstructions: '', defaultProvider: '' })
const enabledProviders = computed(() => providers.value.filter(p => p.enabled === 1))
const currentProviderLabel = computed(() => {
  const code = aiConfig.defaultProvider
  if (!code) return '全局默认（Cursor Agent）'
  const found = providers.value.find(p => p.code === code)
  return found ? `${found.name}（${code}）` : code
})

async function loadMyWorkspace() {
  if (!form.id) {
    myWs.value = null
    return
  }
  try {
    const res = await getLocalWorkspace(form.id)
    myWs.value = res.data || null
  } catch {
    myWs.value = null
  }
}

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
  aiConfig.agentInstructions = module?.agentInstructions || credential.agentInstructions || ''
  aiConfig.defaultProvider = module?.defaultProvider || credential.defaultProvider || ''
  moduleVisible.value = true
  await Promise.all([loadMyWorkspace(), loadProviders()])
}

async function loadProviders() {
  try {
    const res = await getAiProviders()
    providers.value = res.data || []
  } catch {
    providers.value = []
  }
}

async function saveProjectAi() {
  if (!form.id) return
  savingAi.value = true
  try {
    await saveModuleAiConfig(form.id, {
      agentInstructions: aiConfig.agentInstructions.trim(),
      defaultProvider: aiConfig.defaultProvider || undefined
    })
    credential.agentInstructions = aiConfig.agentInstructions.trim()
    credential.defaultProvider = aiConfig.defaultProvider || undefined
    ElMessage.success('项目 AI 配置已保存，下一轮修复即刻生效')
    await load()
  } catch (e: unknown) {
    const err = e as { response?: { data?: { message?: string } }; message?: string }
    ElMessage.error(err.response?.data?.message || err.message || '保存失败')
  } finally {
    savingAi.value = false
  }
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
      localPath: credential.localPath,
      agentInstructions: aiConfig.agentInstructions.trim(),
      defaultProvider: aiConfig.defaultProvider || undefined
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
  if (moduleId) {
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
.agent-cmd { line-height: 1.8; }
.agent-warn { margin-top: 6px; color: #fbbf24; }
.agent-warn code { color: #fde68a; }
.agent-cmd code {
  display: block;
  margin: 6px 0;
  padding: 8px 10px;
  border-radius: 6px;
  background: rgba(15, 23, 42, 0.55);
  color: #c7d2fe;
  font-size: 11px;
  word-break: break-all;
  white-space: pre-wrap;
}
.ai-layout {
  display: grid;
  grid-template-columns: 1.15fr 1fr;
  gap: 16px;
  align-items: start;
}
@media (max-width: 860px) {
  .ai-layout { grid-template-columns: 1fr; }
}
.ai-panel {
  padding: 16px;
  border-radius: calc(var(--bf-radius, 8px) + 2px);
  background: color-mix(in srgb, var(--bf-primary) 4%, var(--bf-card-bg, #151e2e));
  border: 1px solid color-mix(in srgb, var(--bf-primary) 16%, var(--bf-border, #e2e8f0));
}
.ai-panel h4 {
  margin: 0 0 8px;
  color: var(--bf-text, #0f172a);
  font-size: 15px;
}
.ai-panel-actions {
  display: flex;
  justify-content: flex-end;
  margin-top: 12px;
}
.ai-current strong { color: var(--bf-primary, #0b7285); }
.ai-panel code {
  padding: 1px 5px;
  border-radius: 4px;
  font-size: 11px;
  background: color-mix(in srgb, var(--bf-primary) 10%, transparent);
  color: var(--bf-primary, #0b7285);
}
</style>
