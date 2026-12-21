<template>
  <div class="login-page">
    <div class="login-grid" aria-hidden="true" />
    <div class="login-glow login-glow-a" aria-hidden="true" />
    <div class="login-glow login-glow-b" aria-hidden="true" />

    <div class="login-stage">
      <section class="login-story">
        <div class="story-top">
          <img
            v-if="branding.logoUrl"
            class="story-logo"
            :src="branding.logoUrl"
            :alt="branding.title"
          />
          <span v-else class="brand-mark story-mark">{{ branding.mark }}</span>
          <div class="story-titles">
            <h1>{{ branding.title }}</h1>
            <p class="story-tag">{{ branding.tagline }}</p>
          </div>
        </div>

        <p class="story-lead">
          把禅道里的缺陷拉到本地清单，交给 Codex / Cursor 在隔离分支修复，再回传结果供人工复核。
        </p>

        <ol class="story-pipeline">
          <li style="--i: 0"><span>1</span>禅道同步</li>
          <li style="--i: 1"><span>2</span>任务编排</li>
          <li style="--i: 2"><span>3</span>AI 修复</li>
          <li style="--i: 3"><span>4</span>人工复核</li>
        </ol>

        <ul class="story-points">
          <li>按项目隔离缺陷与需求</li>
          <li>修复任务可领取、回传、复核</li>
          <li>界面样式支持个人与组织默认</li>
        </ul>
      </section>

      <section class="login-panel">
        <header class="panel-head">
          <h2>账号登录</h2>
          <p>使用分配的账号进入工作台</p>
        </header>

        <el-form
          ref="formRef"
          :model="form"
          :rules="rules"
          class="login-form"
          label-position="top"
          @keyup.enter="submit"
        >
          <el-form-item label="用户名" prop="username">
            <el-input
              v-model="form.username"
              size="large"
              placeholder="请输入用户名"
              :prefix-icon="User"
            />
          </el-form-item>
          <el-form-item label="密码" prop="password">
            <el-input
              v-model="form.password"
              size="large"
              type="password"
              show-password
              placeholder="请输入密码"
              :prefix-icon="Lock"
            />
          </el-form-item>
          <div class="login-meta">
            <el-checkbox v-model="form.remember">记住登录</el-checkbox>
          </div>
          <el-button
            type="primary"
            size="large"
            class="login-btn"
            :loading="loading"
            @click="submit"
          >
            进入系统
          </el-button>
          <p class="login-hint">默认账号 admin / admin123</p>
        </el-form>
      </section>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import type { FormInstance, FormRules } from 'element-plus'
import { ElMessage } from 'element-plus'
import { Lock, User } from '@element-plus/icons-vue'
import { login } from '../../api'
import { themeState } from '../../store/theme'
import { setAuth } from '../../store/user'

const router = useRouter()
const route = useRoute()
const formRef = ref<FormInstance>()
const loading = ref(false)
const branding = computed(() => themeState.branding)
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
