import { TASK_STATUS_OPTIONS } from '../config/listFilters'
import type { FixTask } from '../types'

type TagType = 'info' | 'primary' | 'success' | 'warning' | 'danger'

const labels: Record<string, string> = Object.fromEntries(TASK_STATUS_OPTIONS.map(s => [s.value, s.label]))
const types: Record<string, TagType> = {
  CREATED: 'info', ASSIGNED: 'warning', FIXING: 'primary',
  REVIEWING: 'success', LOCAL_FIXED: 'success', FIXED: 'success', FAILED: 'danger', PENDING: 'info'
}

export const taskStatusLabel = (s: string) => labels[s] || s || '-'
export const taskStatusType = (s: string): TagType => types[s] || 'info'
export const isReviewable = (s: string) => s === 'LOCAL_FIXED' || s === 'REVIEWING'
export const isReworkable = (s: string) => isReviewable(s) || s === 'FAILED' || s === 'PENDING'
export const isChatReadonly = (s: string) => s === 'CANCELLED' || s === 'SUPERSEDED'
/** 本地已确认修复或解决的缺陷，需重新打开后才能再次修复 */
export const isBugDone = (s?: string | null) => s === 'FIXED' || s === 'RESOLVED' || s === 'AI_RESOLVED'
export const roundLabel = (t: FixTask) => t.round ? `第 ${t.round} 轮` : ''
