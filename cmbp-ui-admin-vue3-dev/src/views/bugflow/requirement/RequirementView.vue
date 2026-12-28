<template>
  <div class="page-card">
    <div class="project-bar">
      <el-button link type="primary" @click="backToProjects">
        <el-icon><ArrowLeft /></el-icon> 我的项目
      </el-button>
      <el-divider direction="vertical" />
      <span class="project-bar-label">当前项目</span>
      <span class="project-bar-name">{{ currentModule?.name || `项目 #${currentModuleId}` }}</span>
      <span class="project-bar-tip">
        {{ currentModule ? (currentModule.description || `负责人：${currentModule.owner || '-'}`) : '' }}
      </span>
    </div>

    <AdvancedFilter
      v-model="filterValues"
      :filters="filters"
      :settings="filterSettings"
      :modules="modules"
      @search="reload"
      @reset="reload"
    >
      <template #leading>
        <FuzzySearch
          v-model="fuzzyKeyword"
          :settings="fuzzySettings"
          :loading="loading"
          embedded
          @search="onFuzzySearch"
        />
      </template>
      <template #actions>
        <el-button type="primary" @click="openCreate">新建需求</el-button>
        <el-button :loading="syncing" @click="sync">同步禅道</el-button>
      </template>
    </AdvancedFilter>

    <el-table
      :data="requirements"
      v-loading="loading"
      :stripe="settings.striped"
      :border="settings.border"
      :size="settings.size"
      style="width: 100%"
    >
      <el-table-column v-if="settings.showIndex" type="index" label="#" width="60" />
      <template v-for="column in columns" :key="column.key">
        <el-table-column v-if="column.key === 'title'" :label="column.label" :min-width="column.minWidth">
          <template #default="{ row }">
            <el-link type="primary" @click="openDetail(row as RequirementItem)">{{ row.title }}</el-link>
          </template>
        </el-table-column>
        <el-table-column v-else-if="column.key === 'status'" :label="column.label" :width="column.width">
          <template #default="{ row }">
            <el-tag :type="statusType(row.status)" size="small">{{ statusLabel(row.status) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column v-else-if="column.key === 'priority'" :label="column.label" :width="column.width">
          <template #default="{ row }">
            <el-tag :type="priorityType(row.priority)" size="small" effect="plain">{{ row.priority || '-' }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column
          v-else-if="column.key === 'changedDate'"
          prop="changedDate"
          :label="column.label"
          :width="column.width || 160"
          class-name="col-time"
        >
          <template #default="{ row }">
            <span class="cell-time">{{ formatDateTime((row as RequirementItem).changedDate) }}</span>
          </template>
        </el-table-column>
        <el-table-column
          v-else-if="column.key === 'actions'"
          :label="column.label"
          :width="column.width || 140"
          :min-width="140"
          fixed="right"
          class-name="col-actions"
        >
          <template #default="{ row }">
            <div class="table-actions">
              <el-button link type="primary" @click="openEdit(row as RequirementItem)">编辑</el-button>
              <el-button link type="danger" @click="remove(row as RequirementItem)">删除</el-button>
            </div>
          </template>
        </el-table-column>
        <el-table-column
          v-else
          :prop="column.key"
          :label="column.label"
          :width="column.width"
          :min-width="column.minWidth"
          :fixed="column.fixed"
        />
      </template>
    </el-table>

    <div class="pager">
      <el-pagination
        background
        layout="total, sizes, prev, pager, next"
        :total="total"
        v-model:current-page="query.pageNum"
        v-model:page-size="query.pageSize"
        :page-sizes="[10, 20, 50, 100]"
        @current-change="load"
        @size-change="reload"
      />
    </div>

    <el-drawer v-model="detailVisible" :title="current?.title || '需求详情'" size="520px">
      <template v-if="current">
        <el-descriptions :column="2" border size="small">
          <el-descriptions-item label="编号">{{ current.id }}</el-descriptions-item>
          <el-descriptions-item label="禅道 ID">{{ current.sourceStoryId || '-' }}</el-descriptions-item>
          <el-descriptions-item label="项目模块">{{ current.moduleName }}</el-descriptions-item>
          <el-descriptions-item label="需求状态">{{ statusLabel(current.status) }}</el-descriptions-item>
          <el-descriptions-item label="禅道状态">{{ current.sourceStatus || '-' }}</el-descriptions-item>
          <el-descriptions-item label="优先级">{{ current.priority || '-' }}</el-descriptions-item>
          <el-descriptions-item label="负责人">{{ current.assignee || '-' }}</el-descriptions-item>
          <el-descriptions-item label="更新时间">{{ formatDateTime(current.changedDate) }}</el-descriptions-item>
        </el-descriptions>
        <h4>需求描述</h4>
        <pre class="description">{{ current.description || '暂无描述' }}</pre>
      </template>
    </el-drawer>

    <el-dialog v-model="formVisible" :title="editing ? '编辑需求' : '新建需求'" width="560px">
      <el-form label-width="90px" :model="form">
        <el-form-item label="项目模块">
          <el-select v-model="form.moduleId" placeholder="请选择项目" style="width: 100%">
            <el-option v-for="m in modules" :key="m.id" :label="m.name" :value="m.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="需求标题">
          <el-input v-model="form.title" placeholder="请输入需求标题" />
        </el-form-item>
        <el-form-item label="需求描述">
          <el-input v-model="form.description" type="textarea" :rows="3" placeholder="描述需求背景与验收要点" />
        </el-form-item>
        <el-form-item label="状态">
          <el-select v-model="form.status" style="width: 100%">
            <el-option v-for="s in statuses" :key="s.value" :label="s.label" :value="s.value" />
          </el-select>
        </el-form-item>
        <el-form-item label="优先级">
          <el-select v-model="form.priority" style="width: 100%" clearable>
            <el-option v-for="p in ['高', '中', '低']" :key="p" :label="p" :value="p" />
          </el-select>
        </el-form-item>
        <el-form-item label="负责人">
          <el-input v-model="form.assignee" placeholder="请输入负责人" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="formVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="submit">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { ArrowLeft } from '@element-plus/icons-vue'
import {
  createRequirement, deleteRequirement, getModules, getRequirements,
  runSync, updateRequirement
} from '../../../api'
import AdvancedFilter from '../../../components/AdvancedFilter.vue'
import FuzzySearch from '../../../components/FuzzySearch.vue'
import { buildFilterParams } from '../../../config/listFilters'
import { useListDesign } from '../../../hooks/useListDesign'
import type { ProjectModule, RequirementItem } from '../../../types'
import { formatDateTime } from '../../../utils'

const { settings, columns, filters, filterSettings, fuzzySettings } = useListDesign('requirements')
const fuzzyKeyword = ref('')

const modules = ref<ProjectModule[]>([])
const requirements = ref<RequirementItem[]>([])
const total = ref(0)
const loading = ref(false)
const syncing = ref(false)
const saving = ref(false)
const detailVisible = ref(false)
const formVisible = ref(false)
const editing = ref(false)
const current = ref<RequirementItem | null>(null)

const statuses = [
  { value: 'DRAFT', label: '草稿' },
  { value: 'REVIEWING', label: '评审中' },
  { value: 'DEVELOPING', label: '开发中' },
  { value: 'TESTING', label: '测试中' },
  { value: 'DONE', label: '已完成' }
]
const statusLabels: Record<string, string> = Object.fromEntries(statuses.map(s => [s.value, s.label]))
const filterValues = ref<Record<string, unknown>>({})
const form = reactive({
  id: 0,
  moduleId: 0,
  title: '',
  description: '',
  status: 'DRAFT',
  priority: '',
  assignee: ''
})

const route = useRoute()
const router = useRouter()

const currentModuleId = computed<number | ''>(() => {
  const raw = route.query.moduleId
  return raw ? Number(raw) : ''
})
const currentModule = computed(() => modules.value.find(m => m.id === currentModuleId.value))

function backToProjects() {
  void router.push({ path: '/projects' })
}

watch(
  () => route.query.moduleId,
  moduleId => {
    filterValues.value = { ...filterValues.value, moduleId: moduleId ? Number(moduleId) : '' }
    reload()
  }
)

const query = reactive({ pageNum: 1, pageSize: settings.value.pageSize })

function statusLabel(s: string) {
  return statusLabels[s] || s || '-'
}

function statusType(s: string): 'info' | 'primary' | 'success' | 'warning' {
  const map: Record<string, 'info' | 'primary' | 'success' | 'warning'> = {
    DRAFT: 'info', REVIEWING: 'warning', DEVELOPING: 'primary', TESTING: 'warning', DONE: 'success'
  }
  return map[s] || 'info'
}

function priorityType(p?: string): 'info' | 'primary' | 'warning' | 'danger' {
  const map: Record<string, 'info' | 'primary' | 'warning' | 'danger'> = {
    高: 'danger', 中: 'warning', 低: 'info'
  }
  return p ? map[p] || 'info' : 'info'
}

async function load() {
  loading.value = true
  try {
    const res = await getRequirements({
      ...buildFilterParams(filterValues.value),
      keyword: fuzzyKeyword.value,
      ...query
    })
    requirements.value = res.data.records || []
    total.value = res.data.total || 0
  } finally {
    loading.value = false
  }
}

function reload() {
  query.pageNum = 1
  load()
}

function onFuzzySearch(keyword: string) {
  fuzzyKeyword.value = keyword
  reload()
}

function resetForm(row?: RequirementItem) {
  form.id = row?.id || 0
  form.moduleId = row?.moduleId || Number(currentModuleId.value) || modules.value[0]?.id || 0
  form.title = row?.title || ''
  form.description = row?.description || ''
  form.status = row?.status || 'DRAFT'
  form.priority = row?.priority || ''
  form.assignee = row?.assignee || ''
}

function openCreate() {
  editing.value = false
  resetForm()
  formVisible.value = true
}

function openEdit(row: RequirementItem) {
  editing.value = true
  resetForm(row)
  formVisible.value = true
}

function openDetail(row: RequirementItem) {
  current.value = row
  detailVisible.value = true
}

async function submit() {
  if (!form.title.trim() || !form.moduleId) {
    ElMessage.warning('请填写项目模块与需求标题')
    return
  }
  saving.value = true
  try {
    const payload = {
      moduleId: form.moduleId,
      title: form.title.trim(),
      description: form.description,
      status: form.status,
      priority: form.priority,
      assignee: form.assignee
    }
    if (editing.value) {
      await updateRequirement(form.id, payload)
    } else {
      await createRequirement(payload)
    }
    ElMessage.success('需求已保存')
    formVisible.value = false
    await load()
  } finally {
    saving.value = false
  }
}

async function remove(row: RequirementItem) {
  await ElMessageBox.confirm(`确认删除需求「${row.title}」？`, '提示', { type: 'warning' })
  await deleteRequirement(row.id)
  ElMessage.success('需求已删除')
  await load()
}

async function sync() {
  syncing.value = true
  try {
    const res = await runSync()
    if (res.data?.error && !res.data.inserted && !res.data.updated) {
      ElMessage.warning('同步未完成：' + res.data.error)
    } else {
      const sharedPart = res.data.sharedImagesTotal !== undefined
        ? `，共享截图 +${res.data.sharedImages ?? 0} / 共 ${res.data.sharedImagesTotal} 张` : ''
      ElMessage.success(`同步完成：新增 ${res.data.inserted}（含需求 ${res.data.storyInserted || 0}），更新 ${res.data.updated}${sharedPart}`)
      await load()
    }
  } finally {
    syncing.value = false
  }
}

watch(
  () => settings.value.pageSize,
  size => {
    if (query.pageSize !== size) {
      query.pageSize = size
      reload()
    }
  }
)

onMounted(async () => {
  const res = await getModules()
  modules.value = res.data || []
  const moduleId = route.query.moduleId
  if (moduleId) {
    filterValues.value = { ...filterValues.value, moduleId: Number(moduleId) }
  }
  resetForm()
  await load()
})
</script>

<style scoped>
.description {
  white-space: pre-wrap;
  background: color-mix(in srgb, var(--bf-page-bg) 80%, var(--bf-card-bg));
  border: 1px solid var(--bf-border);
  border-radius: var(--bf-radius);
  padding: 12px;
  line-height: 1.7;
}
h4 { margin: 18px 0 8px; color: var(--bf-text); }
</style>
