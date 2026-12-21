<template>
  <div class="login-page">
    <div class="login-panel">
      <div class="login-brand">
        <span class="brand-mark">BF</span>
        <h1>BugFlow</h1>
        <p>禅道缺陷同步与 AI 修复闭环</p>
      </div>
      <el-form ref="formRef" :model="form" :rules="rules" class="login-form" @keyup.enter="submit">
        <h2>账号登录</h2>
        <el-form-item prop="username">
          <el-input v-model="form.username" size="large" placeholder="用户名" :prefix-icon="User" />
        </el-form-item>
        <el-form-item prop="password">
          <el-input v-model="form.password" size="large" type="password" show-password placeholder="密码" :prefix-icon="Lock" />
        </el-form-item>
        <el-form-item>
          <el-checkbox v-model="form.remember">记住登录</el-checkbox>
        </el-form-item>
        <el-button type="primary" size="large" class="login-btn" :loading="loading" @click="submit">登 录</el-button>
        <p class="login-hint">默认账号 admin / admin123</p>
      </el-form>
    </div>
  </div>
</template>

<script setup lang="ts">
import { reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import type { FormInstance, FormRules } from 'element-plus'
import { ElMessage } from 'element-plus'
import { Lock, User } from '@element-plus/icons-vue'
import { login } from '../../api'
import { setAuth } from '../../store/user'

const router = useRouter()
const route = useRoute()
const formRef = ref<FormInstance>()
const loading = ref(false)
const form = reactive({
  username: 'admin',
  password: '',
  remember: true
})
const rules: FormRules = {
  username: [{ required: true, message: '请输入用户名', trigger: 'blur' }],
  password: [{ required: true, message: '请输入密码', trigger: 'blur' }]
}

async function submit() {
  const valid = await formRef.value?.validate().catch(() => false)
  if (!valid) return
  loading.value = true
  try {
    const res = await login(form.username.trim(), form.password)
    if (res.code !== 0 || !res.data) {
      ElMessage.error(res.message || '登录失败')
      return
    }
    setAuth(res.data.token, res.data.user, form.remember)
    ElMessage.success('登录成功')
    const redirect = typeof route.query.redirect === 'string' ? route.query.redirect : '/bugs'
    await router.replace(redirect.startsWith('/') ? redirect : '/bugs')
  } catch (err: unknown) {
    const message = (err as { response?: { data?: { message?: string } } })?.response?.data?.message
    ElMessage.error(message || '登录失败，请检查网络或后端服务')
  } finally {
    loading.value = false
  }
}
</script>
