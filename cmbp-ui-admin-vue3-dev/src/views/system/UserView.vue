<template>
  <div class="page-card">
    <FuzzySearch
      v-model="fuzzyKeyword"
      :settings="fuzzySettings"
      :loading="loading"
      @search="onFuzzySearch"
    />

    <div class="toolbar">
      <el-button type="success" @click="openCreate">新增用户</el-button>
    </div>

    <el-table :data="rows" v-loading="loading" stripe border style="width: 100%">
      <el-table-column prop="id" label="编号" width="70" />
      <el-table-column prop="username" label="账号" width="130" />
      <el-table-column prop="nickname" label="昵称" width="130" />
      <el-table-column prop="role" label="角色" width="100">
        <template #default="{ row }">
          <el-tag :type="row.role === 'admin' ? 'danger' : (row.role === 'manager' ? 'warning' : 'info')" size="small" effect="plain">{{ row.role }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="phone" label="手机号" width="130" />
      <el-table-column prop="email" label="邮箱" min-width="160" />
      <el-table-column label="状态" width="90">
        <template #default="{ row }">
          <el-tag :type="row.enabled === 1 ? 'success' : 'danger'" size="small">{{ row.enabled === 1 ? '启用' : '停用' }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="lastLoginAt" label="最近登录" width="170" />
      <el-table-column label="操作" width="220" min-width="220" fixed="right" class-name="col-actions">
        <template #default="{ row }">
          <div class="table-actions">
            <el-button link type="primary" @click="openEdit(row as SysUser)">编辑</el-button>
            <el-button link type="warning" @click="resetPwd(row as SysUser)">重置密码</el-button>
            <el-button link type="danger" @click="remove(row as SysUser)">删除</el-button>
          </div>
        </template>
      </el-table-column>
    </el-table>

    <div class="pager">
      <el-pagination background layout="total, sizes, prev, pager, next" :total="total"
        v-model:current-page="query.pageNum" v-model:page-size="query.pageSize" :page-sizes="[10, 20, 50]"
        @current-change="load" @size-change="load" />
    </div>

    <el-dialog v-model="dialog" :title="form.id ? '编辑用户' : '新增用户'" width="560px">
      <el-form :model="form" label-width="80px">
        <el-form-item label="账号" required>
          <el-input v-model="form.username" :disabled="!!form.id" placeholder="登录账号" />
        </el-form-item>
        <el-form-item :label="form.id ? '新密码' : '密码'" :required="!form.id">
          <el-input v-model="form.password" type="password" show-password
            :placeholder="form.id ? '留空表示不修改' : '初始密码'" />
        </el-form-item>
        <el-form-item label="昵称"><el-input v-model="form.nickname" /></el-form-item>
        <el-form-item label="角色">
          <el-select v-model="form.role" style="width: 100%">
            <el-option label="管理员 admin" value="admin" />
            <el-option label="项目负责人 manager" value="manager" />
            <el-option label="普通用户 user" value="user" />
          </el-select>
        </el-form-item>
        <el-form-item label="部门">
          <el-select v-model="form.deptId" clearable placeholder="不指定" style="width: 100%">
            <el-option v-for="d in depts" :key="d.id" :label="d.name" :value="d.id!" />
          </el-select>
        </el-form-item>
        <el-form-item label="手机号"><el-input v-model="form.phone" /></el-form-item>
        <el-form-item label="邮箱"><el-input v-model="form.email" /></el-form-item>
        <el-form-item label="状态">
          <el-switch v-model="form.enabled" :active-value="1" :inactive-value="0" active-text="启用" inactive-text="停用" />
        </el-form-item>
        <el-form-item label="角色绑定">
          <el-select v-model="form.roleIds" multiple clearable placeholder="可多选，保存后同步到关联表" style="width: 100%">
            <el-option v-for="r in roles" :key="r.id" :label="r.name" :value="r.id!" />
          </el-select>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialog = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="save">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import type { PageQuery, SysDept, SysRole, SysUser } from '../../types'
import {
  createUser, deleteUser, listDepts, listRoles, pageUsers, resetPassword,
  updateUser, userRoles
} from '../../api'
import FuzzySearch from '../../components/FuzzySearch.vue'
import { globalFuzzyConfig } from '../../store/theme'

const fuzzySettings = computed(() => globalFuzzyConfig())
const fuzzyKeyword = ref('')

const rows = ref<SysUser[]>([])
const roles = ref<SysRole[]>([])
const depts = ref<SysDept[]>([])
const total = ref(0)
const loading = ref(false)
const saving = ref(false)
const dialog = ref(false)
const query = reactive<PageQuery>({ pageNum: 1, pageSize: 10, keyword: '' })
const form = reactive<SysUser & { roleIds?: number[] }>({
  username: '', enabled: 1, role: 'user', roleIds: []
})

function load() {
  loading.value = true
  pageUsers({ ...query, keyword: fuzzyKeyword.value }).then(r => {
    rows.value = r.data.records || []
    total.value = r.data.total || 0
  }).finally(() => { loading.value = false })
}

function onFuzzySearch(keyword: string) {
  fuzzyKeyword.value = keyword
  query.pageNum = 1
  load()
}

function loadMeta() {
  listRoles().then(r => { roles.value = r.data || [] })
  listDepts().then(r => { depts.value = r.data || [] })
}

async function openCreate() {
  Object.assign(form, { id: undefined, username: '', password: '', nickname: '', role: 'user',
    deptId: undefined, phone: '', email: '', enabled: 1, roleIds: [] })
  dialog.value = true
}

async function openEdit(user: SysUser) {
  Object.assign(form, { ...user, password: '', roleIds: [] })
  const r = await userRoles(user.id!)
  form.roleIds = r.data || []
  dialog.value = true
}

async function save() {
  saving.value = true
  try {
    const payload = { ...form }
    if (form.id) {
      await updateUser(form.id, payload)
    } else {
      await createUser(payload)
    }
    ElMessage.success('保存成功')
    dialog.value = false
    load()
  } finally {
    saving.value = false
  }
}

async function resetPwd(user: SysUser) {
  await ElMessageBox.confirm(`确认将 ${user.username} 的密码重置为 123456？`, '提示', { type: 'warning' })
  await resetPassword(user.id!)
  ElMessage.success('密码已重置为 123456')
}

async function remove(user: SysUser) {
  await ElMessageBox.confirm(`确认删除用户 ${user.username}？`, '提示', { type: 'warning' })
  await deleteUser(user.id!)
  ElMessage.success('已删除')
  load()
}

load()
loadMeta()
</script>
