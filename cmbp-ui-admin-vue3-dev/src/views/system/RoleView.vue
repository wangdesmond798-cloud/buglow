<template>
  <div class="page-card">
    <FuzzySearch
      v-model="fuzzyKeyword"
      :settings="fuzzySettings"
      @search="() => {}"
    />

    <div class="toolbar">
      <span class="toolbar-title">角色列表</span>
      <el-divider direction="vertical" />
      <el-button type="success" @click="openCreate">新增角色</el-button>
    </div>

    <el-table :data="filteredRows" v-loading="loading" stripe border style="width: 100%">
      <el-table-column prop="id" label="编号" width="80" />
      <el-table-column prop="name" label="角色名称" width="160" />
      <el-table-column prop="code" label="编码" width="140" />
      <el-table-column prop="description" label="说明" min-width="200" />
      <el-table-column label="状态" width="90">
        <template #default="{ row }">
          <el-tag :type="row.enabled === 1 ? 'success' : 'danger'" size="small">{{ row.enabled === 1 ? '启用' : '停用' }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="240" min-width="240" fixed="right" class-name="col-actions">
        <template #default="{ row }">
          <div class="table-actions">
            <el-button link type="primary" @click="openEdit(row as SysRole)">编辑</el-button>
            <el-button link type="warning" @click="openAuth(row as SysRole)">分配菜单</el-button>
            <el-button link type="danger" :disabled="row.code === 'admin'" @click="remove(row as SysRole)">删除</el-button>
          </div>
        </template>
      </el-table-column>
    </el-table>

    <el-dialog v-model="dialog" :title="form.id ? '编辑角色' : '新增角色'" width="500px">
      <el-form :model="form" label-width="80px">
        <el-form-item label="名称" required><el-input v-model="form.name" /></el-form-item>
        <el-form-item label="编码" required><el-input v-model="form.code" :disabled="!!form.id" /></el-form-item>
        <el-form-item label="说明"><el-input v-model="form.description" type="textarea" :rows="2" /></el-form-item>
        <el-form-item label="状态">
          <el-switch v-model="form.enabled" :active-value="1" :inactive-value="0" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialog = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="save">保存</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="authDialog" :title="`分配菜单 - ${authRole?.name || ''}`" width="520px">
      <el-tree ref="treeRef" :data="menuTree" show-checkbox node-key="id"
        :props="{ label: 'name', children: 'children' }" default-expand-all check-strictly />
      <template #footer>
        <el-button @click="authDialog = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="saveAuth">保存授权</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { reactive, ref, computed } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import type { SysMenu, SysRole } from '../../types'
import { createRole, deleteRole, listMenus, listRoles, roleMenus, updateRole } from '../../api'
import FuzzySearch from '../../components/FuzzySearch.vue'
import { fuzzyFilter } from '../../config/fuzzySearch'
import { globalFuzzyConfig } from '../../store/theme'

const fuzzySettings = computed(() => globalFuzzyConfig())
const fuzzyKeyword = ref('')
const filteredRows = computed(() => fuzzyFilter(rows.value as unknown as Record<string, unknown>[], fuzzyKeyword.value, ['id', 'name', 'code', 'description']) as unknown as SysRole[])

const rows = ref<SysRole[]>([])
const menus = ref<SysMenu[]>([])
const loading = ref(false)
const saving = ref(false)
const dialog = ref(false)
const authDialog = ref(false)
const authRole = ref<SysRole | null>(null)
const treeRef = ref<any>(null)
const form = reactive<SysRole>({ name: '', code: '', description: '', enabled: 1 })

const menuTree = computed(() => buildTree(menus.value))

function buildTree(list: SysMenu[]): SysMenu[] {
  const map = new Map<number, SysMenu>()
  list.forEach(m => map.set(m.id!, { ...m, children: [] }))
  const roots: SysMenu[] = []
  list.forEach(m => {
    const node = map.get(m.id!)!
    const parent = map.get(m.parentId || 0)
    if (parent) parent.children!.push(node)
    else roots.push(node)
  })
  return roots
}

function load() {
  loading.value = true
  listRoles().then(r => { rows.value = r.data || [] }).finally(() => { loading.value = false })
  listMenus().then(r => { menus.value = r.data || [] })
}

function openCreate() {
  Object.assign(form, { id: undefined, name: '', code: '', description: '', enabled: 1 })
  dialog.value = true
}

function openEdit(role: SysRole) {
  Object.assign(form, { ...role })
  dialog.value = true
}

async function save() {
  saving.value = true
  try {
    if (form.id) await updateRole(form.id, form)
    else await createRole(form)
    ElMessage.success('保存成功')
    dialog.value = false
    load()
  } finally {
    saving.value = false
  }
}

async function openAuth(role: SysRole) {
  authRole.value = role
  authDialog.value = true
  const r = await roleMenus(role.id!)
  // nextTick 等待树渲染后设置勾选
  setTimeout(() => treeRef.value?.setCheckedKeys(r.data || []), 0)
}

async function saveAuth() {
  if (!authRole.value) return
  saving.value = true
  try {
    const ids = treeRef.value?.getCheckedKeys(false) || []
    await updateRole(authRole.value.id!, { ...authRole.value, menuIds: ids })
    ElMessage.success('授权已保存')
    authDialog.value = false
  } finally {
    saving.value = false
  }
}

async function remove(role: SysRole) {
  await ElMessageBox.confirm(`确认删除角色 ${role.name}？`, '提示', { type: 'warning' })
  await deleteRole(role.id!)
  ElMessage.success('已删除')
  load()
}

load()
</script>
