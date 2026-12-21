<template>
  <div class="theme-page">
    <el-card shadow="never" class="theme-card">
      <template #header>
        <div class="card-header">
          <div>
            <h2>界面设计</h2>
            <p>选择系统页面样式，设置会立即预览并按当前账号保存。</p>
          </div>
          <el-tag type="info" effect="plain">个人偏好</el-tag>
        </div>
      </template>

      <div class="theme-layout">
        <div class="theme-options">
          <section class="option-block">
            <h3>主题模式</h3>
            <el-radio-group :model-value="themeState.mode" @update:model-value="setMode">
              <el-radio-button value="light">浅色</el-radio-button>
              <el-radio-button value="dark">深色</el-radio-button>
              <el-radio-button value="auto">跟随系统</el-radio-button>
            </el-radio-group>
          </section>

          <section class="option-block">
            <h3>主色调</h3>
            <div class="color-list">
              <button
                v-for="preset in PRIMARY_PRESETS"
                :key="preset.key"
                type="button"
                class="color-swatch"
                :class="{ active: themeState.primary === preset.key }"
                :style="{ backgroundColor: preset.color }"
                :title="preset.label"
                @click="setPrimary(preset.key)"
              >
                <span>{{ preset.label }}</span>
              </button>
            </div>
          </section>

          <section class="option-block">
            <h3>侧边栏样式</h3>
            <el-radio-group :model-value="themeState.sidebar" @update:model-value="setSidebar">
              <el-radio-button value="dark">深色侧边栏</el-radio-button>
              <el-radio-button value="light">浅色侧边栏</el-radio-button>
            </el-radio-group>
          </section>

          <section class="option-block">
            <h3>控件尺寸</h3>
            <el-radio-group :model-value="themeState.size" @update:model-value="setSize">
              <el-radio-button value="large">宽松</el-radio-button>
              <el-radio-button value="default">默认</el-radio-button>
              <el-radio-button value="small">紧凑</el-radio-button>
            </el-radio-group>
          </section>

          <section class="option-block">
            <h3>圆角大小 <span class="option-value">{{ themeState.radius }}px</span></h3>
            <el-slider
              :model-value="themeState.radius"
              :min="0"
              :max="16"
              :step="1"
              show-stops
              @update:model-value="setRadius"
            />
          </section>

          <div class="theme-actions">
            <el-button type="primary" :loading="saving" @click="handleSave">保存设置</el-button>
            <el-button :disabled="saving" @click="handleReset">恢复默认</el-button>
            <span class="save-tip">{{ tip }}</span>
          </div>
        </div>

        <div class="preview-wrap">
          <h3>实时预览</h3>
          <div class="theme-preview">
            <aside class="preview-sidebar">
              <div class="preview-brand">
                <span class="preview-logo">BF</span>
                <span>BugFlow</span>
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
          <p class="preview-note">预览使用真实页面样式变量；保存后刷新仍保持当前设置。</p>
        </div>
      </div>
    </el-card>
  </div>
</template>

<script setup lang="ts">
import { ref } from 'vue'
import { ElMessage } from 'element-plus'
import {
  PRIMARY_PRESETS,
  resetTheme,
  saveTheme,
  themeState,
  updateTheme,
  type SidebarTheme,
  type ThemeMode,
  type UiSize
} from '../../store/theme'

const saving = ref(false)
const tip = ref('修改后点击「保存设置」写入账号')

function setMode(value: ThemeMode) {
  updateTheme({ mode: value })
  tip.value = '未保存的更改'
}

function setPrimary(key: string) {
  updateTheme({ primary: key })
  tip.value = '未保存的更改'
}

function setSidebar(value: SidebarTheme) {
  updateTheme({ sidebar: value })
  tip.value = '未保存的更改'
}

function setSize(value: UiSize) {
  updateTheme({ size: value })
  tip.value = '未保存的更改'
}

function setRadius(value: number) {
  updateTheme({ radius: value })
  tip.value = '未保存的更改'
}

async function handleSave() {
  saving.value = true
  const ok = await saveTheme()
  saving.value = false
  tip.value = ok ? '已保存到当前账号' : '本地已保存，服务端暂不可用'
  if (ok) ElMessage.success('界面设计已保存')
  else ElMessage.warning('服务端保存失败，设置已暂存在本机')
}

async function handleReset() {
  saving.value = true
  const ok = await resetTheme()
  saving.value = false
  tip.value = ok ? '已恢复默认设置' : '本地已恢复默认，服务端暂不可用'
  ElMessage.success('已恢复默认样式')
}
</script>

<style scoped>
.theme-card :deep(.el-card__header) {
  padding: 18px 20px;
}
.card-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}
.card-header h2 {
  margin: 0 0 4px;
  font-size: 18px;
  color: var(--bf-text);
}
.card-header p {
  margin: 0;
  font-size: 12px;
  color: #94a3b8;
}
.theme-layout {
  display: grid;
  grid-template-columns: minmax(300px, 380px) minmax(420px, 1fr);
  gap: 28px;
}
.option-block {
  margin-bottom: 22px;
}
.option-block h3 {
  margin: 0 0 10px;
  font-size: 14px;
  color: var(--bf-text);
}
.option-value {
  font-weight: 400;
  color: #94a3b8;
  font-size: 12px;
}
.color-list {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
}
.color-swatch {
  width: 62px;
  height: 46px;
  border: 2px solid transparent;
  border-radius: var(--bf-radius);
  cursor: pointer;
  color: #fff;
  font-size: 11px;
  display: flex;
  align-items: flex-end;
  justify-content: center;
  padding-bottom: 4px;
  transition: transform 0.15s ease;
}
.color-swatch:hover {
  transform: translateY(-2px);
}
.color-swatch.active {
  border-color: var(--bf-text);
  box-shadow: 0 0 0 2px var(--bf-card-bg) inset;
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
  color: #94a3b8;
}
.preview-wrap h3 {
  margin: 0 0 10px;
  font-size: 14px;
  color: var(--bf-text);
}
.theme-preview {
  height: 340px;
  display: flex;
  border: 1px solid var(--bf-border);
  border-radius: var(--bf-radius);
  overflow: hidden;
  background: var(--bf-page-bg);
}
.preview-sidebar {
  width: 150px;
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
  color: #94a3b8;
}
@media (max-width: 1000px) {
  .theme-layout {
    grid-template-columns: 1fr;
  }
}
</style>
