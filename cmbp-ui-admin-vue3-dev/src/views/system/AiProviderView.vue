<template>
  <div class="page-card">
    <div class="provider-head">
      <div>
        <h3>AI Provider</h3>
        <p class="muted">全局热切换与配置。界面保存后立即生效，无需重启本机后端；项目可在「项目配置 → AI 与说明书」中指定默认 Provider。</p>
      </div>
      <el-button :loading="loading" @click="load">刷新</el-button>
    </div>

    <el-alert type="warning" :closable="false" show-icon class="tip-alert">
      <template #title>怎么热切换 / 自动重试？</template>
      <template #default>
        1）在下方直接修改配置 JSON 并点「保存配置」；2）到项目「配置 / AI」设为该项目默认 AI。<br />
        Cursor 支持 <code>autoRetryMax</code>（默认 1 = 失败后在同一会话自动续轮 1 次），也可以点任务中心的「继续修复」手动让 AI 接着改。<br />
        涉及本机路径的字段（<code>pythonPath</code> / <code>bridgeScript</code> / <code>command</code> / <code>localPath</code>）优先取当前电脑后端的环境变量，因此同事之间不会互相覆盖本机目录。<br />
        Orca 接入需本机安装并启动 Orca 桌面端、执行 <code>sql/patch_orca_provider.sql</code> 与 <code>sql/patch_orca_agent_routing.sql</code>，再用「检测本机环境」确认 <code>orca status --json</code> 运行时在线（CLI 未注册到 PATH 时会自动探测安装目录自带程序）。<code>agent=auto</code> 时由 Codex 无头决策者按缺陷特征从 <code>agentPool</code> 判断执行 Agent（失败自动降级规则路由）；Orca 建隔离工作树后由所选 Agent 的无头 CLI 执行，对话展示真实回复与变更文件；检测到额度/积分不足时自动冷却该 Agent 并切换到候选池中的下一个 Agent。
      </template>
    </el-alert>

    <el-table :data="providers" v-loading="loading" stripe border style="width: 100%; margin-top: 14px">
      <el-table-column prop="code" label="Code" width="110" />
      <el-table-column prop="name" label="名称" min-width="160" />
      <el-table-column prop="type" label="类型" width="170">
        <template #default="{ row }">
          <el-tag size="small" effect="plain">{{ typeLabel(row.type) }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="启用" width="100" align="center">
        <template #default="{ row }">
          <el-switch
            :model-value="row.enabled === 1"
            :disabled="!canManage"
            @change="(val: string | number | boolean) => toggle(row, Boolean(val))"
          />
        </template>
      </el-table-column>
      <el-table-column label="配置 JSON" min-width="420">
        <template #default="{ row }">
          <el-input
            v-model="drafts[row.id]"
            type="textarea"
            :rows="3"
            :disabled="!canManage"
            class="json-input"
            placeholder='例如：{"model":"composer-2.5","autoRetryMax":1,"timeoutSeconds":600}'
          />
          <div class="json-meta">
            <el-tag v-if="row.effectiveSource === 'env'" size="small" type="primary" effect="plain">本机环境变量覆盖</el-tag>
            <el-tag v-else size="small" type="info" effect="plain">共享配置</el-tag>
            <span v-if="row.effectiveConfigJson" class="muted">生效配置：{{ compact(row.effectiveConfigJson) }}</span>
          </div>
          <div class="row-actions">
            <el-button v-if="canManage" size="small" type="primary" :loading="savingId === row.id" @click="save(row)">保存配置</el-button>
            <el-button size="small" :loading="testingId === row.id" @click="test(row)">检测本机环境</el-button>
            <span v-if="testResults[row.id]" class="test-result" :class="testResults[row.id].ok ? 'ok' : 'bad'">
              {{ testResults[row.id].message }}
            </span>
          </div>
        </template>
      </el-table-column>
    </el-table>

    <el-alert v-if="!providers.length && !loading" type="info" :closable="false" show-icon
      title="尚未初始化 AI Provider 配置，请执行 sql/patch_ai_console.sql 后刷新页面。" style="margin-top: 14px" />
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { getAiProviders, saveAiProvider, testAiProvider } from '../../api'
import type { AiProvider, AiProviderTestResult } from '../../types'
import { userState } from '../../store/user'

const canManage = computed(() => ['admin', 'manager'].includes(userState.user?.role || ''))
const loading = ref(false)
const providers = ref<AiProvider[]>([])
const drafts = reactive<Record<number, string>>({})
const testResults = reactive<Record<number, AiProviderTestResult>>({})
const savingId = ref<number | null>(null)
const testingId = ref<number | null>(null)

function typeLabel(type: string) {
  const map: Record<string, string> = {
    cursor_bridge: 'cursor_bridge',
    cli: 'cli',
    openai_compatible: 'openai_compatible',
    orca_cli: 'Orca ADE（多 Agent 编排）'
  }
  return map[type] || type || '-'
}

function compact(json: string): string {
  try {
    return JSON.stringify(JSON.parse(json))
  } catch {
    return json
  }
}

async function load() {
  loading.value = true
  try {
    const res = await getAiProviders()
    providers.value = res.data || []
    providers.value.forEach(p => {
      drafts[p.id] = p.configJson || ''
    })
  } catch (e: unknown) {
    const err = e as { response?: { data?: { message?: string } }; message?: string }
    ElMessage.error(err.response?.data?.message || err.message || '加载 AI Provider 失败')
  } finally {
    loading.value = false
  }
}

async function toggle(row: AiProvider, enabled: boolean) {
  savingId.value = row.id
  try {
    await saveAiProvider(row.id, { enabled })
    ElMessage.success(`${row.name} 已${enabled ? '启用' : '停用'}，即刻生效`)
    await load()
  } catch (e: unknown) {
    const err = e as { response?: { data?: { message?: string } }; message?: string }
    ElMessage.error(err.response?.data?.message || err.message || '保存失败')
  } finally {
    savingId.value = null
  }
}

async function save(row: AiProvider) {
  const text = (drafts[row.id] || '').trim()
  if (text) {
    try {
      const parsed = JSON.parse(text)
      if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) {
        ElMessage.warning('配置必须是 JSON 对象')
        return
      }
    } catch {
      ElMessage.warning('配置 JSON 格式不正确，请检查引号与逗号')
      return
    }
  }
  savingId.value = row.id
  try {
    await saveAiProvider(row.id, { enabled: row.enabled === 1, configJson: text })
    ElMessage.success('配置已保存，下一轮一键修复 / 继续修复即刻生效')
    await load()
  } catch (e: unknown) {
    const err = e as { response?: { data?: { message?: string } }; message?: string }
    ElMessage.error(err.response?.data?.message || err.message || '保存失败')
  } finally {
    savingId.value = null
  }
}

async function test(row: AiProvider) {
  testingId.value = row.id
  try {
    const res = await testAiProvider(row.id)
    testResults[row.id] = res.data || { ok: false, message: '无检测结果' }
  } catch (e: unknown) {
    const err = e as { response?: { data?: { message?: string } }; message?: string }
    testResults[row.id] = { ok: false, message: err.response?.data?.message || err.message || '检测失败' }
  } finally {
    testingId.value = null
  }
}

onMounted(load)
</script>

<style scoped>
.provider-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
}
.provider-head h3 { margin: 2px 0 6px; }
.muted { color: var(--bf-muted, #94a3b8); font-size: 12px; }
.tip-alert { margin-top: 6px; }
.tip-alert code, .json-meta code {
  padding: 1px 5px;
  border-radius: 4px;
  font-size: 11px;
  background: color-mix(in srgb, var(--bf-primary) 10%, transparent);
  color: var(--bf-primary, #0b7285);
}
.json-input :deep(textarea) {
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-size: 11px;
  line-height: 1.5;
}
.json-meta {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-top: 6px;
  flex-wrap: wrap;
}
.json-meta .muted {
  max-width: 100%;
  word-break: break-all;
}
.row-actions {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-top: 8px;
  flex-wrap: wrap;
}
.test-result { font-size: 12px; }
.test-result.ok { color: #16a34a; }
.test-result.bad { color: #dc2626; }
</style>
