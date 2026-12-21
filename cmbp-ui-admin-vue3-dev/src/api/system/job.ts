import type { JobInfo, JobLog, JobLogQuery, PageQuery, PageResult, R } from '../../types'
import http from '../http'

const USE_MOCK = import.meta.env.VITE_USE_MOCK === 'true'
const ok = <T>(data: T): R<T> => ({ code: 0, message: 'ok', data })
const wrap = <T>(list: T[], q: PageQuery): PageResult<T> => {
  const current = Number(q.pageNum || 1)
  const size = Number(q.pageSize || 10)
  return { records: list.slice((current - 1) * size, current * size), total: list.length, size, current }
}

const jobs: JobInfo[] = [
  { id: 1, name: '禅道缺陷同步', status: 1, handlerName: 'zentaoSyncJob', handlerParam: '', cronExpression: '0 0/15 * * * ?', retryCount: 1, retryInterval: 1000 },
  { id: 2, name: '待修复缺陷提醒', status: 1, handlerName: 'pendingBugNotifyJob', handlerParam: '', cronExpression: '0 0 9 * * ?', retryCount: 0, retryInterval: 0 },
  { id: 3, name: '修复任务超时巡检', status: 0, handlerName: 'fixTaskTimeoutJob', handlerParam: '', cronExpression: '0 0/30 * * * ?', retryCount: 1, retryInterval: 1000 }
]

const logs: JobLog[] = [
  { id: 1, jobId: 1, handlerName: 'zentaoSyncJob', executeIndex: 1, beginTime: new Date().toISOString(), endTime: new Date().toISOString(), duration: 320, status: 1, result: '禅道同步完成：拉取 12 条' }
]

export function pageJobs(q: PageQuery): Promise<R<PageResult<JobInfo>>> {
  if (USE_MOCK) return Promise.resolve(ok(wrap([...jobs], q)))
  return http.get('/jobs', { params: q })
}

export function saveJob(data: JobInfo): Promise<R<JobInfo>> {
  if (USE_MOCK) {
    const row = { ...data, id: data.id || jobs.length + 1 }
    const index = jobs.findIndex(item => item.id === row.id)
    if (index >= 0) jobs[index] = row
    else jobs.push(row)
    return Promise.resolve(ok(row))
  }
  return data.id ? http.put(`/jobs/${data.id}`, data) : http.post('/jobs', data)
}

export function deleteJob(id: number): Promise<R<void>> {
  if (USE_MOCK) {
    const index = jobs.findIndex(item => item.id === id)
    if (index >= 0) jobs.splice(index, 1)
    return Promise.resolve(ok(undefined))
  }
  return http.delete(`/jobs/${id}`)
}

export function updateJobStatus(id: number, status: number): Promise<R<void>> {
  if (USE_MOCK) {
    const row = jobs.find(item => item.id === id)
    if (row) row.status = status
    return Promise.resolve(ok(undefined))
  }
  return http.put(`/jobs/${id}/status`, null, { params: { status } })
}

export function triggerJob(id: number): Promise<R<string>> {
  if (USE_MOCK) return Promise.resolve(ok('Mock 模式：任务已触发'))
  return http.put(`/jobs/${id}/trigger`)
}

export function nextJobTimes(id: number, count = 5): Promise<R<string[]>> {
  if (USE_MOCK) return Promise.resolve(ok([new Date(Date.now() + 60000).toISOString()]))
  return http.get(`/jobs/${id}/next-times`, { params: { count } })
}

export function jobHandlers(): Promise<R<string[]>> {
  if (USE_MOCK) return Promise.resolve(ok(['demoJob', 'zentaoSyncJob', 'pendingBugNotifyJob', 'fixTaskTimeoutJob']))
  return http.get('/jobs/handlers')
}

export function syncJobs(): Promise<R<void>> {
  if (USE_MOCK) return Promise.resolve(ok(undefined))
  return http.post('/jobs/sync')
}

export function pageJobLogs(q: JobLogQuery): Promise<R<PageResult<JobLog>>> {
  if (USE_MOCK) return Promise.resolve(ok(wrap([...logs], q)))
  return http.get('/jobs/logs', { params: q })
}
