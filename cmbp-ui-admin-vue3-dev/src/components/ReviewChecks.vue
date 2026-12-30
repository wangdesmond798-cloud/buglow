<template>
  <div class="review-checks">
    <div class="checks-head">
      <span>验收项 {{ done }}/{{ pkg.checks.length }}</span>
      <el-button v-if="editable" link type="primary" @click="setAll(done < pkg.checks.length)">
        {{ done < pkg.checks.length ? '全部勾选' : '全部取消' }}
      </el-button>
    </div>
    <el-checkbox
      v-for="c in pkg.checks"
      :key="c.id"
      v-model="c.checked"
      :disabled="!editable"
      class="check-item"
      @change="save"
    >{{ c.text }}</el-checkbox>
  </div>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { ElMessage } from 'element-plus'
import { saveReviewChecks } from '../api/bugflow'
import { errorMessage } from '../api/http'
import type { ReviewPackage } from '../types'

const props = defineProps<{ taskId: number; pkg: ReviewPackage; editable: boolean }>()
const done = computed(() => props.pkg.checks.filter(c => c.checked).length)
let chain: Promise<unknown> = Promise.resolve()

function setAll(value: boolean) {
  props.pkg.checks.forEach(c => { c.checked = value })
  save()
}

/** 依次保存，避免快速勾选时后发先至 */
function save() {
  const id = props.taskId
  const ids = props.pkg.checks.filter(c => c.checked).map(c => c.id)
  chain = chain.then(() => saveReviewChecks(id, ids)).catch(e => {
    ElMessage.error({ message: errorMessage(e, '保存勾选失败'), grouping: true })
  })
}
</script>

<style scoped>
.checks-head { display: flex; justify-content: space-between; align-items: center; margin-bottom: 6px; font-weight: 600; font-size: 14px; }
.check-item { display: flex; align-items: flex-start; height: auto; margin: 0 0 8px; white-space: normal; }
.check-item :deep(.el-checkbox__input) { margin-top: 3px; }
.check-item :deep(.el-checkbox__label) { line-height: 1.5; overflow-wrap: anywhere; }
</style>
