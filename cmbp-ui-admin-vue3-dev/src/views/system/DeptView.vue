<template>
  <div class="page-card">
    <FuzzySearch
      v-model="fuzzyKeyword"
      :settings="fuzzySettings"
      @search="() => {}"
    />

    <div class="toolbar">
      <span class="toolbar-title">部门列表</span>
      <el-divider direction="vertical" />
      <el-button type="success" @click="openCreate()">新增部门</el-button>
    </div>

    <el-table :data="filteredTree" v-loading="loading" stripe border row-key="id"
      :tree-props="{ children: 'children' }" default-expand-all style="width: 100%">
      <el-table-column prop="name" label="部门名称" min-width="220" />
      <el-table-column prop="code" label="编码" width="150" />
      <el-table-column prop="leader" label="负责人" width="120" />
      <el-table-column prop="sort" label="排序" width="80" />
      <el-table-column label="状态" width="90">
        <template #default="{ row }">
          <el-tag :type="row.enabled === 1 ? 'success' : 'danger'" size="small">{{ row.enabled === 1 ? '启用' : '停用' }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="240" min-width="240" fixed="right" class-name="col-actions">
        <template #default="{ row }">
          <div class="table-actions">
            <el-button link type="primary" @click="openCreate(row as SysDept)">新增子部门</el-button>
            <el-button link type="primary" @click="openEdit(row as SysDept)">编辑</el-button>
            <el-button link type="danger" @click="remove(row as SysDept)">删除</el-button>
          </div>
        </template>
      </el-table-column>
    </el-table>

    <el-dialog v-model="dialog" :title="form.id ? '编辑部门' : '新增部门'" width="480px">
      <el-form :model="form" label-width="90px">
        <el-form-item label="上级部门">
          <el-select v-model="form.parentId" clearable placeholder="顶级" style="width: 100%">
            <el-option label="顶级部门" :value="0" />
            <el-option v-for="d in rows" :key="d.id" :label="d.name" :value="d.id!" :disabled="form.id === d.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="名称" required><el-input v-model="form.name" /></el-form-item>
        <el-form-item label="编码"><el-input v-model="form.code" /></el-form-item>
        <el-form-item label="负责人"><el-input v-model="form.leader" /></el-form-item>
        <el-form-item label="排序"><el-input-number v-model="form.sortVal" :min="0" /></el-form-item>
        <el-form-item label="状态"><el-switch v-model="form.enabled" :active-value="1" :inactive-value="0" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialog = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="save">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { reactive, ref, computed } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import type { SysDept } from '../../types'
import { createDept, deleteDept, listDepts, updateDept } from '../../api'
import FuzzySearch from '../../components/FuzzySearch.vue'
import { fuzzyFilterTree } from '../../config/fuzzySearch'
import { globalFuzzyConfig } from '../../store/theme'

type DeptForm = Omit<SysDept, 'sort'> & { sortVal: number }
const fuzzySettings = computed(() => globalFuzzyConfig())
const fuzzyKeyword = ref('')
const rows = ref<SysDept[]>([])
const loading = ref(false)
const saving = ref(false)
const dialog = ref(false)
const form = reactive<DeptForm>(emptyForm())
const tree = computed(() => buildTree(rows.value))
const filteredTree = computed(() =>
  fuzzyFilterTree(
    tree.value as unknown as Record<string, unknown>[],
    fuzzyKeyword.value,
    ['name', 'code', 'leader'],
    'children'
  ) as unknown as SysDept[]
)

function emptyForm(): DeptForm {
  return { parentId: 0, name: '', code: '', leader: '', sortVal: 0, enabled: 1 }
}

function buildTree(list: SysDept[]): SysDept[] {
  const map = new Map<number, SysDept>()
  list.forEach(d => map.set(d.id!, { ...d, children: [] }))
  const roots: SysDept[] = []
  list.forEach(d => {
    const node = map.get(d.id!)!
    const parent = map.get(d.parentId || 0)
    if (parent && parent !== node) parent.children!.push(node)
    else roots.push(node)
  })
  return roots
}

function load() {
  loading.value = true
  listDepts().then(r => { rows.value = r.data || [] }).finally(() => { loading.value = false })
}

function openCreate(parent?: SysDept) {
  Object.assign(form, emptyForm(), { parentId: parent?.id || 0 })
  dialog.value = true
}

function openEdit(dept: SysDept) {
  Object.assign(form, { ...dept, sortVal: dept.sort || 0 })
  dialog.value = true
}

async function save() {
  saving.value = true
  try {
    const payload: SysDept = { ...form, sort: form.sortVal } as SysDept
    delete (payload as any).sortVal
    if (form.id) await updateDept(form.id, payload)
    else await createDept(payload)
    ElMessage.success('保存成功')
    dialog.value = false
    load()
  } finally {
    saving.value = false
  }
}

async function remove(dept: SysDept) {
  await ElMessageBox.confirm(`确认删除部门 ${dept.name}？`, '提示', { type: 'warning' })
  await deleteDept(dept.id!)
  ElMessage.success('已删除')
  load()
}

load()
</script>
