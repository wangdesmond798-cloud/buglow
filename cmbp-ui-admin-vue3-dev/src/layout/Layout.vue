<template>
  <el-container class="app-shell">
    <el-aside :width="asideWidth" class="app-aside">
      <div class="brand">
        <img
          v-if="themeState.branding.logoUrl"
          class="brand-logo"
          :src="themeState.branding.logoUrl"
          :alt="themeState.branding.title"
        />
        <span v-else class="brand-mark">{{ themeState.branding.mark }}</span>
        <span>{{ themeState.branding.title }}</span>
      </div>
      <el-menu :default-active="route.path" router class="app-menu">
        <MenuTree :menus="navMenus" />
      </el-menu>
      <div class="aside-foot">禅道 → Codex → Cursor → 清单</div>
    </el-aside>
    <el-container>
      <el-header class="app-header">
        <strong>{{ route.meta.title || 'BugFlow' }}</strong>
        <div class="header-right">
          <el-button link size="small" :title="modeToggleTitle" @click="toggleLightDark">
            <el-icon><component :is="isDarkMode ? Sunny : Moon" /></el-icon>
          </el-button>
          <el-button link size="small" title="页面样式" @click="themeDrawerOpen = true">
            <el-icon><Brush /></el-icon>
          </el-button>
          <el-badge :value="unreadCount" :hidden="!unreadCount" class="notify-badge">
            <el-button link size="small" title="消息提醒" @click="router.push('/system/notify')">
              <el-icon><Bell /></el-icon>
            </el-button>
          </el-badge>
          <el-tag v-if="useMock" type="warning" size="small" effect="plain">Mock 数据模式</el-tag>
          <el-dropdown @command="onCommand">
            <span class="header-user">
              <el-icon><User /></el-icon>
              {{ displayName }}
            </span>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item disabled>{{ userState.user?.role === 'admin' ? '管理员' : '用户' }}</el-dropdown-item>
                <el-dropdown-item command="theme">界面设计</el-dropdown-item>
                <el-dropdown-item command="logout" divided>退出登录</el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
        </div>
      </el-header>
      <el-main class="app-main">
        <router-view />
      </el-main>
    </el-container>
  </el-container>

  <ThemeQuickDrawer v-model="themeDrawerOpen" />
</template>

<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { Bell, Brush, Moon, Sunny, User } from '@element-plus/icons-vue'
import { logout, unreadNotifyCount } from '../api'
import MenuTree from '../components/MenuTree.vue'
import ThemeQuickDrawer from '../components/ThemeQuickDrawer.vue'
import { clearMenus, loadMenus, menuState } from '../store/menu'
import { themeState, toggleLightDark } from '../store/theme'
import { clearAuth, getToken, userState } from '../store/user'
import type { SysMenu } from '../types'

const route = useRoute()
const router = useRouter()
const useMock = import.meta.env.VITE_USE_MOCK === 'true'
const displayName = computed(() => userState.user?.nickname || userState.user?.username || '未登录')
const unreadCount = ref(0)
const themeDrawerOpen = ref(false)
const asideWidth = computed(() => `${themeState.sidebarWidth || 220}px`)
const isDarkMode = computed(() => {
  if (themeState.mode === 'dark') return true
  if (themeState.mode === 'light') return false
  return window.matchMedia?.('(prefers-color-scheme: dark)').matches ?? false
})
const modeToggleTitle = computed(() => (isDarkMode.value ? '切换到浅色' : '切换到深色'))
let unreadTimer: number | undefined

const settingsMenu: SysMenu = {
  id: -1,
  parentId: 0,
  name: '系统配置',
  type: 'M',
  path: '/settings',
  icon: 'Tools',
  sort: 4,
  visible: 1,
  enabled: 1
}

const staticMenus: SysMenu[] = [
  {
    id: 1, parentId: 0, name: '缺陷管理', type: 'D', path: '/bugs', icon: 'List', sort: 1, visible: 1, enabled: 1,
    children: [
      { id: 2, parentId: 1, name: '我的项目', type: 'M', path: '/projects', icon: 'Grid', sort: 1, visible: 1, enabled: 1 },
      { id: 15, parentId: 1, name: '需求清单', type: 'M', path: '/requirements', icon: 'Document', sort: 2, visible: 1, enabled: 1 }
    ]
  },
  {
    id: 3, parentId: 0, name: '任务中心', type: 'D', path: '/tasks', icon: 'Setting', sort: 2, visible: 1, enabled: 1,
    children: [{ id: 4, parentId: 3, name: '任务列表', type: 'M', path: '/tasks', icon: 'Tickets', sort: 1, visible: 1, enabled: 1 }]
  },
  {
    id: 5, parentId: 0, name: '系统管理', type: 'D', path: '/system', icon: 'UserFilled', sort: 3, visible: 1, enabled: 1,
    children: [
      { id: 6, parentId: 5, name: '用户管理', type: 'M', path: '/system/user', icon: 'User', sort: 1, visible: 1, enabled: 1 },
      { id: 7, parentId: 5, name: '角色管理', type: 'M', path: '/system/role', icon: 'Avatar', sort: 2, visible: 1, enabled: 1 },
      { id: 8, parentId: 5, name: '菜单管理', type: 'M', path: '/system/menu', icon: 'Menu', sort: 3, visible: 1, enabled: 1 },
      { id: 9, parentId: 5, name: '部门管理', type: 'M', path: '/system/dept', icon: 'OfficeBuilding', sort: 4, visible: 1, enabled: 1 },
      { id: 11, parentId: 5, name: '外观与列表', type: 'M', path: '/system/theme', icon: 'Brush', sort: 5, visible: 1, enabled: 1 },
      { id: 13, parentId: 5, name: '消息提醒', type: 'M', path: '/system/notify', icon: 'Bell', sort: 7, visible: 1, enabled: 1 },
      { id: 14, parentId: 5, name: '定时任务', type: 'M', path: '/system/job', icon: 'Clock', sort: 8, visible: 1, enabled: 1 }
    ]
  },
  settingsMenu
]

function filterMenus(menus: SysMenu[]): SysMenu[] {
  return menus
    .map(menu => {
      const children = menu.children ? filterMenus(menu.children) : undefined
      return { ...menu, children }
    })
    .filter(menu => {
      if (menu.path === '/system/org-theme' || menu.path === '/system/list-design') return false
      return menu.visible !== 0
    })
}

const navMenus = computed<SysMenu[]>(() => {
  const source = useMock ? staticMenus : menuState.value
  let menus = filterMenus(source)
  if (userState.user?.role === 'admin' && !menus.some(item => item.path === '/settings')) {
    menus = [...menus, settingsMenu].sort((a, b) => (a.sort ?? 0) - (b.sort ?? 0))
  }
  return menus
})

function loadUnread() {
  if (!getToken()) return
  unreadNotifyCount().then(r => { unreadCount.value = Number(r.data || 0) }).catch(() => { unreadCount.value = 0 })
}

onMounted(() => {
  if (!useMock && getToken()) {
    void loadMenus()
  }
  loadUnread()
  unreadTimer = window.setInterval(loadUnread, 60000)
})

onUnmounted(() => {
  if (unreadTimer !== undefined) {
    window.clearInterval(unreadTimer)
  }
})

async function onCommand(command: string) {
  if (command === 'theme') {
    themeDrawerOpen.value = true
    return
  }
  if (command !== 'logout') return
  try {
    await logout()
  } catch {
    // 退出以清本地会话为准
  }
  clearAuth()
  clearMenus()
  ElMessage.success('已退出登录')
  await router.replace('/login')
}
</script>
