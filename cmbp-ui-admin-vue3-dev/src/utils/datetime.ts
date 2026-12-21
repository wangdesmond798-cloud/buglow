/** 列表/详情统一时间展示：去掉 T，截到分钟 */
export function formatDateTime(value?: string | number | Date | number[] | null): string {
  if (value == null || value === '') return '-'

  // Jackson 偶发把 LocalDateTime 序列化成 [y,m,d,h,mi,s]
  if (Array.isArray(value) && value.length >= 5) {
    const [y, m, d, h, mi] = value
    const pad = (n: number) => String(n).padStart(2, '0')
    return `${y}-${pad(m)}-${pad(d)} ${pad(h)}:${pad(mi)}`
  }

  let text = ''
  if (value instanceof Date) {
    if (Number.isNaN(value.getTime())) return '-'
    const pad = (n: number) => String(n).padStart(2, '0')
    text = `${value.getFullYear()}-${pad(value.getMonth() + 1)}-${pad(value.getDate())} ${pad(value.getHours())}:${pad(value.getMinutes())}`
    return text
  }

  text = String(value).trim()
  if (!text) return '-'

  text = text
    .replace('T', ' ')
    .replace(/\.\d+/, '') // 去掉毫秒
    .replace(/Z$/, '')
    .replace(/[+-]\d{2}:\d{2}$/, '')

  return text.length >= 16 ? text.slice(0, 16) : text
}
