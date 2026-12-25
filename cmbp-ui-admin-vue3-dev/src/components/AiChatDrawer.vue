<template>
  <el-drawer
    v-model="visible"
    :title="`AI 修复对话 · 任务 #${taskId || '-'}`"
    size="640px"
    :close-on-click-modal="false"
    @open="loadHistory"
  >
    <template #header>
      <div class="chat-header">
        <span class="chat-title">AI 修复对话</span>
        <el-tag v-if="taskId" size="small" type="info" effect="plain">任务 #{{ taskId }}</el-tag>
        <el-tag v-if="chatId" size="small" type="success" effect="plain">会话已连接</el-tag>
      </div>
    </template>

    <div class="chat-body" ref="bodyRef">
      <el-alert
        type="info"
        :closable="false"
        show-icon
        title="下方展示 Cursor 每轮改了什么、如何修改；可继续输入补充条件，AI 会在同一会话中接着改。"
      />
      <div v-for="msg in messages" :key="msg.id" class="msg-row" :class="msg.role.toLowerCase()">
        <div class="msg-avatar">{{ roleLabel(msg.role) }}</div>
        <div class="msg-main">
          <div class="msg-meta">
            <span class="msg-role">{{ roleName(msg.role) }}</span>
            <span class="msg-time">{{ msg.createdAt || '' }}</span>
          </div>
          <div v-if="msg.role === 'USER'" class="msg-content">{{ msg.content || '-' }}</div>
          <div v-else class="msg-content md-body" v-html="renderMarkdown(msg.content || '')"></div>
          <div v-if="msg.changedFiles" class="msg-files">
            <div class="files-label">本轮变更文件</div>
            <div class="files-value">{{ msg.changedFiles }}</div>
          </div>
          <div v-if="msg.errorMessage" class="msg-error">原因：{{ msg.errorMessage }}</div>
        </div>
      </div>
      <div v-if="!messages.length && !loading" class="chat-empty">
        <el-empty description="暂无对话记录" :image-size="60" />
      </div>
    </div>

    <template #footer>
      <div class="chat-footer">
        <el-input
          v-model="input"
          type="textarea"
          :rows="3"
          :disabled="sending"
          placeholder="输入补充要求，例如：还要处理空指针、把校验放到 service 层、增加一个单元测试……"
          @keydown.enter.ctrl.prevent="submit"
        />
        <div class="chat-actions">
          <span class="chat-tip">Ctrl + Enter 发送 · 只改本地工作区，不自动提交推送</span>
          <el-button type="primary" :loading="sending" :disabled="!input.trim()" @click="submit">发送</el-button>
        </div>
      </div>
    </template>
  </el-drawer>
</template>

<script setup lang="ts">
import { nextTick, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { getChatHistory, sendChat } from '../api'
import type { ChatResponse, FixChatMessage } from '../types'

const visible = ref(false)
const taskId = ref<number | null>(null)
const chatId = ref<string>('')
const messages = ref<FixChatMessage[]>([])
const input = ref('')
const loading = ref(false)
const sending = ref(false)
const bodyRef = ref<HTMLElement | null>(null)

function open(id: number | null, currentChatId?: string) {
  taskId.value = id
  chatId.value = currentChatId || ''
  input.value = ''
  visible.value = true
}

function close() {
  visible.value = false
}

defineExpose({ open, close })

function roleLabel(role: string) {
  return role === 'USER' ? '我' : role === 'ASSISTANT' ? 'AI' : '系'
}

function roleName(role: string) {
  return role === 'USER' ? '我' : role === 'ASSISTANT' ? 'Cursor AI' : '系统'
}

/** 转义 HTML，避免 AI 输出中的标签被当作真实 HTML 执行 */
function escapeHtml(text: string): string {
  return text
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&#39;')
}

/** 行内 Markdown：行内代码 / 链接 / 加粗 / 斜体 */
function renderInline(text: string): string {
  const codes: string[] = []
  let s = escapeHtml(text)
  s = s.replace(/`([^`]+)`/g, (_m, code: string) => {
    codes.push(`<code class="md-inline-code">${code}</code>`)
    return `\u0000${codes.length - 1}\u0000`
  })
  s = s.replace(/\[([^\]]+)\]\(([^)]+)\)/g, (_m, label: string, href: string) => {
    return `<a class="md-link" href="${href}" target="_blank" rel="noopener noreferrer">${label}</a>`
  })
  s = s.replace(/\*\*([^*]+)\*\*/g, '<strong>$1</strong>')
  s = s.replace(/(^|[^*])\*([^*]+)\*/g, '$1<em>$2</em>')
  s = s.replace(/\u0000(\d+)\u0000/g, (_m, i: string) => codes[Number(i)] || '')
  return s
}

/** 块级 Markdown：代码块 / 标题 / 多级列表 / 段落 */
function renderMarkdown(md: string): string {
  const lines = md.replace(/\r\n?/g, '\n').split('\n')
  const out: string[] = []
  const stack: Array<{ indent: number; tag: 'ul' | 'ol'; liOpen: boolean }> = []

  const closeTop = () => {
    const top = stack[stack.length - 1]
    if (top?.liOpen) {
      out.push('</li>')
      top.liOpen = false
    }
  }
  const closeAll = () => {
    while (stack.length) {
      closeTop()
      const lvl = stack.pop()!
      out.push(`</${lvl.tag}>`)
    }
  }

  let i = 0
  while (i < lines.length) {
    const line = lines[i]

    // 代码块
    if (/^\s*```/.test(line)) {
      closeAll()
      const buf: string[] = []
      i++
      while (i < lines.length && !/^\s*```/.test(lines[i])) {
        buf.push(lines[i])
        i++
      }
      i++
      out.push(`<pre class="md-code-block"><code>${escapeHtml(buf.join('\n'))}</code></pre>`)
      continue
    }

    // 标题
    const h = line.match(/^\s*(#{1,6})\s+(.*)$/)
    if (h) {
      closeAll()
      const n = h[1].length
      out.push(`<h${n} class="md-h md-h${n}">${renderInline(h[2])}</h${n}>`)
      i++
      continue
    }

    // 列表项（支持嵌套）
    const li = line.match(/^(\s*)([-*+]|\d+\.)\s+(.*)$/)
    if (li) {
      const indent = li[1].replace(/\t/g, '  ').length
      const tag: 'ul' | 'ol' = /\d+\./.test(li[2]) ? 'ol' : 'ul'
      while (stack.length && stack[stack.length - 1].indent > indent) {
        closeTop()
        const lvl = stack.pop()!
        out.push(`</${lvl.tag}>`)
      }
      const top = stack[stack.length - 1]
      if (!top || top.indent < indent) {
        out.push(`<${tag} class="md-list">`)
        stack.push({ indent, tag, liOpen: false })
      } else if (top.tag !== tag) {
        closeTop()
        const lvl = stack.pop()!
        out.push(`</${lvl.tag}>`)
        out.push(`<${tag} class="md-list">`)
        stack.push({ indent, tag, liOpen: false })
      }
      closeTop()
      out.push(`<li>${renderInline(li[3])}`)
      stack[stack.length - 1].liOpen = true
      i++
      continue
    }

    // 空行
    if (!line.trim()) {
      i++
      continue
    }

    // 普通段落
    closeAll()
    out.push(`<p class="md-p">${renderInline(line)}</p>`)
    i++
  }
  closeAll()
  return out.join('')
}

async function scrollBottom() {
  await nextTick()
  const el = bodyRef.value
  if (el) el.scrollTop = el.scrollHeight
}

async function loadHistory() {
  if (!taskId.value) {
    messages.value = []
    return
  }
  loading.value = true
  try {
    const res = await getChatHistory(taskId.value)
    messages.value = res.data || []
    await scrollBottom()
  } catch (e: unknown) {
    const err = e as { response?: { data?: { message?: string } }; message?: string }
    ElMessage.error(err.response?.data?.message || err.message || '加载对话历史失败')
  } finally {
    loading.value = false
  }
}

async function submit() {
  if (!taskId.value || sending.value || !input.value.trim()) return
  const text = input.value.trim()
  sending.value = true
  input.value = ''
  messages.value.push({
    id: Date.now(),
    taskId: taskId.value,
    role: 'USER',
    content: text,
    createdAt: new Date().toISOString()
  })
  await scrollBottom()
  try {
    const res = await sendChat(taskId.value, text)
    const data: ChatResponse = res.data
    if (data.chatId) chatId.value = data.chatId
    messages.value.push({
      id: Date.now() + 1,
      taskId: taskId.value,
      role: 'ASSISTANT',
      content: data.content,
      changedFiles: data.changedFiles,
      execSucceeded: data.execSucceeded,
      errorMessage: data.errorMessage,
      durationMs: data.durationMs,
      createdAt: new Date().toISOString()
    })
    await scrollBottom()
  } catch (e: unknown) {
    const err = e as { response?: { data?: { message?: string } }; message?: string }
    messages.value.push({
      id: Date.now() + 2,
      taskId: taskId.value,
      role: 'SYSTEM',
      content: '发送失败：' + (err.response?.data?.message || err.message || '请求失败'),
      createdAt: new Date().toISOString()
    })
    await scrollBottom()
  } finally {
    sending.value = false
  }
}
</script>

<style scoped>
.chat-header {
  display: flex;
  align-items: center;
  gap: 8px;
}
.chat-title {
  font-size: 16px;
  font-weight: 600;
  color: var(--bf-text, #0f172a);
}
.chat-body {
  height: calc(100vh - 220px);
  overflow-y: auto;
  padding: 4px 4px 12px;
}
.msg-row {
  display: flex;
  gap: 10px;
  margin-top: 14px;
}
.msg-row.user {
  flex-direction: row-reverse;
}
.msg-avatar {
  flex: 0 0 32px;
  height: 32px;
  border-radius: 50%;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 12px;
  font-weight: 600;
  color: #fff;
  background: var(--el-color-primary);
}
.msg-row.assistant .msg-avatar {
  background: var(--bf-vib-grad, var(--bf-primary));
  box-shadow: 0 4px 12px color-mix(in srgb, var(--bf-primary) 34%, transparent);
}
.msg-row.system .msg-avatar {
  background: var(--bf-muted, #94a3b8);
}
.msg-main {
  max-width: 78%;
  padding: 10px 12px;
  border-radius: calc(var(--bf-radius, 8px) + 4px);
  background: var(--bf-card-bg, #151e2e);
  border: 1px solid color-mix(in srgb, var(--bf-primary) 16%, var(--bf-border, #e2e8f0));
  box-shadow: var(--bf-shadow, 0 6px 18px rgb(0 0 0 / 0.16));
}
/* 用户消息保留气泡 */
.msg-row.user .msg-main {
  background: color-mix(in srgb, var(--bf-primary) 12%, var(--bf-card-bg, #151e2e));
  border-color: color-mix(in srgb, var(--bf-primary) 32%, var(--bf-border, #e2e8f0));
}
/* AI / 系统回复：取消气泡，改为满宽正文流，像正常 AI 反馈一样展示 */
.msg-row.assistant .msg-avatar,
.msg-row.system .msg-avatar {
  display: none;
}
.msg-row.assistant .msg-main,
.msg-row.system .msg-main {
  max-width: 100%;
  width: 100%;
  padding: 0;
  background: transparent;
  border: none;
  box-shadow: none;
}
.msg-row.assistant .msg-meta,
.msg-row.system .msg-meta {
  margin-bottom: 4px;
  padding-bottom: 6px;
  border-bottom: 1px solid color-mix(in srgb, var(--bf-primary) 14%, var(--bf-border, #e2e8f0));
}
.msg-meta {
  display: flex;
  gap: 8px;
  align-items: center;
  margin-bottom: 6px;
}
.msg-role {
  font-size: 12px;
  font-weight: 600;
  color: var(--bf-text, #0f172a);
}
.msg-time {
  font-size: 11px;
  color: var(--bf-muted, #94a3b8);
}
.msg-content {
  font-size: 13px;
  line-height: 1.7;
  white-space: pre-wrap;
  word-break: break-word;
  color: var(--bf-text, #0f172a);
}
/* Markdown 正文排版（v-html 内容需穿透 scoped） */
.md-body :deep(.md-p) {
  margin: 0 0 8px;
}
.md-body :deep(.md-h) {
  margin: 12px 0 6px;
  font-weight: 600;
  line-height: 1.5;
  color: var(--bf-text, #0f172a);
}
.md-body :deep(.md-h1) { font-size: 17px; }
.md-body :deep(.md-h2) { font-size: 15px; }
.md-body :deep(.md-h3) { font-size: 14px; }
.md-body :deep(.md-list) {
  margin: 6px 0 8px;
  padding-left: 20px;
  list-style: disc;
}
.md-body :deep(ol.md-list) { list-style: decimal; }
.md-body :deep(.md-list .md-list) { margin: 2px 0; }
.md-body :deep(.md-list li) {
  margin: 3px 0;
  padding-left: 2px;
}
.md-body :deep(.md-inline-code) {
  padding: 1px 5px;
  border-radius: 4px;
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-size: 12px;
  color: var(--bf-primary, #0b7285);
  background: color-mix(in srgb, var(--bf-primary) 10%, var(--bf-card-bg, #151e2e));
  border: 1px solid color-mix(in srgb, var(--bf-primary) 18%, var(--bf-border, #e2e8f0));
}
.md-body :deep(.md-code-block) {
  margin: 8px 0;
  padding: 10px 12px;
  border-radius: var(--bf-radius, 8px);
  overflow-x: auto;
  background: color-mix(in srgb, var(--bf-primary) 6%, var(--bf-card-bg, #151e2e));
  border: 1px solid color-mix(in srgb, var(--bf-primary) 16%, var(--bf-border, #e2e8f0));
}
.md-body :deep(.md-code-block code) {
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-size: 12px;
  line-height: 1.6;
  color: var(--bf-text, #0f172a);
}
.md-body :deep(.md-link) {
  color: var(--bf-primary, #0b7285);
  text-decoration: underline;
}
.md-body :deep(strong) { font-weight: 600; }
.msg-files {
  margin-top: 8px;
  padding: 8px 10px;
  border-radius: 6px;
  background: var(--bf-primary-soft, rgba(11, 114, 133, 0.06));
}
.files-label {
  font-size: 11px;
  color: var(--bf-muted, #64748b);
  margin-bottom: 4px;
}
.files-value {
  font-size: 12px;
  line-height: 1.6;
  word-break: break-all;
  color: var(--bf-text, #0f172a);
}
.msg-error {
  margin-top: 8px;
  font-size: 12px;
  color: var(--el-color-danger, #dc2626);
}
.chat-empty {
  margin-top: 40px;
}
.chat-footer {
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.chat-actions {
  display: flex;
  justify-content: space-between;
  align-items: center;
}
.chat-tip {
  font-size: 11px;
  color: var(--bf-muted, #94a3b8);
}
</style>
