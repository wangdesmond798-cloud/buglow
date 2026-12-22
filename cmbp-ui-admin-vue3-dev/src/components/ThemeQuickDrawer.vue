<template>
  <el-drawer
    :model-value="modelValue"
    title="页面样式"
    size="360px"
    append-to-body
    @update:model-value="emit('update:modelValue', $event)"
  >
    <p class="drawer-desc">调整后立即预览，约 1.5 秒自动保存到当前账号。</p>
    <ThemeForm compact />
    <p v-if="themePersist.tip" class="save-tip">{{ themePersist.tip }}</p>

    <template #footer>
      <div class="drawer-footer">
        <el-button @click="openFull">打开完整设置</el-button>
        <el-button
          v-if="isAdmin"
          type="warning"
          plain
          :loading="savingOrg"
          @click="handleSaveOrg"
        >
          设为组织默认
        </el-button>
      </div>
    </template>
  </el-drawer>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import ThemeForm from './ThemeForm.vue'
import { saveAsOrgDefault, themePersist } from '../store/theme'
import { userState } from '../store/user'

defineProps<{ modelValue: boolean }>()
const emit = defineEmits<{ 'update:modelValue': [value: boolean] }>()

const router = useRouter()
const savingOrg = ref(false)
const isAdmin = computed(() => userState.user?.role === 'admin')

function openFull() {
  emit('update:modelValue', false)
  void router.push('/system/theme')
}

async function handleSaveOrg() {
  savingOrg.value = true
  const ok = await saveAsOrgDefault()
  savingOrg.value = false
  if (ok) ElMessage.success('已设为组织默认主题')
  else ElMessage.error('保存失败，请确认已执行 patch 且当前为管理员')
}
</script>

<style scoped>
.drawer-desc {
  margin: 0 0 18px;
  font-size: 12px;
  color: #94a3b8;
  line-height: 1.5;
}
.save-tip {
  margin: 4px 0 0;
  font-size: 12px;
  color: #94a3b8;
}
.drawer-footer {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}
</style>
