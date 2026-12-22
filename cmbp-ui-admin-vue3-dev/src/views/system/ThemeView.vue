<template>
  <div class="theme-page">
    <el-card shadow="never" class="theme-card">
      <template #header>
        <div class="card-header">
          <div>
            <h2>外观与列表</h2>
            <p>界面样式与列表布局统一在此配置，约 1.5 秒自动保存到当前账号。</p>
          </div>
          <el-tag type="info" effect="plain">个人偏好</el-tag>
        </div>
      </template>

      <el-tabs v-model="activeTab" class="appearance-tabs">
        <el-tab-pane label="界面外观" name="theme">
          <div class="theme-layout">
            <div class="theme-options">
              <ThemeForm show-branding />

              <div class="theme-actions">
                <el-button :loading="resetting" @click="handleReset">恢复内置默认</el-button>
                <el-button
                  v-if="isAdmin"
                  type="warning"
                  plain
                  :loading="savingOrg"
                  @click="handleSaveOrg"
                >
                  设为组织默认
                </el-button>
                <span class="save-tip">{{ themePersist.tip || '更改会自动保存' }}</span>
              </div>
            </div>

            <div class="preview-wrap">
              <h3>实时预览</h3>
              <div class="theme-preview">
                <aside class="preview-sidebar" :style="{ width: previewAsideWidth }">
                  <div class="preview-brand">
                    <img
                      v-if="themeState.branding.logoUrl"
                      class="preview-logo-img"
                      :src="themeState.branding.logoUrl"
                      alt=""
                    />
                    <span v-else class="preview-logo">{{ themeState.branding.mark }}</span>
                    <span>{{ themeState.branding.title }}</span>
                  </div>
                  <div class="preview-menu active">缺陷清单</div>
                  <div class="preview-menu">任务中心</div>
                  <div class="preview-menu">系统管理</div>
                </aside>
                <div class="preview-main">
                  <div class="preview-header">
                    <strong>页面标题</strong>
                    <span class="preview-avatar">A</span>
                  </div>
                  <div class="preview-body">
                    <div class="preview-card">
                      <div class="preview-toolbar">
                        <el-button type="primary" size="small">主要按钮</el-button>
                        <el-button size="small">普通按钮</el-button>
                        <el-tag size="small" type="success">正常</el-tag>
                      </div>
                      <div class="preview-table">
                        <div class="preview-tr head"><span>缺陷编号</span><span>标题</span><span>状态</span></div>
                        <div class="preview-tr"><span>BUG-101</span><span>登录页样式异常</span><span>待修复</span></div>
                        <div class="preview-tr"><span>BUG-102</span><span>菜单授权不生效</span><span>已修复</span></div>
                      </div>
                    </div>
                  </div>
                </div>
              </div>
              <p class="preview-note">
                预览使用真实样式变量；登录品牌写入组织默认后，登录页与侧栏会对全员生效。
              </p>
            </div>
          </div>
        </el-tab-pane>

        <el-tab-pane label="列表设计" name="list" lazy>
          <ListDesignView embedded />
        </el-tab-pane>
      </el-tabs>
    </el-card>
  </div>
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import ThemeForm from '../../components/ThemeForm.vue'
import ListDesignView from './ListDesignView.vue'
import {
  resetTheme,
  saveAsOrgDefault,
  themePersist,
  themeState
} from '../../store/theme'
import { userState } from '../../store/user'

const route = useRoute()
const router = useRouter()
const resetting = ref(false)
const savingOrg = ref(false)
const activeTab = ref(route.query.tab === 'list' ? 'list' : 'theme')
const isAdmin = computed(() => userState.user?.role === 'admin')
const previewAsideWidth = computed(() => `${Math.round(themeState.sidebarWidth * 0.55)}px`)

watch(
  () => route.query.tab,
  tab => {
    activeTab.value = tab === 'list' ? 'list' : 'theme'
  }
)

watch(activeTab, tab => {
  const next = tab === 'list' ? 'list' : undefined
  if ((route.query.tab || undefined) === next) return
  void router.replace({ query: next ? { tab: next } : {} })
})

async function handleReset() {
  resetting.value = true
  const ok = await resetTheme()
  resetting.value = false
  ElMessage.success(ok ? '已恢复默认样式' : '本地已恢复默认')
}

async function handleSaveOrg() {
  savingOrg.value = true
  const ok = await saveAsOrgDefault()
  savingOrg.value = false
  if (ok) ElMessage.success('已设为组织默认主题')
  else ElMessage.error('保存失败，请确认已执行 sql/patch_sys_config.sql 且当前为管理员')
}
</script>

<style scoped>
.theme-page {
  animation: page-in 0.32s ease-out;
}
@keyframes page-in {
  from { opacity: 0; transform: translateY(8px); }
  to { opacity: 1; transform: translateY(0); }
}
.theme-card {
  border: 1px solid var(--bf-border);
  border-radius: calc(var(--bf-radius) + 4px);
  box-shadow: var(--bf-shadow, 0 8px 24px rgba(15, 23, 42, 0.04));
  background: var(--bf-card-bg);
}
.theme-card :deep(.el-card__header) {
  padding: 18px 20px;
  border-bottom: 1px solid var(--bf-border);
}
.card-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}
.card-header h2 {
  margin: 0 0 4px;
  font-size: 20px;
  font-weight: 700;
  color: var(--bf-text);
}
.card-header p {
  margin: 0;
  font-size: 13px;
  color: var(--bf-muted, #94a3b8);
}
.appearance-tabs :deep(.el-tabs__header) {
  margin-bottom: 18px;
}
.theme-layout {
  display: grid;
  grid-template-columns: minmax(300px, 400px) minmax(420px, 1fr);
  gap: 28px;
}
.theme-actions {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px;
  border-top: 1px solid var(--bf-border);
  padding-top: 18px;
}
.save-tip {
  font-size: 12px;
  color: var(--bf-muted, #94a3b8);
}
.preview-wrap h3 {
  margin: 0 0 10px;
  font-size: 14px;
  font-weight: 650;
  color: var(--bf-text);
}
.theme-preview {
  height: 340px;
  display: flex;
  border: 1px solid var(--bf-border);
  border-radius: calc(var(--bf-radius) + 2px);
  overflow: hidden;
  background: var(--bf-page-bg);
  box-shadow: inset 0 1px 0 color-mix(in srgb, #fff 6%, transparent);
}
.preview-sidebar {
  min-width: 100px;
  background: var(--bf-sidebar-bg);
  color: var(--bf-sidebar-text);
  padding: 12px 10px;
}
.preview-brand {
  display: flex;
  align-items: center;
  gap: 8px;
  font-weight: 700;
  margin-bottom: 18px;
  padding: 0 6px;
}
.preview-logo {
  width: 24px;
  height: 24px;
  border-radius: var(--bf-radius);
  background: var(--bf-primary);
  color: #fff;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  font-size: 10px;
}
.preview-logo-img {
  width: 24px;
  height: 24px;
  border-radius: var(--bf-radius);
  object-fit: cover;
}
.preview-menu {
  padding: 8px 10px;
  border-radius: var(--bf-radius);
  font-size: 12px;
  margin-bottom: 4px;
}
.preview-menu.active {
  background: var(--bf-primary);
  color: #fff;
}
.preview-main {
  flex: 1;
  display: flex;
  flex-direction: column;
  min-width: 0;
}
.preview-header {
  height: 48px;
  background: var(--bf-header-bg);
  border-bottom: 1px solid var(--bf-border);
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 0 16px;
  color: var(--bf-text);
  font-size: 13px;
}
.preview-avatar {
  width: 26px;
  height: 26px;
  border-radius: 50%;
  background: var(--bf-primary);
  color: #fff;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  font-size: 12px;
}
.preview-body {
  padding: 16px;
  flex: 1;
  overflow: hidden;
}
.preview-card {
  background: var(--bf-card-bg);
  border: 1px solid var(--bf-border);
  border-radius: var(--bf-radius);
  padding: 14px;
}
.preview-toolbar {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 14px;
}
.preview-table {
  border: 1px solid var(--bf-border);
  border-radius: var(--bf-radius);
  overflow: hidden;
  font-size: 12px;
  color: var(--bf-text);
}
.preview-tr {
  display: grid;
  grid-template-columns: 1fr 2fr 1fr;
  gap: 8px;
  padding: 8px 10px;
  border-top: 1px solid var(--bf-border);
}
.preview-tr.head {
  border-top: none;
  background: var(--bf-page-bg);
  font-weight: 600;
}
.preview-note {
  margin: 10px 0 0;
  font-size: 12px;
  color: var(--bf-muted, #94a3b8);
}
@media (max-width: 1000px) {
  .theme-layout {
    grid-template-columns: 1fr;
  }
}
</style>
