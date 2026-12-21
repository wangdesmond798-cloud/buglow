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
        shadow="never"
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
        </div>
        <div class="card-actions">
          <el-button type="primary" size="small" @click.stop="openRequirements(card)">
            需求 <el-icon><ArrowRight /></el-icon>
          </el-button>
          <el-button size="small" @click.stop="openBugs(card)">
            缺陷 <el-icon><ArrowRight /></el-icon>
          </el-button>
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
.project-page {
  width: 100%;
  min-width: 0;
  animation: page-in 0.35s ease-out;
}
@keyframes page-in {
  from { opacity: 0; transform: translateY(8px); }
  to { opacity: 1; transform: translateY(0); }
}
.project-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
  margin-bottom: 20px;
}
.project-head h2 {
  margin: 0 0 6px;
  font-size: clamp(18px, 1.6vw, 22px);
  font-weight: 700;
  color: var(--bf-text);
}
.project-subtitle {
  margin: 0;
  max-width: 52ch;
  font-size: 13px;
  color: var(--bf-muted, #94a3b8);
  line-height: 1.5;
}
.card-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(min(100%, 280px), 1fr));
  gap: 16px;
  align-items: stretch;
}
.project-card {
  min-width: 0;
  height: 100%;
  cursor: pointer;
  border-radius: calc(var(--bf-radius) + 4px);
  border: 1px solid var(--bf-border);
  box-shadow: var(--bf-shadow, 0 8px 24px rgba(15, 23, 42, 0.04));
  overflow: hidden;
  transition: transform 0.18s ease, border-color 0.18s ease, box-shadow 0.18s ease;
}
.project-card :deep(.el-card__body) {
  position: relative;
  display: flex;
  flex-direction: column;
  height: 100%;
  min-width: 0;
  padding: 18px;
  overflow: hidden;
  box-sizing: border-box;
}
.project-card :deep(.el-card__body)::before {
  content: '';
  position: absolute;
  left: 0;
  top: 0;
  right: 0;
  height: 3px;
  background: linear-gradient(90deg, var(--bf-primary), color-mix(in srgb, var(--bf-primary) 20%, transparent));
}
.project-card:hover {
  transform: translateY(-2px);
  border-color: color-mix(in srgb, var(--bf-primary) 35%, var(--bf-border));
  box-shadow: 0 12px 28px color-mix(in srgb, var(--bf-primary) 12%, transparent);
}
.card-top {
  display: flex;
  align-items: center;
  gap: 12px;
  min-width: 0;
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
  font-size: 20px;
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
  font-weight: 700;
  color: var(--bf-text);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.card-code {
  font-size: 11px;
  color: var(--bf-muted, #94a3b8);
  letter-spacing: 0.5px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.card-desc {
  margin: 12px 0;
  font-size: 13px;
  color: var(--bf-muted, #64748b);
  min-height: 2.8em;
  line-height: 1.45;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}
.card-meta {
  display: flex;
  flex-wrap: wrap;
  gap: 8px 14px;
  font-size: 12px;
  color: var(--bf-muted, #94a3b8);
  padding-bottom: 12px;
  border-bottom: 1px dashed var(--bf-border);
  min-width: 0;
}
.card-meta span {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  max-width: 100%;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.card-stats {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 8px;
  padding-top: 12px;
  margin-top: auto;
}
.stat {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  min-width: 0;
}
.stat-num {
  font-size: clamp(18px, 1.5vw, 22px);
  font-weight: 700;
  color: var(--bf-text);
  line-height: 1.2;
  font-variant-numeric: tabular-nums;
}
.stat-open {
  color: #e6a23c;
}
.stat-story {
  color: var(--el-color-primary);
}
.stat-label {
  font-size: 11px;
  color: var(--bf-muted, #94a3b8);
  white-space: nowrap;
}
.card-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-top: 14px;
}
.card-actions :deep(.el-button) {
  flex: 1 1 auto;
  min-width: 0;
}
@media (max-width: 720px) {
  .project-head {
    flex-direction: column;
    align-items: stretch;
  }
  .card-grid {
    grid-template-columns: 1fr;
  }
}
</style>
