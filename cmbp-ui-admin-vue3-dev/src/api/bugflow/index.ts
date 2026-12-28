import type { AiProvider, AiProviderTestResult, AutoFixResult, BatchFixResult, BugHistory, BugItem, BugStats, ChatResponse, CodexDispatchPlan, CodexDispatchRequest, CodexDispatchResult, FixBatch, FixChatMessage, FixResult, FixTask, LocalWorkspaceVO, ModuleAiConfig, PageResult, ProjectCard, ProjectCredential, ProjectMemberVO, ProjectModule, R, RepoTestResult, RequirementItem, ReworkRequest, SyncLog, SysUser } from '../../types'
import http from '../http'
import { pageUsers } from '../system'
import * as mock from './mock'

const USE_MOCK = import.meta.env.VITE_USE_MOCK === 'true'

export function getModules(): Promise<R<ProjectModule[]>> {
  return USE_MOCK ? mock.getModules() : http.get('/modules')
}

export function getProjectCards(): Promise<R<ProjectCard[]>> {
  return USE_MOCK ? mock.getProjectCards() : http.get('/modules/cards')
}

export function getBugs(params: Record<string, unknown> = {}): Promise<R<PageResult<BugItem>>> {
  return USE_MOCK ? mock.getBugs(params) : http.get('/bugs', { params })
}

export function getBugStats(params: Record<string, unknown> = {}): Promise<R<BugStats>> {
  return USE_MOCK ? mock.getBugStats(params) : http.get('/bugs/stats', { params })
}

export function getBug(id: number): Promise<R<BugItem>> {
  return (USE_MOCK ? mock.getBug(id) : http.get(`/bugs/${id}`)) as Promise<R<BugItem>>
}

export function getBugTasks(id: number): Promise<R<FixTask[]>> {
  return USE_MOCK ? mock.getBugTasks(id) : http.get(`/bugs/${id}/tasks`)
}

/** 缺陷禅道操作历史（本地缓存） */
export function getBugHistory(id: number): Promise<R<BugHistory[]>> {
  return USE_MOCK ? Promise.resolve({ code: 0, message: 'ok', data: [] }) : http.get(`/bugs/${id}/history`)
}

/** 立即从禅道补拉缺陷操作历史并返回最新记录 */
export function syncBugHistory(id: number): Promise<R<BugHistory[]>> {
  return USE_MOCK ? Promise.resolve({ code: 0, message: 'ok', data: [] }) : http.post(`/bugs/${id}/history/sync`)
}

export function ignoreBug(id: number): Promise<R<void>> {
  return (USE_MOCK ? mock.ignoreBug(id) : http.post(`/bugs/${id}/ignore`)) as Promise<R<void>>
}

export function runSync(): Promise<R<{ fetched: number; inserted: number; updated: number; skipped: number; skippedProjects?: number; storyInserted?: number; storyUpdated?: number; sharedImages?: number; sharedImagesTotal?: number; historyQueued?: number; error?: string }>> {
  return USE_MOCK ? mock.runSync() : http.post('/sync/run')
}

export function getSyncLogs(): Promise<R<SyncLog[]>> {
  return USE_MOCK ? mock.getSyncLogs() : http.get('/sync/logs')
}

/** 禅道操作历史后台补拉进度 */
export function getSyncHistoryStatus(): Promise<R<{ running: boolean; total: number; done: number; rows: number; failed: number; lastError: string }>> {
  return USE_MOCK
    ? Promise.resolve({ code: 0, message: 'ok', data: { running: false, total: 0, done: 0, rows: 0, failed: 0, lastError: '' } })
    : http.get('/sync/history-status')
}

/** 手动补拉全部本地缺陷的禅道操作历史（含时间、备注与截图） */
export function syncAllBugHistories(): Promise<R<{ running: boolean; total: number; done: number; rows: number; failed: number; lastError: string }>> {
  return USE_MOCK
    ? getSyncHistoryStatus()
    : http.post('/sync/history/sync-all')
}

export function createTask(req: {
  bugId: number
  idempotencyKey: string
  acceptance?: string[]
}): Promise<R<FixTask>> {
  return USE_MOCK ? mock.createTask(req) : http.post('/tasks', req)
}

export function assignTask(id: number, actor = 'system'): Promise<R<FixTask>> {
  return (USE_MOCK ? mock.assignTask(id) : http.post(`/tasks/${id}/assign`, null, { params: { actor } })) as Promise<R<FixTask>>
}

/** 缺陷一键自动修复：建任务、建分支、执行修改、回传结果 */
export function autoFixBug(bugId: number, acceptance: string[] = []): Promise<R<AutoFixResult>> {
  if (USE_MOCK) {
    return Promise.resolve({
      code: 0,
      message: 'ok',
      data: {
        task: {
          id: 901,
          bugId,
          status: 'REVIEWING',
          assignee: 'cursor-executor',
          repo: 'team/order-service',
          workspace: 'F:\\BUGFLOW',
          baseBranch: 'main',
          workBranch: `fix/bug-${bugId}-mock`,
          createdAt: new Date().toISOString()
        },
        message: 'Mock 模式：自动修复执行完成',
        workspace: 'F:\\BUGFLOW',
        branch: `fix/bug-${bugId}-mock`,
        changedFiles: 'src/main/java/Demo.java',
        commitList: '',
        testPassed: true
      }
    })
  }
  return http.post('/tasks/auto-fix', { bugId, acceptance }, { timeout: 600000 })
}

/** 批量修复：一次提交多个缺陷，后台串行执行，返回批次供轮询进度 */
export function batchFixBug(bugIds: number[], acceptance: string[] = [], name = ''): Promise<R<BatchFixResult>> {
  if (USE_MOCK) {
    return Promise.resolve({
      code: 0,
      message: 'ok',
      data: {
        batch: {
          id: Date.now(), name: name || '批量修复（Mock）', status: 'COMPLETED',
          total: bugIds.length, processed: bugIds.length, succeeded: bugIds.length,
          failed: 0, skipped: 0, createdAt: new Date().toISOString()
        },
        items: bugIds.map((bugId, i) => ({
          id: i + 1, batchId: 0, bugId, bugTitle: `缺陷 #${bugId}`, status: 'SUCCESS',
          taskId: 900 + i, message: 'Mock 模式：批量修复完成', createdAt: new Date().toISOString()
        }))
      }
    })
  }
  return http.post('/tasks/batch-fix', { bugIds, acceptance, name })
}

/** 批量修复批次详情（轮询进度） */
export function getBatchFix(batchId: number): Promise<R<BatchFixResult>> {
  return USE_MOCK
    ? batchFixBug([], [], '').then(r => r)
    : http.get(`/tasks/batch-fix/${batchId}`)
}

/** 批量修复批次列表 */
export function listBatchFix(): Promise<R<FixBatch[]>> {
  return USE_MOCK
    ? Promise.resolve({ code: 0, message: 'ok', data: [] })
    : http.get('/tasks/batch-fix')
}

/** 取消批量修复 */
export function cancelBatchFix(batchId: number): Promise<R<void>> {
  return (USE_MOCK
    ? Promise.resolve({ code: 0, message: 'ok', data: null })
    : http.post(`/tasks/batch-fix/${batchId}/cancel`)) as Promise<R<void>>
}

/** Codex 按模块分批派单（手动按钮 / 定时任务共用） */
export function createCodexDispatch(req: CodexDispatchRequest = {}): Promise<R<CodexDispatchResult>> {
  return USE_MOCK
    ? Promise.resolve({
        code: 0,
        message: 'ok',
        data: {
          plan: {
            id: Date.now(), name: req.name || 'Codex 派单（Mock）', triggerType: 'MANUAL',
            status: 'COMPLETED', summary: 'Mock 模式：按模块分批', batchCount: 1,
            total: 0, processed: 0, succeeded: 0, failed: 0, skipped: 0
          },
          items: []
        }
      })
    : http.post('/codex-dispatch', req)
}

/** 派单计划详情（轮询进度） */
export function getCodexDispatch(planId: number): Promise<R<CodexDispatchResult>> {
  return USE_MOCK
    ? createCodexDispatch()
    : http.get(`/codex-dispatch/${planId}`)
}

/** 派单计划列表 */
export function listCodexDispatch(): Promise<R<CodexDispatchPlan[]>> {
  return USE_MOCK
    ? Promise.resolve({ code: 0, message: 'ok', data: [] })
    : http.get('/codex-dispatch')
}

/** 手动启动“仅生成计划”的待执行项 */
export function executeCodexDispatch(planId: number, acceptance = ''): Promise<R<CodexDispatchResult>> {
  return USE_MOCK
    ? createCodexDispatch()
    : http.post(`/codex-dispatch/${planId}/execute`, { acceptance })
}

/** 当前可派单缺陷标题中的业务模块分组（供按标题选择） */
export function getCodexTitleGroups(level = 0): Promise<R<{ name: string; count: number }[]>> {
  return USE_MOCK
    ? Promise.resolve({ code: 0, message: 'ok', data: [] })
    : http.get(`/codex-dispatch/title-groups?level=${level}`)
}

/** 取消执行中的派单计划 */
export function cancelCodexDispatch(planId: number): Promise<R<void>> {
  return (USE_MOCK
    ? Promise.resolve({ code: 0, message: 'ok', data: null })
    : http.post(`/codex-dispatch/${planId}/cancel`)) as Promise<R<void>>
}

/** 对话历史：查看某次修复中 AI 改了什么、如何改 */
export function getChatHistory(taskId: number): Promise<R<FixChatMessage[]>> {
  if (USE_MOCK) {
    return Promise.resolve({
      code: 0,
      message: 'ok',
      data: [
        { id: 1, taskId, role: 'SYSTEM' as const, content: '已创建 AI 对话会话，可在下方输入框继续补充修改条件。', createdAt: new Date().toISOString() },
        { id: 2, taskId, role: 'USER' as const, content: '修复缺陷 #103：支付回调重复通知导致重复入账', createdAt: new Date().toISOString() },
        { id: 3, taskId, role: 'ASSISTANT' as const, content: '已为支付回调增加幂等校验，使用回调单号作为唯一键避免重复入账，并补充并发测试。', changedFiles: 'src/main/java/PayCallback.java, src/test/java/PayCallbackTest.java', execSucceeded: true, createdAt: new Date().toISOString() }
      ]
    })
  }
  return http.get(`/tasks/${taskId}/chat`)
}

/** 对话追问：在同一 Cursor 会话中追加修改条件 */
export function sendChat(taskId: number, message: string): Promise<R<ChatResponse>> {
  if (USE_MOCK) {
    return Promise.resolve({
      code: 0,
      message: 'ok',
      data: {
        taskId,
        content: '已收到补充要求，Mock 模式下未执行真实修改。',
        changedFiles: '',
        execSucceeded: true,
        chatId: `mock-chat-${taskId}`,
        durationMs: 1000
      }
    })
  }
  return http.post(`/tasks/${taskId}/chat`, { message }, { timeout: 600000 })
}

/** 复核结果不对时基于原任务重新修改：新建返工任务、带上复核意见、保留历史任务 */
export function reworkTask(id: number, req: ReworkRequest): Promise<R<AutoFixResult>> {
  if (USE_MOCK) {
    return Promise.resolve({
      code: 0,
      message: 'ok',
      data: {
        task: {
          id: 902,
          bugId: 645,
          status: 'REVIEWING',
          assignee: 'cursor-executor',
          workspace: 'F:\\BUGFLOW',
          baseBranch: 'main',
          workBranch: `fix/bug-rework-${id}-mock`,
          acceptance: `返工原因：${req.comment || '人工复核未通过'}`,
          createdAt: new Date().toISOString()
        },
        message: 'Mock 模式：重新修改执行完成',
        workspace: 'F:\\BUGFLOW',
        branch: `fix/bug-rework-${id}-mock`,
        changedFiles: 'src/main/java/Demo.java',
        commitList: '',
        testPassed: true,
        execSucceeded: true
      }
    })
  }
  return http.post(`/tasks/${id}/rework`, req, { timeout: 600000 })
}

export function claimNext(executor = 'cursor-executor'): Promise<R<FixTask | null>> {
  return USE_MOCK ? mock.claimNext() : http.get('/tasks/next', { params: { executor } })
}

export function getRequirements(params: Record<string, unknown> = {}): Promise<R<PageResult<RequirementItem>>> {
  return USE_MOCK ? mock.getRequirements(params) : http.get('/requirements', { params })
}

export function getRequirement(id: number): Promise<R<RequirementItem>> {
  return (USE_MOCK ? mock.getRequirement(id) : http.get(`/requirements/${id}`)) as Promise<R<RequirementItem>>
}

export function createRequirement(req: Partial<RequirementItem>): Promise<R<RequirementItem>> {
  return USE_MOCK ? mock.createRequirement(req) : http.post('/requirements', req)
}

export function updateRequirement(id: number, req: Partial<RequirementItem>): Promise<R<RequirementItem>> {
  return USE_MOCK ? mock.updateRequirement(id, req) : http.put(`/requirements/${id}`, req)
}

export function deleteRequirement(id: number): Promise<R<void>> {
  return (USE_MOCK ? mock.deleteRequirement(id) : http.delete(`/requirements/${id}`)) as Promise<R<void>>
}

export function resolveBug(id: number): Promise<R<void>> {
  return (USE_MOCK ? mock.resolveBug(id) : http.post(`/bugs/${id}/resolve`)) as Promise<R<void>>
}

export function markLocalAiResolved(id: number): Promise<R<void>> {
  return (USE_MOCK ? mock.markLocalAiResolved(id) : http.post(`/bugs/${id}/local-ai-resolved`)) as Promise<R<void>>
}

export function getTasks(params: Record<string, unknown> = {}): Promise<R<FixTask[]>> {
  return USE_MOCK ? mock.getTasks(params) : http.get('/tasks', { params })
}

export function getTask(id: number): Promise<R<{ task: FixTask; result: FixResult | null }>> {
  return (USE_MOCK ? mock.getTask(id) : http.get(`/tasks/${id}`)) as Promise<R<{ task: FixTask; result: FixResult | null }>>
}

export function submitResult(id: number, req: Record<string, unknown>): Promise<R<FixResult>> {
  return USE_MOCK ? mock.submitResult(id, req) : http.post(`/tasks/${id}/result`, req)
}

export function reviewTask(id: number, req: { approved: boolean; comment?: string }): Promise<R<FixTask>> {
  return (USE_MOCK ? mock.reviewTask(id, req) : http.post(`/tasks/${id}/review`, req)) as Promise<R<FixTask>>
}

export function getModulesForEdit(): Promise<R<ProjectModule[]>> {
  return USE_MOCK ? mock.getModulesForEdit() : http.get('/modules')
}

export function saveModule(module: ProjectModule): Promise<R<ProjectModule>> {
  if (USE_MOCK) return mock.saveModule(module)
  return module.id
    ? http.put(`/modules/${module.id}`, module)
    : http.post('/modules', module)
}

/** 编辑项目时读取凭证（含解密后的密码） */
export function getProjectCredentials(id: number): Promise<R<ProjectCredential>> {
  return USE_MOCK ? mock.getProjectCredentials(id) : http.get(`/modules/${id}/credentials`)
}

/** 测试项目配置的本地 Git 工作副本是否可连接 */
export function testRepoConnection(id: number, req: { repo?: string; localPath?: string; defaultBranch?: string }): Promise<R<RepoTestResult>> {
  if (USE_MOCK) {
    return Promise.resolve({
      code: 0,
      message: 'ok',
      data: {
        connected: true,
        localPath: req.localPath || '',
        branch: req.defaultBranch || 'main',
        remote: req.repo || '',
        message: 'Mock 模式：连接成功'
      }
    })
  }
  return http.post(`/modules/${id}/repo/test`, req)
}

export function getProjectMembers(id: number): Promise<R<ProjectMemberVO[]>> {
  return USE_MOCK ? mock.getProjectMembers(id) : http.get(`/modules/${id}/members`)
}

export function saveProjectMembers(id: number, userIds: number[]): Promise<R<ProjectMemberVO[]>> {
  return USE_MOCK ? mock.saveProjectMembers(id, userIds) : http.put(`/modules/${id}/members`, { userIds })
}

/** 项目成员候选用户（Mock 模式使用内置示例） */
export function listCandidateUsers(): Promise<R<SysUser[]>> {
  if (USE_MOCK) return mock.listCandidateUsers()
  return pageUsers({ pageNum: 1, pageSize: 200 }).then(res => ({ ...res, data: res.data.records || [] }))
}

/** 当前本机后端实际使用的工作副本路径（只读，来自本机配置，不写共享数据库） */
export function getLocalWorkspace(moduleId?: number): Promise<R<LocalWorkspaceVO>> {
  if (USE_MOCK) return Promise.resolve({ code: 0, message: 'ok', data: { localPath: '', source: 'project' } })
  return http.get('/agent/local-workspace', { params: moduleId ? { moduleId } : undefined })
}

/** AI Provider 控制台：读取全部 Provider（含本机环境变量合并后的生效配置） */
export function getAiProviders(): Promise<R<AiProvider[]>> {
  if (USE_MOCK) return Promise.resolve({ code: 0, message: 'ok', data: [] })
  return http.get('/ai-providers')
}

/** 保存 Provider 启停与配置 JSON，保存后即刻生效，无需重启后端 */
export function saveAiProvider(id: number, req: { enabled?: boolean; configJson?: string }): Promise<R<AiProvider>> {
  if (USE_MOCK) return Promise.resolve({ code: 0, message: 'ok', data: { id, code: '', name: '', type: '', enabled: 0 } })
  return http.put(`/ai-providers/${id}`, req)
}

/** 自检 Provider 本机依赖（bridge 脚本 / 命令是否可用） */
export function testAiProvider(id: number): Promise<R<AiProviderTestResult>> {
  if (USE_MOCK) return Promise.resolve({ code: 0, message: 'ok', data: { ok: true } })
  return http.post(`/ai-providers/${id}/test`)
}

/** 项目级 AI 配置：Agent 说明书与默认 Provider */
export function getModuleAiConfig(id: number): Promise<R<ModuleAiConfig>> {
  if (USE_MOCK) return Promise.resolve({ code: 0, message: 'ok', data: { moduleId: id } })
  return http.get(`/modules/${id}/ai-config`)
}

export function saveModuleAiConfig(id: number, req: { agentInstructions?: string; defaultProvider?: string }): Promise<R<ProjectModule>> {
  if (USE_MOCK) return Promise.resolve({ code: 0, message: 'ok', data: { id, code: '', name: '', enabled: 1, ...req } })
  return http.put(`/modules/${id}/ai-config`, req)
}
