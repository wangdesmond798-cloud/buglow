<template>
  <div class="page-card guide-page">
    <h2>使用说明</h2>
    <p class="sub">从接入项目到复核修复结果。AI 只修改本机工作副本，不会自动提交或推送代码，修复状态也不会回写禅道。</p>

    <el-collapse v-model="active">
      <el-collapse-item title="一、接入项目" name="setup">
        <ol>
          <li>管理员或负责人进入<router-link v-if="canSettings" to="/settings">系统配置</router-link><span v-else>「系统配置」</span>，点击「新增项目」，填写编码、名称和禅道产品或项目 ID。</li>
          <li>在「问题记录连接」中填写禅道根地址和账号；留空时使用后端的全局配置。</li>
          <li>在「代码仓库」中填写仓库地址、基准分支和本地工作副本。多人共用一个项目时，各自在本机后端设置环境变量 <code>BUGFLOW_LOCAL_PATH</code> 并重启本机后端，它优先于项目里的默认路径。</li>
          <li>保存后再次编辑项目，在「项目成员」中添加同事，在「AI 与说明书」中写明编码规范和禁止事项。</li>
          <li>回到<router-link to="/projects">我的项目</router-link>，点击「手动同步禅道」拉取缺陷和需求。</li>
        </ol>
      </el-collapse-item>

      <el-collapse-item title="二、修复单个缺陷" name="fix">
        <ol>
          <li>从「我的项目」进入缺陷清单，点击「一键修复」。</li>
          <li>任务在后台执行，可以切换页面或刷新浏览器。列表上方显示执行进度，点击「查看步骤」能看到 AI 正在做什么，结束后列表自动刷新。</li>
          <li>同一工作副本上的任务按提交顺序排队，一次只执行一个。</li>
          <li>执行成功后任务变为「本地已修复」。小范围补充可以直接在「AI 对话」里追问。</li>
        </ol>
      </el-collapse-item>

      <el-collapse-item title="三、复核与返工" name="review">
        <ol>
          <li>在<router-link to="/tasks">任务中心</router-link>打开任务「详情」，查看改动摘要、变更文件、风险点和建议测点。</li>
          <li>验证后逐条勾选验收项，再点击「复核」通过。没有勾完时只能「强制通过」，这次操作会留下记录。</li>
          <li>结果不满意时点击「重新修改」，写清问题，系统会沿用同一个 AI 会话开始新一轮。执行失败或被驳回的任务用「继续修复」。</li>
          <li>同一缺陷的任务排在一起。旧轮次标为「已替代」，只能查看；复核和返工都在最新一轮上进行。</li>
          <li>「取消修改」会把本轮改过的文件恢复到修改前。取消最新一轮后，上一轮恢复为可操作。没有改动快照的历史任务不显示这个按钮。</li>
          <li>复核意见、返工意见和留言都保存在任务详情里。留言只作记录，不会发给 AI。</li>
        </ol>
      </el-collapse-item>

      <el-collapse-item title="四、批量修复" name="batch">
        <ol>
          <li>在缺陷清单勾选多条缺陷，点击「批量修复」。</li>
          <li>默认先执行优先级高的缺陷，同优先级按勾选顺序；也可以完全按勾选顺序执行。</li>
          <li>某一条失败后，可以选择继续执行后续缺陷，或停止整个批次。</li>
          <li>已修复、已解决或已有进行中任务的缺陷会自动跳过，每一条开始前还会再检查一次。</li>
          <li>需要按业务模块分组时，使用「Orca 分配任务」生成分批计划：Codex 决策者分批，Orca 统筹建隔离工作树并选定执行 Agent。</li>
        </ol>
      </el-collapse-item>

      <el-collapse-item title="五、已修复的缺陷再次出现" name="reopen">
        <ol>
          <li>本地状态为「已修复（复核通过）」「已解决（本地）」或「本地 AI 已解决」的缺陷不能再次发起修复。</li>
          <li>禅道同步不会重置本地状态。需要再修时，在缺陷清单点击「重新打开」，缺陷恢复为待处理。</li>
        </ol>
      </el-collapse-item>

      <el-collapse-item title="六、中断和额度用尽" name="trouble">
        <ol>
          <li>执行期间本机后端退出，下次启动时会把中断的任务标为失败。工作副本里可能留有部分改动，检查后再「继续修复」。</li>
          <li>中断的批次标为「已中断」，剩余缺陷不会自动执行，需要重新勾选提交。Codex 派单计划会保留未执行的条目，可以手动继续。</li>
          <li>AI 额度用尽时不会自动重试。批次会跳过剩余缺陷，Codex 派单计划会暂停并保留剩余条目。</li>
        </ol>
      </el-collapse-item>

      <el-collapse-item title="七、切换 AI 和调整界面" name="other">
        <ol>
          <li>在<router-link v-if="canOpenMenu('/system/ai-provider')" to="/system/ai-provider">AI Provider</router-link><span v-else>「AI Provider」</span>页面启用或修改 AI 配置，保存后立即生效。</li>
          <li>在项目配置的「AI 与说明书」中可以为单个项目指定默认 AI。</li>
          <li>顶栏的月亮或太阳图标切换深浅色，画笔图标快速调整主题。列表列和筛选项在「外观与列表」中设置。</li>
        </ol>
      </el-collapse-item>
    </el-collapse>
  </div>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import { canOpenMenu } from '../../../store/menu'
import { userState } from '../../../store/user'

const active = ref(['setup', 'fix', 'review', 'batch'])
const canSettings = computed(() => userState.user?.role === 'admin' || canOpenMenu('/settings'))
</script>

<style scoped>
.guide-page { max-width: 900px; color: var(--bf-text); }
h2 { margin: 0 0 6px; font-size: 20px; }
.sub { margin: 0 0 16px; font-size: 13px; line-height: 1.7; color: var(--bf-muted); }
ol { margin: 0; padding-left: 22px; font-size: 14px; line-height: 1.9; color: var(--bf-text); }
a { margin: 0 4px; color: var(--el-color-primary); }
code { padding: 1px 5px; border-radius: 4px; background: color-mix(in srgb, var(--bf-primary) 10%, transparent); }
.guide-page :deep(.el-collapse-item__header) { font-size: 15px; font-weight: 600; }
</style>
