<template>
  <el-config-provider :size="themeState.size">
    <router-view />
  </el-config-provider>
</template>

<script setup lang="ts">
import { watch } from 'vue'
import { ElConfigProvider } from 'element-plus'
import { loadTheme, themeState } from './store/theme'
import { userState } from './store/user'

// 账号切换时重新加载该账号的界面设计配置
watch(
  () => userState.user?.username,
  () => {
    void loadTheme()
  },
  { immediate: true }
)
</script>
