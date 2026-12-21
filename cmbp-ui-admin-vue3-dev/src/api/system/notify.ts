import type {
  NotifyMessage,
  NotifyMessageQuery,
  NotifySendRequest,
  NotifyTemplate,
  PageQuery,
  PageResult,
  R
} from '../../types'
import http from '../http'

const USE_MOCK = import.meta.env.VITE_USE_MOCK === 'true'
const ok = <T>(data: T): R<T> => ({ code: 0, message: 'ok', data })
const wrap = <T>(list: T[], q: PageQuery): PageResult<T> => {
  const current = Number(q.pageNum || 1)
  const size = Number(q.pageSize || 10)
  return { records: list.slice((current - 1) * size, current * size), total: list.length, size, current }
}

const templates: NotifyTemplate[] = [
  { id: 1, name: '待修复缺陷提醒', code: 'PENDING_BUG_REMIND', type: 1, nickname: 'BugFlow', content: '当前共有 ${count} 条待修复缺陷，请及时处理。', status: 1 },
  { id: 2, name: '修复任务超时', code: 'FIX_TASK_TIMEOUT', type: 2, nickname: 'BugFlow', content: '有 ${count} 条修复任务已超时并退回待处理。', status: 1 }
]

const messages: NotifyMessage[] = [
  { id: 1, userId: 1, templateCode: 'SYSTEM', templateNickname: 'BugFlow', templateContent: '欢迎使用 BugFlow，消息提醒功能已启用。', templateType: 1, readStatus: 0, createdAt: new Date().toISOString() },
  { id: 2, userId: 1, templateCode: 'PENDING_BUG_REMIND', templateNickname: 'BugFlow', templateContent: '当前共有 3 条待修复缺陷，请及时处理。', templateType: 1, readStatus: 1, readTime: new Date().toISOString(), createdAt: new Date().toISOString() }
]

export function pageNotifyTemplates(q: PageQuery): Promise<R<PageResult<NotifyTemplate>>> {
  if (USE_MOCK) return Promise.resolve(ok(wrap(templates, q)))
  return http.get('/notify/templates', { params: q })
}

export function saveNotifyTemplate(data: NotifyTemplate): Promise<R<NotifyTemplate>> {
  if (USE_MOCK) {
    const row = { ...data, id: data.id || templates.length + 1 }
    const index = templates.findIndex(item => item.id === row.id)
    if (index >= 0) templates[index] = row
    else templates.push(row)
    return Promise.resolve(ok(row))
  }
  return data.id ? http.put(`/notify/templates/${data.id}`, data) : http.post('/notify/templates', data)
}

export function deleteNotifyTemplate(id: number): Promise<R<void>> {
  if (USE_MOCK) {
    const index = templates.findIndex(item => item.id === id)
    if (index >= 0) templates.splice(index, 1)
    return Promise.resolve(ok(undefined))
  }
  return http.delete(`/notify/templates/${id}`)
}

export function sendNotify(data: NotifySendRequest): Promise<R<NotifyMessageLike>> {
  if (USE_MOCK) {
    const row: NotifyMessage = {
      id: messages.length + 1,
      userId: data.userId,
      templateCode: data.templateCode || 'CUSTOM',
      templateNickname: 'BugFlow',
      templateContent: data.content || '测试消息',
      templateType: data.type || 1,
      readStatus: 0,
      createdAt: new Date().toISOString()
    }
    messages.unshift(row)
    return Promise.resolve(ok(row))
  }
  return http.post('/notify/send', data)
}

type NotifyMessageLike = NotifyMessage | null

export function pageNotifyMessages(q: NotifyMessageQuery): Promise<R<PageResult<NotifyMessage>>> {
  if (USE_MOCK) return Promise.resolve(ok(wrap([...messages], q)))
  return http.get('/notify/messages', { params: q })
}

export function pageMyNotifyMessages(q: NotifyMessageQuery): Promise<R<PageResult<NotifyMessage>>> {
  if (USE_MOCK) return Promise.resolve(ok(wrap(messages.filter(item => item.userId === 1), q)))
  return http.get('/notify/my', { params: q })
}

export function unreadNotifyCount(): Promise<R<number>> {
  if (USE_MOCK) return Promise.resolve(ok(messages.filter(item => item.userId === 1 && item.readStatus === 0).length))
  return http.get('/notify/my/unread-count')
}

export function latestNotifyMessages(size = 10): Promise<R<NotifyMessage[]>> {
  if (USE_MOCK) return Promise.resolve(ok(messages.slice(0, size)))
  return http.get('/notify/my/latest', { params: { size } })
}

export function markNotifyRead(ids: number[]): Promise<R<void>> {
  if (USE_MOCK) {
    ids.forEach(id => {
      const row = messages.find(item => item.id === id)
      if (row) {
        row.readStatus = 1
        row.readTime = new Date().toISOString()
      }
    })
    return Promise.resolve(ok(undefined))
  }
  return http.put('/notify/my/read', ids)
}

export function markAllNotifyRead(): Promise<R<void>> {
  if (USE_MOCK) {
    messages.forEach(row => {
      row.readStatus = 1
      row.readTime = new Date().toISOString()
    })
    return Promise.resolve(ok(undefined))
  }
  return http.put('/notify/my/read-all')
}
