export interface R<T> {
  code: number
  message: string
  data: T
}

export interface ProjectModule {
  id: number
  code: string
  name: string
  description?: string
  deptId?: number
  zentaoProductId?: number
  /** 禅道同步维度：product=按产品 / project=按项目 */
  sourceType?: string
  owner?: string
  enabled: number
  /** 问题记录系统地址（禅道 Base URL），为空时回退全局配置 */
  issueUrl?: string
  issueAccount?: string
  /** 编辑时传明文；列表不返回，留空表示不修改 */
  issuePassword?: string
  /** 项目扩展配置 JSON */
  configJson?: string
  /** 代码仓库地址（项目级配置，建任务时自动读取） */
  repo?: string
  /** 默认基准分支 */
  defaultBranch?: string
  /** 本机 Git 工作副本绝对路径 */
  localPath?: string
  /** 项目 Agent 说明书：AI 执行时读取并遵守 */
  agentInstructions?: string
  /** 项目默认 AI Provider 编码 */
  defaultProvider?: string
}

export interface ProjectCredential {
  moduleId: number
  issueUrl?: string
  issueAccount?: string
  issuePassword?: string
  configJson?: string
  repo?: string
  defaultBranch?: string
  localPath?: string
  agentInstructions?: string
  defaultProvider?: string
}

/** AI Provider 控制台配置项 */
export interface AiProvider {
  id: number
  code: string
  name: string
  type: string
  enabled: number
  /** 界面保存的配置 JSON */
  configJson?: string
  /** 合并本机环境变量后的实际生效配置 */
  effectiveConfigJson?: string
  /** env=本机环境变量覆盖；db=直接使用界面配置 */
  effectiveSource?: string
  sort?: number
}

export interface AiProviderTestResult {
  ok: boolean
  message?: string
  code?: string
  enabled?: boolean
  pythonPath?: string
  bridgeScript?: string
}

/** 项目级 AI 配置（Agent 说明书 + 默认 Provider） */
export interface ModuleAiConfig {
  moduleId: number
  agentInstructions?: string
  defaultProvider?: string
}

/** 本地代码仓库连接测试结果 */
export interface RepoTestResult {
  connected: boolean
  localPath?: string
  branch?: string
  remote?: string
  message?: string
}

/** 当前本机后端实际使用的工作副本路径（只读，来自本机配置，不写共享数据库） */
export interface LocalWorkspaceVO {
  localPath?: string | null
  source?: 'env' | 'project'
  machineName?: string | null
  personal?: boolean
}

export interface ProjectMemberVO {
  userId: number
  username?: string
  nickname?: string
  role: string
  deptId?: number
}

/** 项目入口页卡片：项目 + 缺陷统计 */
export interface ProjectCard {
  id: number
  code: string
  name: string
  description?: string
  deptId?: number
  zentaoProductId?: number
  owner?: string
  bugCount: number
  openCount: number
  requirementCount: number
  requirementDoneCount: number
}

export interface BugItem {
  id: number
  moduleId: number
  moduleName?: string
  title: string
  severity?: string
  priority?: string
  sourceStatus?: string
  /** 禅道中文状态名：已关闭/激活/已确认/过期Bug 等 */
  sourceStatusName?: string
  /** 禅道解决维度：SOLVED=已解决 / UNSOLVED=未解决 */
  resolveStatus?: string
  /** 禅道确认维度：CONFIRMED=已确认 / UNCONFIRMED=未确认 */
  confirmStatus?: string
  fixStatus: string
  steps?: string
  assignee?: string
  changedDate?: string
  sourceBugId?: number
}

/** 禅道缺陷操作历史（操作日志、备注、字段变更） */
export interface BugHistory {
  id: number
  sourceBugId: number
  actionId: number
  actor?: string
  action?: string
  actionName?: string
  actionDate?: string
  /** 备注/评论富文本 */
  comment?: string
  /** 禅道生成的中文历史描述（含加粗等 HTML） */
  descHtml?: string
  /** 字段变更明细 JSON 字符串 */
  historyJson?: string
  createdAt?: string
}

/** 项目需求：禅道 story 同步或手工维护 */
export interface RequirementItem {
  id: number
  moduleId: number
  moduleName?: string
  title: string
  description?: string
  sourceStatus?: string
  status: string
  priority?: string
  assignee?: string
  changedDate?: string
  sourceStoryId?: number
}

/** 缺陷列表顶部统计（四种口径互斥） */
export interface BugStats {
  /** 已解决（禅道 resolveStatus=SOLVED） */
  resolved: number
  /** 未解决（禅道 resolveStatus=UNSOLVED） */
  unresolved: number
  /** 已确认（禅道 confirmStatus=CONFIRMED） */
  confirmed: number
  /** 未确认（禅道 confirmStatus=UNCONFIRMED） */
  unconfirmed: number
  total: number
}

export interface FixTask {
  id: number
  /** 本地缺陷主键 */
  bugId: number
  /** 禅道 bugId，列表「缺陷」列优先展示 */
  sourceBugId?: number
  status: string
  assignee?: string
  repo?: string
  workspace?: string
  baseBranch?: string
  workBranch?: string
  chatId?: string
  /** 本轮任务使用的 AI Provider：cursor / orca */
  aiProvider?: string
  acceptance?: string
  timeoutAt?: string
  createdAt?: string
  /** 本机有该任务的改动快照，可以取消修改 */
  cancelable?: boolean
  bugTitle?: string
  bugFixStatus?: string
  /** 同一缺陷下的第几轮 */
  round?: number
  totalRounds?: number
  supersededBy?: number | null
  /** 本机后台执行状态 */
  runState?: 'QUEUED' | 'RUNNING' | null
}

export interface ReviewPackage {
  summary: string
  files: string[]
  filesSource: 'result' | 'summary' | 'none'
  risks: string[]
  testPoints: string[]
  checks: { id: string; text: string; checked: boolean }[]
}

export interface TaskComment {
  id: number
  taskId: number
  kind: 'COMMENT' | 'APPROVE' | 'FORCE_APPROVE' | 'REJECT' | 'REWORK' | 'SYSTEM'
  author?: string
  content?: string
  createdAt?: string
}

export interface TaskDetail {
  task: FixTask
  result: FixResult | null
  reviewPackage?: ReviewPackage | null
  comments?: TaskComment[]
}

export interface TaskProgress {
  taskId: number
  bugId?: number
  sourceBugId?: number | null
  bugTitle?: string
  state: 'QUEUED' | 'RUNNING' | 'DONE'
  rework?: boolean
  ahead?: number
  startedAt?: number | null
  finishedAt?: number | null
  succeeded?: boolean | null
  message?: string | null
  latestStep?: string | null
  steps: { at: number; text: string }[]
}

export interface ReviewRequest {
  approved: boolean
  comment?: string
  checks?: string[]
  force?: boolean
}

export type BatchFailPolicy = 'CONTINUE' | 'STOP'
export type BatchSortPolicy = 'PRIORITY' | 'SELECTED'

/** 取消本轮修改的预览与执行结果 */
export interface CancelChangesResult {
  taskId: number
  workspace?: string
  allowed: boolean
  message?: string
  token?: string
  files: { path: string; action: 'RESTORE' | 'DELETE' | 'RECREATE'; conflict?: string | null }[]
}

export interface FixResult {
  id: number
  taskId: number
  testPassed: number
  testSummary?: string
  changedFiles?: string
  commitList?: string
  errorMessage?: string
  durationMs?: number
  createdAt?: string
}

/** 缺陷一键自动修复执行结果 */
export interface AutoFixResult {
  task: FixTask
  result?: FixResult
  message: string
  workspace?: string
  branch?: string
  changedFiles?: string
  commitList?: string
  testPassed?: boolean
  /** AI 是否执行成功（代码已修改，待人工复核测试） */
  execSucceeded?: boolean
  /** Cursor 会话 ID，用于打开对话窗口并续聊 */
  chatId?: string
  /** 已转入后台执行 */
  async?: boolean
}

/** 批量修复批次 */
export interface FixBatch {
  id: number
  name: string
  /** RUNNING / COMPLETED / CANCELLED */
  status: string
  total: number
  processed: number
  succeeded: number
  failed: number
  skipped: number
  currentBugId?: number | null
  /** 当前正在处理的禅道缺陷编号，与缺陷列表「编号」列一致 */
  currentSourceBugId?: number | null
  currentBugTitle?: string | null
  acceptance?: string
  createdAt?: string
  finishedAt?: string
  failPolicy?: BatchFailPolicy | null
  sortPolicy?: BatchSortPolicy | null
}

/** 批量修复批次中的单个缺陷项 */
export interface FixBatchItem {
  id: number
  batchId: number
  bugId: number
  /** 禅道缺陷编号，与缺陷列表「编号」列一致 */
  sourceBugId?: number | null
  bugTitle: string
  /** PENDING / RUNNING / SUCCESS / FAILED / SKIPPED / CANCELLED */
  status: string
  taskId?: number | null
  chatId?: string | null
  message?: string
  changedFiles?: string
  createdAt?: string
  startedAt?: string
  finishedAt?: string
}

/** 批量修复批次详情 */
export interface BatchFixResult {
  batch: FixBatch
  items: FixBatchItem[]
}

/** Codex 按模块/标题业务模块分批派单请求 */
export interface CodexDispatchRequest {
  name?: string
  triggerType?: string
  moduleIds?: number[]
  /** 标题关键词，多个用逗号分隔，!前缀排除 */
  titleKeywords?: string
  /** 标题路径层级：0=完整路径，1/2/3=前N级 */
  titleLevel?: number
  /** 是否按标题业务模块分批 */
  groupByTitle?: boolean
  autoExecute?: boolean
  acceptance?: string
}

/** Codex 按模块分批派单计划 */
export interface CodexDispatchPlan {
  id: number
  name: string
  triggerType: string
  status: string
  titleKeywords?: string | null
  titleLevel?: number | null
  summary?: string
  batchCount: number
  total: number
  processed: number
  succeeded: number
  failed: number
  skipped: number
  autoExecute?: boolean
  createdAt?: string
  finishedAt?: string
}

/** 派单计划中的一条缺陷分配明细 */
export interface CodexDispatchItem {
  id: number
  planId: number
  batchNo: number
  moduleId?: number
  moduleName?: string
  titleGroup?: string | null
  bugId: number
  /** 禅道缺陷编号，与缺陷列表「编号」列一致 */
  sourceBugId?: number | null
  bugTitle?: string
  reason?: string
  status: string
  taskId?: number
  chatId?: string
  message?: string
  changedFiles?: string
  createdAt?: string
  finishedAt?: string
}

/** 派单计划详情 */
export interface CodexDispatchResult {
  plan: CodexDispatchPlan
  items: CodexDispatchItem[]
}

/** 一条 AI 修复对话消息 */
export interface FixChatMessage {
  id: number
  taskId: number
  role: 'USER' | 'ASSISTANT' | 'SYSTEM' | 'STEP'
  content?: string
  changedFiles?: string
  execSucceeded?: boolean
  errorMessage?: string
  durationMs?: number
  createdAt?: string
}

/** 对话追问的 AI 回复 */
export interface ChatResponse {
  taskId: number
  content: string
  changedFiles?: string
  execSucceeded?: boolean
  errorMessage?: string
  durationMs?: number
  chatId?: string
}

/** 人工复核不通过后的重新修改请求 */
export interface ReworkRequest {
  comment?: string
  acceptance?: string[]
}

export interface SyncLog {
  id: number
  startedAt?: string
  finishedAt?: string
  fetched: number
  inserted: number
  updatedCount?: number
  skipped: number
  error?: string
}

export interface PageResult<T> {
  records: T[]
  total: number
  size: number
  current: number
}

export interface LoginUser {
  id: number
  username: string
  nickname?: string
  role: string
  deptId?: number
}

export interface LoginResult {
  token: string
  user: LoginUser
}

// ---------------- 系统管理 ----------------

export interface SysUser {
  id?: number
  username: string
  password?: string
  nickname?: string
  role?: string
  deptId?: number
  phone?: string
  email?: string
  enabled: number
  lastLoginAt?: string
  createdAt?: string
}

export interface SysRole {
  id?: number
  name: string
  code: string
  description?: string
  enabled: number
  menuIds?: number[]
  createdAt?: string
}

export interface SysMenu {
  id?: number
  parentId: number
  name: string
  code?: string
  type: 'D' | 'M' | 'B'
  path?: string
  component?: string
  icon?: string
  sort?: number
  visible: number
  enabled: number
  children?: SysMenu[]
}

export interface SysDept {
  id?: number
  parentId: number
  name: string
  code?: string
  leader?: string
  sort?: number
  enabled: number
  children?: SysDept[]
}

export interface PageQuery {
  pageNum?: number
  pageSize?: number
  keyword?: string
}

// ---------------- 消息提醒与定时任务 ----------------

export interface NotifyTemplate {
  id?: number
  name: string
  code: string
  type: number
  nickname: string
  content: string
  status: number
  remark?: string
  createdAt?: string
}

export interface NotifyMessage {
  id: number
  userId: number
  userType?: number
  templateCode: string
  templateNickname?: string
  templateContent: string
  templateParams?: string
  templateType?: number
  readStatus: number
  readTime?: string
  createdAt?: string
}

export interface NotifyMessageQuery extends PageQuery {
  userId?: number
  readStatus?: number
  templateCode?: string
  createdDateFrom?: string
  createdDateTo?: string
}

export interface NotifySendRequest {
  userId: number
  templateCode?: string
  content?: string
  type?: number
  params?: Record<string, unknown>
}

export interface JobInfo {
  id?: number
  name: string
  status: number
  handlerName: string
  handlerParam?: string
  cronExpression: string
  retryCount: number
  retryInterval: number
  monitorTimeout?: number
  createdAt?: string
  updatedAt?: string
}

export interface JobLog {
  id: number
  jobId: number
  handlerName: string
  handlerParam?: string
  executeIndex: number
  beginTime?: string
  endTime?: string
  duration?: number
  status: number
  result?: string
  createdAt?: string
}

export interface JobLogQuery extends PageQuery {
  jobId?: number
  status?: number
}
