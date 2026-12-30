<script setup lang="ts">
import { markRaw, type Component } from 'vue'
import {
  Avatar,
  Bell,
  Brush,
  Clock,
  DataBoard,
  Document,
  Grid,
  Guide,
  List,
  Menu as MenuIcon,
  OfficeBuilding,
  Setting,
  Tickets,
  Tools,
  User,
  UserFilled
} from '@element-plus/icons-vue'
import type { SysMenu } from '../types'

defineOptions({ name: 'MenuTree' })

const props = defineProps<{ menus: SysMenu[] }>()

const iconMap: Record<string, Component> = {
  Avatar: markRaw(Avatar),
  Bell: markRaw(Bell),
  Brush: markRaw(Brush),
  Clock: markRaw(Clock),
  DataBoard: markRaw(DataBoard),
  Document: markRaw(Document),
  Grid: markRaw(Grid),
  Guide: markRaw(Guide),
  List: markRaw(List),
  Menu: markRaw(MenuIcon),
  OfficeBuilding: markRaw(OfficeBuilding),
  Setting: markRaw(Setting),
  Tickets: markRaw(Tickets),
  Tools: markRaw(Tools),
  User: markRaw(User),
  UserFilled: markRaw(UserFilled)
}

function iconOf(name?: string): Component {
  return (name && iconMap[name]) || markRaw(List)
}

function keyOf(menu: SysMenu): string {
  return String(menu.id ?? menu.path ?? menu.name)
}
</script>

<template>
  <template v-for="menu in props.menus" :key="keyOf(menu)">
    <el-sub-menu v-if="menu.children && menu.children.length" :index="menu.path || keyOf(menu)">
      <template #title>
        <el-icon><component :is="iconOf(menu.icon)" /></el-icon>
        <span>{{ menu.name }}</span>
      </template>
      <MenuTree :menus="menu.children" />
    </el-sub-menu>
    <el-menu-item v-else-if="menu.type !== 'B'" :index="menu.path || ''">
      <el-icon><component :is="iconOf(menu.icon)" /></el-icon>
      <span>{{ menu.name }}</span>
    </el-menu-item>
  </template>
</template>
