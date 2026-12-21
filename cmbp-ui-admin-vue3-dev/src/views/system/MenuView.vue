<template>
  <div class="page-card">
    <FuzzySearch
      v-model="fuzzyKeyword"
      :settings="fuzzySettings"
      @search="() => {}"
    />

    <div class="toolbar">
      <span class="toolbar-title">菜单列表</span>
      <el-divider direction="vertical" />
      <el-button type="success" @click="openCreate()">新增菜单</el-button>
    </div>

    <el-table :data="filteredTree" v-loading="loading" stripe border row-key="id"
      :tree-props="{ children: 'children' }" default-expand-all style="width: 100%">
      <el-table-column prop="name" label="名称" min-width="200" />
      <el-table-column label="类型" width="90">
        <template #default="{ row }">
          <el-tag size="small" :type="typeTag(row.type)" effect="plain">{{ typeLabel(row.type) }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="code" label="权限标识" min-width="180" />
      <el-table-column prop="path" label="路由路径" width="160" />
      <el-table-column prop="sort" label="排序" width="80" />
      <el-table-column label="可见" width="80">
        <template #default="{ row }">{{ row.visible === 1 ? '是' : '否' }}</template>
      </el-table-column>
      <el-table-column label="状态" width="90">
        <template #default="{ row }">
          <el-tag :type="row.enabled === 1 ? 'success' : 'danger'" size="small">{{ row.enabled === 1 ? '启用' : '停用' }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="220" min-width="220" fixed="right" class-name="col-actions">
        <template #default="{ row }">
          <div class="table-actions">
            <el-button link type="primary" @click="openCreate(row as SysMenu)">新增子项</el-button>
            <el-button link type="primary" @click="openEdit(row as SysMenu)">编辑</el-button>
            <el-button link type="danger" @click="remove(row as SysMenu)">删除</el-button>
          </div>
        </template>
      </el-table-column>
    </el-table>

    <el-dialog v-model="dialog" :title="form.id ? '编辑菜单' : '新增菜单'" width="560px">
      <el-form :model="form" label-width="90px">
        <el-form-item label="上级菜单">
          <el-select v-model="form.parentId" clearable placeholder="顶级" style="width: 100%">
            <el-option label="顶级菜单" :value="0" />
            <el-option v-for="m in flatMenus" :key="m.id" :label="m.name" :value="m.id!" :disabled="form.id === m.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="名称" required><el-input v-model="form.name" /></el-form-item>
        <el-form-item label="类型">
          <el-select v-model="form.type" style="width: 100%">
            <el-option label="目录 D" value="D" />
            <el-option label="菜单 M" value="M" />
            <el-option label="按钮 B" value="B" />
          </el-select>
        </el-form-item>
        <el-form-item label="权限标识"><el-input v-model="form.code" placeholder="如 system:user:list" /></el-form-item>
        <el-form-item label="路由路径"><el-input v-model="form.path" placeholder="如 /system/user" /></el-form-item>
        <el-form-item label="图标"><el-input v-model="form.icon" placeholder="Element Plus 图标名" /></el-form-item>
        <el-form-item label="排序"><el-input-number v-model="form.sortVal" :min="0" /></el-form-item>
        <el-form-item label="可见"><el-switch v-model="form.visible" :active-value="1" :inactive-value="0" /></el-form-item>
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
import type { SysMenu } from '../../types'
import { createMenu, deleteMenu, listMenus, updateMenu } from '../../api'
import FuzzySearch from '../../components/FuzzySearch.vue'
import { fuzzyFilterTree } from '../../config/fuzzySearch'
import { globalFuzzyConfig } from '../../store/theme'

type MenuForm = Omit<SysMenu, 'sort'> & { sortVal: number }
const fuzzySettings = computed(() => globalFuzzyConfig())
const fuzzyKeyword = ref('')
const rows = ref<SysMenu[]>([])
const loading = ref(false)
const saving = ref(false)
const dialog = ref(false)
const form = reactive<MenuForm>(emptyForm())

const flatMenus = computed(() => rows.value)
const tree = computed(() => buildTree(rows.value))
const filteredTree = computed(() =>
  fuzzyFilterTree(
    tree.value as unknown as Record<string, unknown>[],
    fuzzyKeyword.value,
    ['name', 'code', 'path', 'icon'],
    'children'
  ) as unknown as SysMenu[]
)

function emptyForm(): MenuForm {
  return { parentId: 0, name: '', code: '', type: 'M', path: '', icon: '', sortVal: 0, visible: 1, enabled: 1 }
}

function buildTree(list: SysMenu[]): SysMenu[] {
  const map = new Map<number, SysMenu>()
  list.forEach(m => map.set(m.id!, { ...m, children: [] }))
  const roots: SysMenu[] = []
  list.forEach(m => {
    const node = map.get(m.id!)!
    const parent = map.get(m.parentId || 0)
    if (parent && parent !== node) parent.children!.push(node)
    else roots.push(node)
  })
  return roots
}

function load() {
  loading.value = true
  listMenus().then(r => { rows.value = r.data || [] }).finally(() => { loading.value = false })
}

function openCreate(parent?: SysMenu) {
  Object.assign(form, emptyForm(), { parentId: parent?.id || 0 })
  dialog.value = true
}

function openEdit(menu: SysMenu) {
  Object.assign(form, { ...menu, sortVal: menu.sort || 0 })
  dialog.value = true
}

async function save() {
  saving.value = true
  try {
    const payload: SysMenu = { ...form, sort: form.sortVal } as SysMenu
    delete (payload as any).sortVal
    if (form.id) await updateMenu(form.id, payload)
    else await createMenu(payload)
    ElMessage.success('保存成功')
    dialog.value = false
    load()
  } finally {
    saving.value = false
  }
}

async function remove(menu: SysMenu) {
  await ElMessageBox.confirm(`确认删除菜单 ${menu.name}？`, '提示', { type: 'warning' })
  await deleteMenu(menu.id!)
  ElMessage.success('已删除')
  load()
}

function typeLabel(t: string) { return t === 'D' ? '目录' : t === 'B' ? '按钮' : '菜单' }
function typeTag(t: string) { return t === 'D' ? 'warning' : t === 'B' ? 'info' : 'primary' }

load()
</script>
