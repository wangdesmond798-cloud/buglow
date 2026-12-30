<template>
  <el-drawer v-model="visible" :title="detail ? `任务 #${detail.task.id} 详情` : '任务详情'" size="min(720px, 100vw)" append-to-body>
    <div v-if="detail" class="task-detail">
      <div class="detail-title">{{ detail.task.bugTitle || `缺陷 #${detail.task.sourceBugId ?? detail.task.bugId}` }}</div>
      <el-descriptions :column="2" border size="small">
        <el-descriptions-item label="缺陷编号">{{ detail.task.sourceBugId ?? detail.task.bugId }}</el-descriptions-item>
        <el-descriptions-item label="轮次">
          {{ roundLabel(detail.task) || '-' }}<template v-if="detail.task.totalRounds">（共 {{ detail.task.totalRounds }} 轮）</template>
        </el-descriptions-item>
        <el-descriptions-item label="状态">
          <el-tag size="small" :type="taskStatusType(detail.task.status)">
            {{ detail.task.runState === 'QUEUED' ? '排队中' : taskStatusLabel(detail.task.status) }}
          </el-tag>
        </el-descriptions-item>
        <el-descriptions-item label="执行人">{{ detail.task.assignee || '-' }}</el-descriptions-item>
        <el-descriptions-item label="工作分支" :span="2">{{ detail.task.workBranch || '-' }}（基准 {{ detail.task.baseBranch || '-' }}）</el-descriptions-item>
        <el-descriptions-item v-if="!pkg" label="验收标准" :span="2">{{ detail.task.acceptance || '-' }}</el-descriptions-item>
      </el-descriptions>

      <el-alert v-if="detail.task.supersededBy" type="info" :closable="false" show-icon>
        <template #title>
          本轮已被任务 #{{ detail.task.supersededBy }} 替代
          <el-button link type="primary" @click="open(detail.task.supersededBy)">查看最新一轮</el-button>
        </template>
      </el-alert>

      <section>
        <h4>执行过程</h4>
        <div class="detail-process">
          <span>排队、调度、Agent 选型与代码改动的完整步骤统一记录在 AI 对话中。</span>
          <el-button link type="primary" @click="emit('chat', detail.task)">在 AI 对话中查看</el-button>
        </div>
      </section>

      <template v-if="detail.result">
        <el-alert
          v-if="detail.result.errorMessage && detail.result.testPassed !== 1"
          type="error" :closable="false" show-icon :title="detail.result.errorMessage"
        />
        <template v-if="pkg">
          <section>
            <h4>改动摘要 <small v-if="detail.result.durationMs">耗时 {{ Math.round(detail.result.durationMs / 1000) }} 秒</small></h4>
            <div class="pre">{{ pkg.summary }}</div>
          </section>
          <section>
            <h4>变更文件（{{ pkg.files.length }}）<small v-if="pkg.filesSource === 'summary'">从 AI 说明中提取</small></h4>
            <ul v-if="pkg.files.length" class="files"><li v-for="f in pkg.files" :key="f">{{ f }}</li></ul>
            <div v-else class="muted">未识别到变更文件</div>
          </section>
          <section>
            <h4>风险点</h4>
            <ul class="points risks"><li v-for="r in pkg.risks" :key="r">{{ r }}</li></ul>
          </section>
          <section>
            <h4>建议测点</h4>
            <ul class="points"><li v-for="t in pkg.testPoints" :key="t">{{ t }}</li></ul>
          </section>
          <section class="checks-box">
            <ReviewChecks :task-id="detail.task.id" :pkg="pkg" :editable="isReviewable(detail.task.status)" />
          </section>
        </template>
        <section v-else>
          <h4>修复结果</h4>
          <div class="pre">{{ detail.result.testSummary || '-' }}</div>
          <div class="pre muted">{{ detail.result.changedFiles }}</div>
        </section>
        <el-collapse v-if="pkg">
          <el-collapse-item title="原始结果" name="raw">
            <div class="pre">{{ detail.result.testSummary || '-' }}</div>
            <div v-if="detail.result.commitList" class="pre muted">提交：{{ detail.result.commitList }}</div>
            <div v-if="detail.result.errorMessage" class="pre muted">说明：{{ detail.result.errorMessage }}</div>
          </el-collapse-item>
        </el-collapse>
      </template>
      <el-empty v-else-if="!detail.task.runState" description="尚未回传修复结果" :image-size="60" />

      <section>
        <h4>留言与复核意见</h4>
        <div v-for="c in detail.comments || []" :key="c.id" class="comment">
          <div class="comment-head">
            <el-tag size="small" :type="kinds[c.kind]?.type || 'info'" effect="plain">{{ kinds[c.kind]?.label || c.kind }}</el-tag>
            <span>{{ c.author }}</span>
            <span class="muted">{{ formatDateTime(c.createdAt) }}</span>
          </div>
          <div v-if="c.content" class="pre">{{ c.content }}</div>
        </div>
        <div v-if="!detail.comments?.length" class="muted">暂无留言</div>
        <el-input v-model="draft" type="textarea" :rows="2" maxlength="4000" placeholder="记录验证情况或备注，不会发给 AI" class="comment-input" />
        <el-button size="small" :disabled="!draft.trim()" :loading="sending" @click="send">发表留言</el-button>
      </section>
    </div>
    <template v-if="detail && withActions" #footer>
      <el-button @click="emit('chat', detail.task)">AI 对话</el-button>
      <el-button v-if="isReworkable(detail.task.status) && !isBugDone(detail.task.bugFixStatus)" type="warning" plain @click="act('rework')">
        {{ isReviewable(detail.task.status) ? '重新修改' : '继续修复' }}
      </el-button>
      <el-button v-if="isReviewable(detail.task.status)" type="primary" @click="act('review')">复核</el-button>
    </template>
  </el-drawer>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import { addTaskComment, getTask } from '../api/bugflow'
import type { FixTask, TaskComment, TaskDetail } from '../types'
import { formatDateTime } from '../utils'
import { isBugDone, isReviewable, isReworkable, roundLabel, taskStatusLabel, taskStatusType } from '../utils/task'
import ReviewChecks from './ReviewChecks.vue'

defineProps<{ withActions?: boolean }>()
const emit = defineEmits<{ chat: [task: FixTask]; rework: [task: FixTask]; review: [task: FixTask] }>()

const kinds: Record<TaskComment['kind'], { label: string; type: 'info' | 'primary' | 'success' | 'warning' | 'danger' }> = {
  COMMENT: { label: '留言', type: 'primary' },
  APPROVE: { label: '复核通过', type: 'success' },
  FORCE_APPROVE: { label: '强制通过', type: 'warning' },
  REJECT: { label: '复核驳回', type: 'danger' },
  REWORK: { label: '返工意见', type: 'warning' },
  SYSTEM: { label: '系统', type: 'info' }
}

const visible = ref(false)
const detail = ref<TaskDetail | null>(null)
const pkg = computed(() => detail.value?.reviewPackage || null)
const draft = ref('')
const sending = ref(false)

async function open(id: number) {
  const res = await getTask(id)
  if (detail.value?.task.id !== id) {
    draft.value = ''
  }
  detail.value = res.data
  visible.value = true
}

async function reload() {
  if (!visible.value || !detail.value) return
  const id = detail.value.task.id
  try {
    const res = await getTask(id)
    if (detail.value?.task.id === id) detail.value = res.data
  } catch {
    // 保留当前内容
  }
}

async function send() {
  if (!detail.value || !draft.value.trim()) return
  const id = detail.value.task.id
  sending.value = true
  try {
    const res = await addTaskComment(id, draft.value.trim())
    if (detail.value?.task.id === id) {
      detail.value.comments = res.data
      draft.value = ''
    }
  } finally {
    sending.value = false
  }
}

function act(name: 'review' | 'rework') {
  if (!detail.value) return
  const task = detail.value.task
  visible.value = false
  if (name === 'review') emit('review', task)
  else emit('rework', task)
}

defineExpose({ open, reload })
</script>

<style scoped>
.task-detail { display: grid; gap: 16px; color: var(--bf-text, #0f172a); font-size: 14px; }
.task-detail > * { min-width: 0; }
.detail-title { font-size: 16px; font-weight: 600; }
h4 { margin: 0 0 8px; font-size: 14px; }
h4 small { margin-left: 8px; font-weight: 400; color: var(--bf-muted, #64748b); }
.pre { white-space: pre-wrap; overflow-wrap: anywhere; line-height: 1.7; }
.muted { color: var(--bf-muted, #64748b); font-size: 13px; }
.detail-process {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
  font-size: 13px;
  color: var(--bf-muted, #64748b);
}
.files, .points { margin: 0; padding-left: 20px; line-height: 1.8; overflow-wrap: anywhere; }
.files { max-height: 220px; overflow-y: auto; font-family: ui-monospace, Consolas, monospace; font-size: 13px; }
.risks li::marker { color: var(--el-color-warning); }
.checks-box { padding: 12px 14px 4px; border: 1px solid var(--bf-border, #e2e8f0); border-radius: var(--bf-radius, 8px); }
.comment { padding: 8px 0; border-bottom: 1px solid var(--bf-border, #e2e8f0); }
.comment-head { display: flex; gap: 8px; align-items: center; margin-bottom: 4px; font-size: 13px; }
.comment-input { margin: 12px 0 8px; }
</style>
