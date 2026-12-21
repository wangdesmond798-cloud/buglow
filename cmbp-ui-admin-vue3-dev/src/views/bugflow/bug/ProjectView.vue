<template>
  <div class="project-page">
    <div class="project-head">
      <div>
        <h2>我的项目</h2>
        <p class="project-subtitle">选择你所在团队的项目，查看从禅道同步过来的需求与缺陷</p>
      </div>
      <el-button :loading="syncing" @click="sync">手动同步禅道</el-button>
    </div>

    <el-alert v-if="!loading && !cards.length" type="info" :closable="false" show-icon
      title="当前账号还没有可见的项目">
      请联系管理员在「系统配置 → 项目模块映射」中把项目的所属团队设置为你的部门，或给用户分配所属部门。
    </el-alert>

    <div v-loading="loading" class="card-grid">
      <el-card
        v-for="card in cards"
        :key="card.id"
        class="project-card"
        shadow="hover"
        @click="openProject(card)"
      >
        <div class="card-top">
          <div class="card-icon"><el-icon><FolderOpened /></el-icon></div>
          <div class="card-title-wrap">
            <span class="card-name">{{ card.name }}</span>
            <span class="card-code">{{ card.code }}</span>
          </div>
        </div>
        <p class="card-desc">{{ card.description || '暂无项目描述' }}</p>
        <div class="card-meta">
          <span><el-icon><User /></el-icon> {{ card.owner || '未指定' }}</span>
          <span v-if="card.zentaoProductId"><el-icon><Link /></el-icon> 禅道产品 {{ card.zentaoProductId }}</span>
        </div>
        <div class="card-stats">
          <div class="stat">
            <span class="stat-num">{{ card.bugCount }}</span>
            <span class="stat-label">缺陷总数</span>
          </div>
          <div class="stat">
            <span class="stat-num stat-open">{{ card.openCount }}</span>
            <span class="stat-label">待修复</span>
          </div>
          <div class="stat">
            <span class="stat-num stat-story">{{ card.requirementCount }}</span>
            <span class="stat-label">需求总数</span>
          </div>
          <div class="card-actions">
            <el-button type="primary" size="small" @click.stop="openRequirements(card)">需求 <el-icon><ArrowRight /></el-icon></el-button>
            <el-button size="small" @click.stop="openBugs(card)">缺陷 <el-icon><ArrowRight /></el-icon></el-button>
          </div>
        </div>
      </el-card>
    </div>
  </div>
</template>

<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { ArrowRight, FolderOpened, Link, User } from '@element-plus/icons-vue'
import { getProjectCards, runSync } from '../../../api'
import type { ProjectCard } from '../../../types'

const router = useRouter()
const cards = ref<ProjectCard[]>([])
const loading = ref(false)
const syncing = ref(false)

async function load() {
  loading.value = true
  try {
    const res = await getProjectCards()
    cards.value = res.data || []
  } finally {
    loading.value = false
  }
}

function openProject(card: ProjectCard) {
  openBugs(card)
}

function openBugs(card: ProjectCard) {
  void router.push({ path: '/bugs', query: { moduleId: String(card.id) } })
}

function openRequirements(card: ProjectCard) {
  void router.push({ path: '/requirements', query: { moduleId: String(card.id) } })
}

async function sync() {
  syncing.value = true
  try {
    const res = await runSync()
    if (res.data?.error) {
      ElMessage.warning('同步未完成：' + res.data.error)
    } else {
      const storyPart = (res.data.storyInserted || res.data.storyUpdated)
        ? `（缺陷 ${res.data.inserted - (res.data.storyInserted || 0)} / 需求 ${res.data.storyInserted || 0}）`
        : ''
      ElMessage.success(`同步完成：新增 ${res.data.inserted}${storyPart}，更新 ${res.data.updated}`)
      await load()
    }
  } finally {
    syncing.value = false
  }
}

onMounted(load)
</script>

<style scoped>
.project-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  margin-bottom: 18px;
}
.project-head h2 {
  margin: 0 0 6px;
  font-size: 20px;
  font-weight: 600;
  color: var(--bf-text);
}
.project-subtitle {
  margin: 0;
  font-size: 13px;
  color: #94a3b8;
}
.card-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(300px, 1fr));
  gap: 16px;
}
.project-card {
  cursor: pointer;
  border-radius: var(--bf-radius);
  transition: transform 0.15s ease;
}
.project-card:hover {
  transform: translateY(-2px);
}
.card-top {
  display: flex;
  align-items: center;
  gap: 12px;
}
.card-icon {
  width: 42px;
  height: 42px;
  border-radius: var(--bf-radius);
  background: var(--bf-primary-soft, rgba(11, 114, 133, 0.1));
  color: var(--el-color-primary);
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 22px;
  flex-shrink: 0;
}
.card-title-wrap {
  display: flex;
  flex-direction: column;
  gap: 2px;
  min-width: 0;
}
.card-name {
  font-size: 16px;
  font-weight: 600;
  color: var(--bf-text);
}
.card-code {
  font-size: 11px;
  color: #94a3b8;
  letter-spacing: 0.5px;
}
.card-desc {
  margin: 14px 0;
  font-size: 13px;
  color: var(--bf-muted, #64748b);
  min-height: 36px;
  line-height: 1.5;
}
.card-meta {
  display: flex;
  gap: 16px;
  font-size: 12px;
  color: #94a3b8;
  padding-bottom: 12px;
  border-bottom: 1px solid var(--bf-border);
}
.card-meta span {
  display: inline-flex;
  align-items: center;
  gap: 4px;
}
.card-stats {
  display: flex;
  align-items: center;
  gap: 12px;
  padding-top: 12px;
}
.stat {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
}
.stat-num {
  font-size: 22px;
  font-weight: 600;
  color: var(--bf-text);
  line-height: 1.2;
}
.stat-open {
  color: #e6a23c;
}
.stat-story {
  color: var(--el-color-primary);
}
.stat-label {
  font-size: 11px;
  color: #94a3b8;
}
.card-actions {
  display: flex;
  gap: 6px;
  margin-left: auto;
}
</style>
