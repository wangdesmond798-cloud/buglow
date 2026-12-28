import type { BugItem, BugStats, FixResult, FixTask, PageResult, ProjectCard, ProjectCredential, ProjectMemberVO, ProjectModule, R, RequirementItem, SysUser } from '../../types'

const modules: ProjectModule[] = [
  { id: 1, code: 'ORDER', name: '订单服务', description: '订单与履约链路', deptId: 2, zentaoProductId: 1, owner: '张三', enabled: 1, repo: 'team/order-service', defaultBranch: 'main' },
  { id: 2, code: 'PAY', name: '支付服务', description: '支付与对账链路', deptId: 2, zentaoProductId: 2, owner: '李四', enabled: 1, repo: 'team/pay-service', defaultBranch: 'master' },
  { id: 3, code: 'USER', name: '用户中心', description: '账号与权限', deptId: 3, zentaoProductId: 3, owner: '王五', enabled: 1, repo: 'team/user-center', defaultBranch: 'main' }
]

const bugs: BugItem[] = [
  { id: 101, moduleId: 1, moduleName: '订单服务', title: '提交订单时空指针异常', severity: '严重', priority: '高', sourceStatus: 'active', sourceStatusName: '激活', resolveStatus: 'UNSOLVED', confirmStatus: 'UNCONFIRMED', fixStatus: 'PENDING', steps: '1. 购物车勾选两件商品\n2. 点击提交订单\n3. 报 NullPointerException', assignee: '张三', changedDate: '2026-12-18 09:30:00', sourceBugId: 1201 },
  { id: 102, moduleId: 1, moduleName: '订单服务', title: '订单列表分页跳转后筛选条件丢失', severity: '一般', priority: '中', sourceStatus: 'confirmed', sourceStatusName: '已确认', resolveStatus: 'UNSOLVED', confirmStatus: 'CONFIRMED', fixStatus: 'FIXING', steps: '1. 按状态筛选\n2. 跳到第 2 页\n3. 筛选条件被重置', assignee: '张三', changedDate: '2026-12-17 16:20:00', sourceBugId: 1202 },
  { id: 103, moduleId: 2, moduleName: '支付服务', title: '支付回调重复通知导致重复入账', severity: '致命', priority: '高', sourceStatus: 'active', sourceStatusName: '激活', resolveStatus: 'UNSOLVED', confirmStatus: 'UNCONFIRMED', fixStatus: 'REVIEWING', steps: '1. 支付成功\n2. 渠道重复回调\n3. 账户余额增加两次', assignee: '李四', changedDate: '2026-12-18 08:10:00', sourceBugId: 1301 },
  { id: 104, moduleId: 2, moduleName: '支付服务', title: '对账文件下载中文名乱码', severity: '一般', priority: '低', sourceStatus: 'closed', sourceStatusName: '已关闭', resolveStatus: 'SOLVED', confirmStatus: 'CONFIRMED', fixStatus: 'FIXED', steps: '1. 进入对账页面\n2. 下载对账文件\n3. 文件名乱码', assignee: '李四', changedDate: '2026-12-16 11:05:00', sourceBugId: 1302 },
  { id: 105, moduleId: 3, moduleName: '用户中心', title: '修改手机号后旧验证码仍可使用', severity: '严重', priority: '高', sourceStatus: 'delay', sourceStatusName: '过期Bug', resolveStatus: 'SOLVED', confirmStatus: 'CONFIRMED', fixStatus: 'FAILED', steps: '1. 获取验证码\n2. 修改手机号\n3. 旧验证码仍可登录', assignee: '王五', changedDate: '2026-12-15 14:45:00', sourceBugId: 1401 },
  { id: 106, moduleId: 3, moduleName: '用户中心', title: '用户头像上传超过 2MB 无提示', severity: '轻微', priority: '低', sourceStatus: 'active', sourceStatusName: '激活', resolveStatus: 'UNSOLVED', confirmStatus: 'UNCONFIRMED', fixStatus: 'PENDING', steps: '1. 选择 3MB 图片\n2. 点击上传\n3. 页面无响应', assignee: '王五', changedDate: '2026-12-14 10:00:00', sourceBugId: 1402 }
]

const requirements: RequirementItem[] = [
  { id: 301, moduleId: 1, moduleName: '订单服务', title: '支持购物车批量下单', description: '一次提交多个商品，复用同一收货地址', sourceStatus: 'active', status: 'DEVELOPING', priority: '高', assignee: '张三', changedDate: '2026-12-18 10:00:00', sourceStoryId: 2201 },
  { id: 302, moduleId: 1, moduleName: '订单服务', title: '订单导出增加时间范围筛选', description: '按创建时间导出订单明细', sourceStatus: 'reviewed', status: 'REVIEWING', priority: '中', assignee: '张三', changedDate: '2026-12-17 15:30:00', sourceStoryId: 2202 },
  { id: 303, moduleId: 2, moduleName: '支付服务', title: '接入新的支付渠道对账文件', description: '支持渠道对账文件自动下载与解析', sourceStatus: 'draft', status: 'DRAFT', priority: '中', assignee: '李四', changedDate: '2026-12-16 09:00:00', sourceStoryId: 2301 },
  { id: 304, moduleId: 3, moduleName: '用户中心', title: '用户资料支持多邮箱绑定', description: '绑定后可用于登录与找回密码', sourceStatus: 'closed', status: 'DONE', priority: '低', assignee: '王五', changedDate: '2026-12-15 18:00:00', sourceStoryId: 2401 }
]

const tasks: FixTask[] = [
  { id: 201, bugId: 102, sourceBugId: 1202, status: 'FIXING', assignee: 'cursor-executor', repo: 'team/order-service', baseBranch: 'main', workBranch: 'fix/bug-1202-1766000000000', acceptance: '分页后保留筛选条件; 补充单元测试', timeoutAt: '2026-12-18 12:00:00', createdAt: '2026-12-18 10:00:00' },
  { id: 202, bugId: 103, sourceBugId: 1301, status: 'REVIEWING', assignee: 'cursor-executor', repo: 'team/pay-service', baseBranch: 'main', workBranch: 'fix/bug-1301-1766000001000', acceptance: '回调幂等; 补充并发测试', timeoutAt: '2026-12-18 12:10:00', createdAt: '2026-12-18 10:10:00' }
]

const results: FixResult[] = [
  { id: 301, taskId: 202, testPassed: 1, testSummary: '12 个测试全部通过，新增 2 个幂等性用例', changedFiles: 'src/main/java/PayCallback.java, src/test/java/PayCallbackTest.java', commitList: 'a1b2c3d', durationMs: 184000, createdAt: '2026-12-18 10:40:00' }
]

const ok = <T>(data: T): R<T> => ({ code: 0, message: 'ok', data })

export function getModules() {
  return Promise.resolve(ok(modules.filter(m => m.enabled === 1)))
}

export function getProjectCards() {
  const cards: ProjectCard[] = modules.filter(m => m.enabled === 1).map(m => {
    const list = bugs.filter(b => b.moduleId === m.id)
    return {
      id: m.id, code: m.code, name: m.name, description: m.description,
      deptId: m.deptId, zentaoProductId: m.zentaoProductId, owner: m.owner,
      bugCount: list.length,
      openCount: list.filter(b => !['FIXED', 'IGNORED', 'RESOLVED'].includes(b.fixStatus)).length,
      requirementCount: requirements.filter(r => r.moduleId === m.id).length,
      requirementDoneCount: requirements.filter(r => r.moduleId === m.id && r.status === 'DONE').length
    }
  })
  return Promise.resolve(ok(cards))
}

export function getBugs(params: Record<string, unknown> = {}) {
  let list = [...bugs]
  if (params.moduleId) list = list.filter(b => b.moduleId === Number(params.moduleId))
  if (params.fixStatus === 'UNRESOLVED') {
    list = list.filter(b => !['FIXED', 'REVIEWING', 'RESOLVED'].includes(b.fixStatus))
  } else if (params.fixStatus) {
    list = list.filter(b => b.fixStatus === params.fixStatus)
  }
  if (params.severity) list = list.filter(b => b.severity === params.severity)
  if (params.keyword) {
    const kw = String(params.keyword)
    list = list.filter(b => b.title.includes(kw) || (b.steps || '').includes(kw))
  }
  if (params.sourceStatus) list = list.filter(b => b.sourceStatus === params.sourceStatus)
  if (params.resolveStatus) list = list.filter(b => b.resolveStatus === params.resolveStatus)
  if (params.confirmStatus) list = list.filter(b => b.confirmStatus === params.confirmStatus)
  if (params.priority) list = list.filter(b => b.priority === params.priority)
  if (params.assignee) {
    const kw = String(params.assignee)
    list = list.filter(b => (b.assignee || '').includes(kw))
  }
  if (params.changedDateFrom) list = list.filter(b => (b.changedDate || '') >= String(params.changedDateFrom))
  if (params.changedDateTo) list = list.filter(b => (b.changedDate || '') <= String(params.changedDateTo) + ' 23:59:59')
  const current = Number(params.pageNum || 1)
  const size = Number(params.pageSize || 20)
  const page: PageResult<BugItem> = {
    records: list.slice((current - 1) * size, current * size),
    total: list.length,
    size,
    current
  }
  return Promise.resolve(ok(page))
}

export function getBugStats(params: Record<string, unknown> = {}) {
  // 统计卡按禅道双维度统计，忽略状态维度自身的筛选，保证数字稳定
  let list = [...bugs]
  if (params.moduleId) list = list.filter(b => b.moduleId === Number(params.moduleId))
  if (params.severity) list = list.filter(b => b.severity === params.severity)
  if (params.priority) list = list.filter(b => b.priority === params.priority)
  if (params.assignee) list = list.filter(b => (b.assignee || '').includes(String(params.assignee)))
  if (params.keyword) {
    const kw = String(params.keyword)
    list = list.filter(b => b.title.includes(kw) || (b.steps || '').includes(kw))
  }
  if (params.changedDateFrom) list = list.filter(b => (b.changedDate || '') >= String(params.changedDateFrom))
  if (params.changedDateTo) list = list.filter(b => (b.changedDate || '') <= String(params.changedDateTo) + ' 23:59:59')
  const stats: BugStats = {
    resolved: list.filter(b => b.resolveStatus === 'SOLVED').length,
    unresolved: list.filter(b => b.resolveStatus === 'UNSOLVED').length,
    confirmed: list.filter(b => b.confirmStatus === 'CONFIRMED').length,
    unconfirmed: list.filter(b => b.confirmStatus === 'UNCONFIRMED').length,
    total: list.length
  }
  return Promise.resolve(ok(stats))
}

export function getBug(id: number) {
  return Promise.resolve(ok(bugs.find(b => b.id === id) || null))
}

export function getBugTasks(bugId: number) {
  return Promise.resolve(ok(tasks.filter(t => t.bugId === bugId)))
}

export function ignoreBug(id: number) {
  const bug = bugs.find(b => b.id === id)
  if (bug) bug.fixStatus = 'IGNORED'
  return Promise.resolve(ok(null))
}

export function resolveBug(id: number) {
  const bug = bugs.find(b => b.id === id)
  if (bug && bug.fixStatus !== 'FIXED') bug.fixStatus = 'RESOLVED'
  return Promise.resolve(ok(null))
}

export function markLocalAiResolved(id: number) {
  const bug = bugs.find(b => b.id === id)
  if (bug) bug.fixStatus = 'AI_RESOLVED'
  return Promise.resolve(ok(null))
}

export function runSync() {
  return Promise.resolve(ok({ fetched: 0, inserted: 0, updated: 0, skipped: 0, storyInserted: 0, storyUpdated: 0, error: 'Mock 模式：未连接禅道' }))
}

export function getSyncLogs() {
  return Promise.resolve(ok([]))
}

export function createTask(req: { bugId: number; idempotencyKey: string; acceptance?: string[] }) {
  // 与后端一致：仓库从缺陷所属项目配置读取，不接收前端传值
  const bug = bugs.find(b => b.id === req.bugId)
  const module = modules.find(m => m.id === bug?.moduleId)
  const branchBugId = bug?.sourceBugId ?? req.bugId
  const task: FixTask = {
    id: 200 + tasks.length + 1,
    bugId: req.bugId,
    sourceBugId: bug?.sourceBugId,
    status: 'CREATED',
    repo: module?.repo,
    baseBranch: module?.defaultBranch || 'main',
    workBranch: 'fix/bug-' + branchBugId + '-mock',
    acceptance: (req.acceptance || []).join('; '),
    createdAt: new Date().toISOString()
  }
  tasks.push(task)
  if (bug) bug.fixStatus = 'ASSIGNED'
  return Promise.resolve(ok(task))
}

export function assignTask(id: number) {
  const task = tasks.find(t => t.id === id)
  if (task) task.status = 'ASSIGNED'
  return Promise.resolve(ok(task || null))
}

export function claimNext() {
  const task = tasks.find(t => t.status === 'ASSIGNED')
  if (task) {
    task.status = 'FIXING'
    task.assignee = 'cursor-executor'
    const bug = bugs.find(b => b.id === task.bugId)
    if (bug) bug.fixStatus = 'FIXING'
  }
  return Promise.resolve(ok(task || null))
}

export function getTasks(params: Record<string, unknown> = {}) {
  let list = [...tasks]
  if (params.status) list = list.filter(t => t.status === params.status)
  if (params.assignee) {
    const kw = String(params.assignee)
    list = list.filter(t => (t.assignee || '').includes(kw))
  }
  if (params.repo) {
    const kw = String(params.repo)
    list = list.filter(t => (t.repo || '').includes(kw))
  }
  if (params.keyword) {
    const kw = String(params.keyword)
    list = list.filter(t =>
      (t.repo || '').includes(kw) ||
      (t.workBranch || '').includes(kw) ||
      (t.acceptance || '').includes(kw) ||
      String(t.bugId).includes(kw)
    )
  }
  if (params.createdDateFrom) list = list.filter(t => (t.createdAt || '') >= String(params.createdDateFrom))
  if (params.createdDateTo) list = list.filter(t => (t.createdAt || '') <= String(params.createdDateTo) + ' 23:59:59')
  return Promise.resolve(ok(list))
}

export function getTask(id: number) {
  return Promise.resolve(ok({ task: tasks.find(t => t.id === id) || null, result: results.find(r => r.taskId === id) || null }))
}

export function submitResult(id: number, req: Record<string, unknown>) {
  const result: FixResult = {
    id: 300 + results.length + 1,
    taskId: id,
    testPassed: req.testPassed ? 1 : 0,
    testSummary: String(req.testSummary || ''),
    changedFiles: String(req.changedFiles || ''),
    commitList: String(req.commitList || ''),
    errorMessage: String(req.errorMessage || ''),
    durationMs: Number(req.durationMs || 0),
    createdAt: new Date().toISOString()
  }
  results.push(result)
  const task = tasks.find(t => t.id === id)
  if (task) task.status = result.testPassed ? 'REVIEWING' : 'FAILED'
  const bug = bugs.find(b => b.id === (task?.bugId || -1))
  if (bug) bug.fixStatus = result.testPassed ? 'REVIEWING' : 'FAILED'
  return Promise.resolve(ok(result))
}

export function reviewTask(id: number, req: { approved?: boolean; comment?: string }) {
  const task = tasks.find(t => t.id === id)
  if (task) task.status = req.approved ? 'FIXED' : 'PENDING'
  const bug = bugs.find(b => b.id === (task?.bugId || -1))
  if (bug) bug.fixStatus = req.approved ? 'FIXED' : 'PENDING'
  return Promise.resolve(ok(task || null))
}

export function getRequirements(params: Record<string, unknown> = {}) {
  let list = [...requirements]
  if (params.moduleId) list = list.filter(r => r.moduleId === Number(params.moduleId))
  if (params.status) list = list.filter(r => r.status === params.status)
  if (params.priority) list = list.filter(r => r.priority === params.priority)
  if (params.assignee) list = list.filter(r => (r.assignee || '').includes(String(params.assignee)))
  if (params.keyword) {
    const kw = String(params.keyword)
    list = list.filter(r => r.title.includes(kw) || (r.description || '').includes(kw) || (r.assignee || '').includes(kw))
  }
  if (params.changedDateFrom) list = list.filter(r => (r.changedDate || '') >= String(params.changedDateFrom))
  if (params.changedDateTo) list = list.filter(r => (r.changedDate || '') <= String(params.changedDateTo) + ' 23:59:59')
  const current = Number(params.pageNum || 1)
  const size = Number(params.pageSize || 20)
  const page: PageResult<RequirementItem> = {
    records: list.slice((current - 1) * size, current * size),
    total: list.length,
    size,
    current
  }
  return Promise.resolve(ok(page))
}

export function getRequirement(id: number) {
  return Promise.resolve(ok(requirements.find(r => r.id === id) || null))
}

export function createRequirement(req: Partial<RequirementItem>) {
  const created: RequirementItem = {
    id: 400 + requirements.length + 1,
    moduleId: Number(req.moduleId || 1),
    title: String(req.title || '未命名需求'),
    description: req.description,
    status: req.status || 'DRAFT',
    priority: req.priority,
    assignee: req.assignee,
    changedDate: req.changedDate || new Date().toISOString().slice(0, 19).replace('T', ' ')
  }
  requirements.unshift(created)
  return Promise.resolve(ok(created))
}

export function updateRequirement(id: number, req: Partial<RequirementItem>) {
  const index = requirements.findIndex(r => r.id === id)
  if (index >= 0) requirements[index] = { ...requirements[index], ...req, id }
  return Promise.resolve(ok(requirements[index] || null))
}

export function deleteRequirement(id: number) {
  const index = requirements.findIndex(r => r.id === id)
  if (index >= 0) requirements.splice(index, 1)
  return Promise.resolve(ok(null))
}

export function getModulesForEdit() {
  return Promise.resolve(ok(modules))
}

export function saveModule(module: ProjectModule) {
  if (module.id) {
    const index = modules.findIndex(m => m.id === module.id)
    if (index >= 0) modules[index] = { ...modules[index], ...module, issuePassword: module.issuePassword || modules[index].issuePassword }
    return Promise.resolve(ok(modules[index] || module))
  }
  const created: ProjectModule = { ...module, id: modules.length + 1 }
  modules.push(created)
  return Promise.resolve(ok(created))
}

const mockUsers: SysUser[] = [
  { id: 1, username: 'admin', nickname: '管理员', role: 'admin', enabled: 1 },
  { id: 2, username: 'dev', nickname: '研发成员', role: 'user', deptId: 2, enabled: 1 },
  { id: 3, username: 'ops', nickname: '运营成员', role: 'user', deptId: 3, enabled: 1 },
  { id: 4, username: 'leader', nickname: '项目负责人', role: 'manager', deptId: 2, enabled: 1 }
]

const memberRows: ProjectMemberVO[] = [
  { userId: 4, username: 'leader', nickname: '项目负责人', role: 'OWNER', deptId: 2 },
  { userId: 2, username: 'dev', nickname: '研发成员', role: 'MEMBER', deptId: 2 }
]

export function listCandidateUsers() {
  return Promise.resolve(ok(mockUsers))
}

export function getProjectCredentials(id: number) {
  const module = modules.find(m => m.id === id)
  const credential: ProjectCredential = {
    moduleId: id,
    issueUrl: module?.issueUrl || '',
    issueAccount: module?.issueAccount || '',
    issuePassword: module?.issuePassword || '',
    configJson: module?.configJson || ''
  }
  return Promise.resolve(ok(credential))
}

export function getProjectMembers(id: number) {
  if (id === 1) return Promise.resolve(ok(memberRows))
  return Promise.resolve(ok([memberRows[0]]))
}

export function saveProjectMembers(id: number, userIds: number[]) {
  const owner = memberRows.find(m => m.role === 'OWNER')!
  const rest = userIds.filter(uid => uid !== owner.userId).map(uid => {
    const u = mockUsers.find(x => x.id === uid)
    return { userId: uid, username: u?.username, nickname: u?.nickname, role: 'MEMBER', deptId: u?.deptId } as ProjectMemberVO
  })
  const saved = [owner, ...rest]
  memberRows.splice(0, memberRows.length, ...saved)
  return Promise.resolve(ok(saved))
}
