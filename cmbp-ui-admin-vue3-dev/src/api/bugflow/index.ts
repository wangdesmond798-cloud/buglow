import type { AutoFixResult, BugItem, BugStats, FixResult, FixTask, PageResult, ProjectCard, ProjectCredential, ProjectMemberVO, ProjectModule, R, RepoTestResult, RequirementItem, ReworkRequest, SyncLog, SysUser } from '../../types'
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

export function ignoreBug(id: number): Promise<R<void>> {
  return (USE_MOCK ? mock.ignoreBug(id) : http.post(`/bugs/${id}/ignore`)) as Promise<R<void>>
}

export function runSync(): Promise<R<{ fetched: number; inserted: number; updated: number; skipped: number; skippedProjects?: number; storyInserted?: number; storyUpdated?: number; error?: string }>> {
  return USE_MOCK ? mock.runSync() : http.post('/sync/run')
}

export function getSyncLogs(): Promise<R<SyncLog[]>> {
  return USE_MOCK ? mock.getSyncLogs() : http.get('/sync/logs')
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
