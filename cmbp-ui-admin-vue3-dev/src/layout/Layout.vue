<template>
  <el-container class="app-shell">
    <!-- 窄屏遮罩：点击收起抽屉 -->
    <div
      v-if="isNarrow && mobileNavOpen"
      class="mobile-nav-mask"
      @click="mobileNavOpen = false"
    />
    <el-aside :width="asideWidth" class="app-aside" :class="{ 'mobile-open': isNarrow && mobileNavOpen }">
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
      <el-menu :default-active="route.path" router class="app-menu" @click="onNavClick">
        <MenuTree :menus="navMenus" />
      </el-menu>
      <div class="aside-foot">禅道 → Codex → Cursor → 清单</div>
    </el-aside>
    <el-container>
      <el-header class="app-header">
        <div class="header-left">
          <el-button
            v-if="isNarrow"
            link
            class="mobile-nav-toggle"
            :aria-label="mobileNavOpen ? '收起菜单' : '打开菜单'"
            @click="mobileNavOpen = !mobileNavOpen"
          >
            <el-icon><component :is="mobileNavOpen ? Close : Fold" /></el-icon>
          </el-button>
          <strong>{{ route.meta.title || 'BugFlow' }}</strong>
        </div>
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
      <TagsView
        :tabs="tabs"
        :active="route.fullPath"
        @select="onTabSelect"
        @close="onTabClose"
        @close-others="onTabCloseOthers"
        @close-all="onTabCloseAll"
      />
      <el-main class="app-main">
        <router-view v-slot="{ Component, route: viewRoute }">
          <keep-alive :include="cachedNames">
            <component :is="Component" :key="viewRoute.fullPath" />
          </keep-alive>
        </router-view>
      </el-main>
    </el-container>
  </el-container>

  <ThemeQuickDrawer v-model="themeDrawerOpen" />
</template>

<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import { useRoute, useRouter, type RouteLocationNormalized, type RouteLocationNormalizedLoaded } from 'vue-router'
import { ElMessage } from 'element-plus'
import { Bell, Brush, Close, Fold, Moon, Sunny, User } from '@element-plus/icons-vue'
import { logout, unreadNotifyCount } from '../api'
import MenuTree from '../components/MenuTree.vue'
import TagsView from '../components/TagsView.vue'
import ThemeQuickDrawer from '../components/ThemeQuickDrawer.vue'
import { clearMenus, hasMenuPath, loadMenus, menuState } from '../store/menu'
import { themeState, toggleLightDark } from '../store/theme'
import { clearAuth, getToken, userState } from '../store/user'
import type { SysMenu } from '../types'

const route = useRoute()
const router = useRouter()
const useMock = import.meta.env.VITE_USE_MOCK === 'true'
const displayName = computed(() => userState.user?.nickname || userState.user?.username || '未登录')
const unreadCount = ref(0)
const themeDrawerOpen = ref(false)
// 窄屏时侧栏脱离布局流（CSS 里改为固定抽屉），故布局宽度给 0
const asideWidth = computed(() => (isNarrow.value ? '0px' : `${themeState.sidebarWidth || 220}px`))
const isDarkMode = computed(() => {
  if (themeState.mode === 'dark') return true
  if (themeState.mode === 'light') return false
  return window.matchMedia?.('(prefers-color-scheme: dark)').matches ?? false
})
const modeToggleTitle = computed(() => (isDarkMode.value ? '切换到浅色' : '切换到深色'))
let unreadTimer: number | undefined

// 窄屏侧边栏抽屉：桌面端保持原样，手机上侧栏变为可切换抽屉，主内容占满宽度。
const NARROW_QUERY = '(max-width: 900px)'
const isNarrow = ref(false)
const mobileNavOpen = ref(false)
let narrowMql: MediaQueryList | null = null
function onNarrowChange(e: MediaQueryListEvent | MediaQueryList) {
  isNarrow.value = e.matches
  if (!e.matches) mobileNavOpen.value = false
}
function onNavClick() {
  if (isNarrow.value) mobileNavOpen.value = false
}
// 路由切换后收起抽屉，避免遮挡新页面
watch(() => route.path, () => { mobileNavOpen.value = false })

// 页签与页面缓存：按完整路由（含查询参数）缓存组件实例，
// 切到别的菜单再回来不会重建页面，列表勾选、筛选、弹窗等状态保持不变。
interface TagTab {
  fullPath: string
  title: string
  name: string | null
}
const tabs = ref<TagTab[]>([])
const MAX_TABS = 30

function componentNameOf(path: string): string | null {
  const matched = router.getRoutes().find(r => r.path === path)
  const comp = matched?.components?.default as { name?: string; __name?: string } | undefined
  return comp?.name || comp?.__name || null
}

function tabTitleOf(to: RouteLocationNormalized | RouteLocationNormalizedLoaded): string {
  const base = String(to.meta?.title || '页面')
  const moduleName = to.query?.moduleName
  if (typeof moduleName === 'string' && moduleName.trim()) return `${base} · ${moduleName.trim()}`
  const moduleId = to.query?.moduleId
  if (moduleId) return `${base} · 项目 ${moduleId}`
  return base
}

function addTab(to: RouteLocationNormalized | RouteLocationNormalizedLoaded) {
  const fullPath = to.fullPath || to.path
  if (tabs.value.some(t => t.fullPath === fullPath)) return
  tabs.value.push({
    fullPath,
    title: tabTitleOf(to),
    name: componentNameOf(to.path)
  })
  if (tabs.value.length > MAX_TABS) tabs.value.shift()
}

watch(() => route.fullPath, () => addTab(route), { immediate: true })

const cachedNames = computed(() =>
  Array.from(new Set(tabs.value.map(t => t.name).filter((n): n is string => !!n)))
)

function onTabSelect(fullPath: string) {
  if (fullPath !== route.fullPath) void router.push(fullPath)
}

function onTabClose(fullPath: string) {
  const idx = tabs.value.findIndex(t => t.fullPath === fullPath)
  if (idx < 0) return
  tabs.value.splice(idx, 1)
  if (fullPath === route.fullPath) {
    const next = tabs.value[idx] || tabs.value[idx - 1]
    void router.push(next ? next.fullPath : '/projects')
  }
}

function onTabCloseOthers(fullPath: string) {
  tabs.value = tabs.value.filter(t => t.fullPath === fullPath)
  if (fullPath !== route.fullPath) void router.push(fullPath)
}

function onTabCloseAll() {
  tabs.value = []
  if (route.path !== '/projects') void router.push('/projects')
}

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

const dashboardMenu: SysMenu = { id: -2, parentId: 0, name: '工作台概览', type: 'M', path: '/dashboard', icon: 'DataBoard', sort: 0, visible: 1, enabled: 1 }
const guideMenu: SysMenu = { id: -3, parentId: 0, name: '使用说明', type: 'M', path: '/guide', icon: 'Guide', sort: 99, visible: 1, enabled: 1 }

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
      { id: 16, parentId: 5, name: 'AI Provider', type: 'M', path: '/system/ai-provider', icon: 'MagicStick', sort: 6, visible: 1, enabled: 1 },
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
  // 概览和使用说明对所有登录用户开放，不依赖数据库菜单；后台已配置同路径菜单时以后台为准
  if (!hasMenuPath(menus, '/dashboard')) menus = [dashboardMenu, ...menus]
  if (!hasMenuPath(menus, '/guide')) menus = [...menus, guideMenu]
  return menus
})

function loadUnread() {
  if (!getToken()) return
  unreadNotifyCount().then(r => { unreadCount.value = Number(r.data || 0) }).catch(() => { unreadCount.value = 0 })
}

onMounted(() => {
  if (window.matchMedia) {
    narrowMql = window.matchMedia(NARROW_QUERY)
    onNarrowChange(narrowMql)
    narrowMql.addEventListener('change', onNarrowChange)
  }
  if (!useMock && getToken()) {
    void loadMenus()
  }
  loadUnread()
  unreadTimer = window.setInterval(loadUnread, 60000)
})

onUnmounted(() => {
  if (narrowMql) narrowMql.removeEventListener('change', onNarrowChange)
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
  tabs.value = []
  ElMessage.success('已退出登录')
  await router.replace('/login')
}
</script>
