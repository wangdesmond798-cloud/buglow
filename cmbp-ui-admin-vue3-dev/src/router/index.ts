import { createRouter, createWebHistory } from 'vue-router'
import MainLayout from '../layout/Layout.vue'
import LoginView from '../views/login/LoginView.vue'
import BugListView from '../views/bugflow/bug/BugListView.vue'
import ProjectView from '../views/bugflow/bug/ProjectView.vue'
import DashboardView from '../views/bugflow/dashboard/DashboardView.vue'
import GuideView from '../views/bugflow/guide/GuideView.vue'
import RequirementView from '../views/bugflow/requirement/RequirementView.vue'
import TaskView from '../views/bugflow/task/TaskView.vue'
import SettingsView from '../views/bugflow/settings/SettingsView.vue'
import UserView from '../views/system/UserView.vue'
import RoleView from '../views/system/RoleView.vue'
import MenuView from '../views/system/MenuView.vue'
import DeptView from '../views/system/DeptView.vue'
import ThemeView from '../views/system/ThemeView.vue'
import NotifyView from '../views/system/NotifyView.vue'
import JobView from '../views/system/JobView.vue'
import AiProviderView from '../views/system/AiProviderView.vue'
import { getToken } from '../store/user'

const router = createRouter({
  history: createWebHistory(),
  routes: [
    {
      path: '/login',
      name: 'login',
      component: LoginView,
      meta: { title: '登录', public: true }
    },
    {
      path: '/',
      component: MainLayout,
      children: [
        { path: '', redirect: '/projects' },
        { path: 'dashboard', component: DashboardView, name: 'dashboard', meta: { title: '工作台概览' } },
        { path: 'guide', component: GuideView, name: 'guide', meta: { title: '使用说明' } },
        { path: 'projects', component: ProjectView, name: 'projects', meta: { title: '我的项目' } },
        { path: 'bugs', component: BugListView, name: 'bugs', meta: { title: '缺陷清单' } },
        { path: 'requirements', component: RequirementView, name: 'requirements', meta: { title: '需求清单' } },
        { path: 'tasks', component: TaskView, name: 'tasks', meta: { title: '任务中心' } },
        { path: 'settings', component: SettingsView, name: 'settings', meta: { title: '系统配置' } },
        { path: 'system/user', component: UserView, name: 'system-user', meta: { title: '用户管理' } },
        { path: 'system/role', component: RoleView, name: 'system-role', meta: { title: '角色管理' } },
        { path: 'system/menu', component: MenuView, name: 'system-menu', meta: { title: '菜单管理' } },
        { path: 'system/dept', component: DeptView, name: 'system-dept', meta: { title: '部门管理' } },
        { path: 'system/theme', component: ThemeView, name: 'system-theme', meta: { title: '外观与列表' } },
        { path: 'system/list-design', redirect: { path: '/system/theme', query: { tab: 'list' } } },
        { path: 'system/org-theme', redirect: '/system/theme' },
        { path: 'system/notify', component: NotifyView, name: 'system-notify', meta: { title: '消息提醒' } },
        { path: 'system/job', component: JobView, name: 'system-job', meta: { title: '定时任务' } },
        { path: 'system/ai-provider', component: AiProviderView, name: 'system-ai-provider', meta: { title: 'AI Provider' } }
      ]
    }
  ]
})

router.beforeEach(to => {
  document.title = to.meta.title ? `${to.meta.title} · BugFlow` : 'BugFlow'
  if (to.meta.public) {
    if (getToken() && to.path === '/login') {
      return { path: '/projects' }
    }
    return true
  }
  if (!getToken()) {
    return { path: '/login', query: { redirect: to.fullPath } }
  }
  return true
})

export default router
