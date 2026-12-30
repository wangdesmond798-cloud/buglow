<template>
  <div class="page-card">
    <div class="project-bar">
      <el-button link type="primary" @click="backToProjects">
        <el-icon><ArrowLeft /></el-icon> 我的项目
      </el-button>
      <el-divider direction="vertical" />
      <span class="project-bar-label">当前项目</span>
      <span class="project-bar-name">{{ currentModule?.name || (currentModuleId ? `项目 #${currentModuleId}` : '全部项目') }}</span>
      <span class="project-bar-tip">
        {{ currentModule ? (currentModule.description || `负责人：${currentModule.owner || '-'}`) : '' }}
      </span>
      <el-button v-if="currentModuleId" link type="primary" style="margin-left: auto" @click="openInstructions">
        项目说明书
      </el-button>
    </div>

    <div class="stats-grid" v-loading="loading">
      <button type="button" class="stat-card" :class="{ active: filterValues.resolveStatus === 'SOLVED' }" @click="filterByStatus('resolveStatus', 'SOLVED')">
        <span class="stat-dot resolved"></span>
        <span class="stat-value">{{ stats.resolved }}</span>
        <span class="stat-name">已解决</span>
      </button>
      <button type="button" class="stat-card" :class="{ active: filterValues.resolveStatus === 'UNSOLVED' }" @click="filterByStatus('resolveStatus', 'UNSOLVED')">
        <span class="stat-dot open"></span>
        <span class="stat-value">{{ stats.unresolved }}</span>
        <span class="stat-name">未解决</span>
      </button>
      <button type="button" class="stat-card" :class="{ active: filterValues.confirmStatus === 'CONFIRMED' }" @click="filterByStatus('confirmStatus', 'CONFIRMED')">
        <span class="stat-dot confirm"></span>
        <span class="stat-value">{{ stats.confirmed }}</span>
        <span class="stat-name">已确认</span>
      </button>
      <button type="button" class="stat-card" :class="{ active: filterValues.confirmStatus === 'UNCONFIRMED' }" @click="filterByStatus('confirmStatus', 'UNCONFIRMED')">
        <span class="stat-dot done"></span>
        <span class="stat-value">{{ stats.unconfirmed }}</span>
        <span class="stat-name">未确认</span>
      </button>
      <div class="stat-total">
        <span class="stat-total-label">当前筛选合计</span>
        <span class="stat-total-value">{{ stats.total }}</span>
      </div>
    </div>

    <FuzzySearch
      v-model="fuzzyKeyword"
      :settings="fuzzySettings"
      :loading="loading"
      @search="onFuzzySearch"
    />

    <AdvancedFilter
      v-model="filterValues"
      :filters="filters"
      :settings="filterSettings"
      :modules="modules"
      @search="reload"
      @reset="reload"
    />

    <div class="toolbar">
      <el-button :loading="syncing" @click="sync">手动同步禅道</el-button>
      <el-button
        type="warning"
        :disabled="!selectedBugs.length || batchRunning"
        :loading="batchStarting"
        @click="openBatchFix"
      >批量修复{{ selectedBugs.length ? `（${selectedBugs.length}）` : '' }}</el-button>
      <el-button type="primary" :loading="dispatchStarting" @click="openDispatchDialog">Orca 分配任务</el-button>
      <span v-if="selectedBugs.length" class="toolbar-tip">已选 {{ selectedBugs.length }} 条缺陷</span>
      <el-button v-if="lastBatchId" link type="primary" @click="openBatchProgress(lastBatchId!)">查看上次批量进度</el-button>
      <el-button v-if="lastDispatchId" link type="primary" @click="openDispatchProgress(lastDispatchId!)">查看上次派单计划</el-button>
    </div>

    <RunningTasks :items="liveTasks" :now="now" />

    <el-table
      :data="bugs"
      v-loading="loading"
      :stripe="settings.striped"
      :border="settings.border"
      :size="settings.size"
      row-key="id"
      @selection-change="onSelectionChange"
      style="width: 100%"
    >
      <el-table-column type="selection" width="46" reserve-selection />
      <el-table-column v-if="settings.showIndex" type="index" label="#" width="60" />
      <template v-for="column in columns" :key="column.key">
        <el-table-column v-if="column.key === 'id'" :label="column.label" :width="column.width">
          <template #default="{ row }">
            {{ (row as BugItem).sourceBugId ?? (row as BugItem).id }}
          </template>
        </el-table-column>
        <el-table-column v-else-if="column.key === 'title'" :label="column.label" :min-width="column.minWidth">
          <template #default="{ row }">
            <el-link type="primary" @click="openDetail(row as BugItem)">{{ row.title }}</el-link>
          </template>
        </el-table-column>
        <el-table-column v-else-if="column.key === 'severity'" :label="column.label" :width="column.width">
          <template #default="{ row }">
            <el-tag :type="severityType(row.severity)" size="small" effect="plain">{{ row.severity || '-' }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column v-else-if="column.key === 'sourceStatus'" :label="column.label" :width="column.width">
          <template #default="{ row }">
            <el-tag :type="sourceStatusType(row.sourceStatus)" size="small" effect="plain">
              {{ row.sourceStatusName || sourceStatusLabel(row.sourceStatus) || '-' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column v-else-if="column.key === 'fixStatus'" :label="column.label" :width="column.width">
          <template #default="{ row }">
            <div class="status-tags">
              <el-tag :type="row.resolveStatus === 'SOLVED' ? 'success' : 'info'" size="small">
                {{ row.resolveStatus === 'SOLVED' ? '已解决' : '未解决' }}
              </el-tag>
              <el-tag :type="row.confirmStatus === 'CONFIRMED' ? 'primary' : 'warning'" size="small" effect="plain">
                {{ row.confirmStatus === 'CONFIRMED' ? '已确认' : '未确认' }}
              </el-tag>
              <el-tag v-if="row.fixStatus && row.fixStatus !== 'PENDING' && row.fixStatus !== 'ASSIGNED'"
                :type="statusType(row.fixStatus)" size="small" effect="dark">
                {{ statusLabel(row.fixStatus) }}
              </el-tag>
            </div>
          </template>
        </el-table-column>
        <el-table-column v-else-if="column.key === 'actions'" :label="column.label" :width="column.width" class-name="col-actions" fixed="right">
          <template #default="{ row }">
            <el-button v-if="isBugDone(row.fixStatus)" link type="warning" @click="reopen(row as BugItem)">重新打开</el-button>
            <template v-else>
              <el-button
                link type="warning"
                :loading="autoFixingId === row.id"
                :disabled="liveBugIds.has(row.id)"
                @click="autoFix(row as BugItem)"
              >{{ liveBugIds.has(row.id) ? '处理中' : '一键修复' }}</el-button>
              <el-button link type="primary" @click="openCreateTask(row as BugItem)">建任务</el-button>
            </template>
            <el-button
              v-if="!['FIXED', 'RESOLVED', 'AI_RESOLVED'].includes(row.fixStatus)"
              link type="success"
              @click="markLocalAiResolved(row as BugItem)"
            >本地 AI 已解决</el-button>
            <el-button
              v-if="row.fixStatus !== 'FIXED' && row.fixStatus !== 'RESOLVED'"
              link type="primary"
              @click="resolveBug(row as BugItem)"
            >标记已解决</el-button>
            <el-button link type="danger" @click="ignore(row as BugItem)">忽略</el-button>
          </template>
        </el-table-column>
        <el-table-column
          v-else
          :prop="column.key"
          :label="column.label"
          :width="column.width"
          :min-width="column.minWidth"
          :fixed="column.fixed"
        />
      </template>
    </el-table>

    <div class="pager">
      <el-pagination
        background
        layout="total, sizes, prev, pager, next"
        :total="total"
        v-model:current-page="query.pageNum"
        v-model:page-size="query.pageSize"
        :page-sizes="[10, 20, 50, 100]"
        @current-change="load"
        @size-change="reload"
      />
    </div>

    <el-drawer v-model="detailVisible" :title="current?.title || '缺陷详情'" size="520px">
      <template v-if="current">
        <el-descriptions :column="2" border size="small">
          <el-descriptions-item label="编号">{{ current.sourceBugId ?? current.id }}</el-descriptions-item>
          <el-descriptions-item label="项目模块">{{ current.moduleName }}</el-descriptions-item>
          <el-descriptions-item label="禅道状态">{{ current.sourceStatusName || sourceStatusLabel(current.sourceStatus) || '-' }}</el-descriptions-item>
          <el-descriptions-item label="解决状态">
            <el-tag :type="current.resolveStatus === 'SOLVED' ? 'success' : 'info'" size="small">
              {{ current.resolveStatus === 'SOLVED' ? '已解决' : '未解决' }}
            </el-tag>
          </el-descriptions-item>
          <el-descriptions-item label="确认状态">
            <el-tag :type="current.confirmStatus === 'CONFIRMED' ? 'primary' : 'warning'" size="small">
              {{ current.confirmStatus === 'CONFIRMED' ? '已确认' : '未确认' }}
            </el-tag>
          </el-descriptions-item>
          <el-descriptions-item label="严重程度">{{ current.severity }}</el-descriptions-item>
          <el-descriptions-item label="责任人">{{ current.assignee }}</el-descriptions-item>
          <el-descriptions-item label="修复状态">{{ statusLabel(current.fixStatus) }}</el-descriptions-item>
        </el-descriptions>
        <h4>复现步骤</h4>
        <div v-if="current.steps" class="steps-html" v-html="current.steps" @click="onStepsClick"></div>
        <div v-else class="muted">暂无描述</div>
        <div class="history-head">
          <h4>历史记录</h4>
          <div class="history-actions">
            <el-button link type="primary" :loading="loadingHistory" @click="current && loadBugHistory(current.id, true)">
              从禅道刷新
            </el-button>
            <el-button link type="primary" :loading="pullingAllHistory" @click="pullAllHistories">
              补拉全部历史
            </el-button>
          </div>
        </div>
        <div v-if="historyProgress && (historyProgress.running || historyProgress.done)" class="history-progress">
          后台补拉历史：{{ historyProgress.done }} / {{ historyProgress.total }} 条缺陷，已入库 {{ historyProgress.rows }} 条记录
          <span v-if="historyProgress.running">（进行中）</span>
          <span v-else-if="historyProgress.failed">（失败 {{ historyProgress.failed }} 条）</span>
        </div>
        <el-timeline v-if="bugHistories.length" class="bug-history-timeline">
          <el-timeline-item
            v-for="h in bugHistories"
            :key="h.actionId"
            :timestamp="h.actionDate || ''"
            placement="top"
          >
            <div class="history-item">
              <span class="history-actor">{{ h.actor || '未知' }}</span>
              <el-tag v-if="h.actionName" size="small" type="info">{{ h.actionName }}</el-tag>
              <div v-if="h.descHtml" class="history-rich" v-html="h.descHtml" @click="onStepsClick"></div>
              <div
                v-if="h.comment && h.comment !== h.descHtml"
                class="history-rich history-comment"
                v-html="h.comment"
                @click="onStepsClick"
              ></div>
            </div>
          </el-timeline-item>
        </el-timeline>
        <div v-else class="muted">暂无历史记录（同步缺陷时自动补拉，也可点击「补拉全部历史」）</div>
        <el-dialog v-model="imagePreview" title="截图预览" width="min(90vw, 1000px)" append-to-body>
          <img v-if="previewUrl" :src="previewUrl" style="width: 100%" />
        </el-dialog>
        <div class="drawer-actions">
          <el-button v-if="isBugDone(current.fixStatus)" type="warning" plain @click="reopen(current)">重新打开</el-button>
          <el-button v-else type="primary" :loading="autoFixingId === current.id" :disabled="liveBugIds.has(current.id)" @click="autoFix(current)">
            {{ liveBugIds.has(current.id) ? '正在后台处理' : '一键修复当前缺陷' }}
          </el-button>
        </div>
        <RunningTasks :items="liveTasks.filter(p => p.bugId === current?.id)" :now="now" />
        <h4>关联修复任务</h4>
        <el-timeline v-if="bugTasks.length">
          <el-timeline-item v-for="t in bugTasks" :key="t.id" :timestamp="formatDateTime(t.createdAt)" placement="top">
            <el-tag size="small" :type="statusType(t.status)">{{ t.runState === 'QUEUED' ? '排队中' : statusLabel(t.status) }}</el-tag>
            <span style="margin-left: 8px">{{ roundLabel(t) }} 任务 #{{ t.id }}</span>
            <el-button link type="primary" style="margin-left: 8px" @click="taskDetailRef?.open(t.id)">详情</el-button>
            <el-button
              link type="primary"
              style="margin-left: 8px"
              @click="openChat(t.id, t.chatId, isChatReadonly(t.status))"
            >对话</el-button>
            <el-button
              v-if="isReworkable(t.status) && !isBugDone(current.fixStatus)"
              link type="warning"
              style="margin-left: 8px"
              :loading="reworkingTaskId === t.id"
              @click="openRework(t as FixTask)"
            >继续修复</el-button>
            <div v-if="t.acceptance" class="muted">验收：{{ t.acceptance }}</div>
          </el-timeline-item>
        </el-timeline>
        <el-empty v-else description="尚未创建修复任务" :image-size="60" />
      </template>
    </el-drawer>

    <el-dialog v-model="createVisible" title="创建修复任务" width="520px">
      <el-form label-width="90px" v-if="current">
        <el-form-item label="缺陷">{{ current.title }}</el-form-item>
        <el-form-item label="代码仓库">
          <span>{{ currentModule?.repo || '未配置' }}</span>
          <el-link v-if="canManage" type="primary" style="margin-left: 8px" @click="goRepoConfig">去配置</el-link>
        </el-form-item>
        <el-form-item label="基准分支">
          <span>{{ currentModule?.defaultBranch || 'main（默认）' }}</span>
        </el-form-item>
        <el-form-item label="验收标准">
          <el-input v-model="taskForm.acceptance" type="textarea" :rows="3" placeholder="每行一条，例如：修复空指针异常" />
        </el-form-item>
        <el-alert v-if="!currentModule?.repo" type="warning" :closable="false" show-icon
          title="当前项目尚未配置代码仓库，建议先在「系统管理 → 项目配置 → 代码仓库」中维护。" />
      </el-form>
      <template #footer>
        <el-button @click="createVisible = false">取消</el-button>
        <el-button type="primary" :loading="creating" @click="submitTask">创建并指派</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="reworkVisible" title="重新修改" width="520px">
      <el-form label-width="100px" v-if="reworkTarget">
        <el-form-item label="上一轮任务">
          <span>任务 #{{ reworkTarget.id }} · {{ statusLabel(reworkTarget.status) }}</span>
        </el-form-item>
        <el-form-item label="复核意见">
          <el-input
            v-model="reworkForm.comment"
            type="textarea"
            :rows="4"
            placeholder="写清楚上一轮哪里不对，例如：按钮点击后仍报空指针，需增加空值判断"
          />
        </el-form-item>
        <el-form-item label="本轮补充验收">
          <el-input
            v-model="reworkForm.acceptance"
            type="textarea"
            :rows="3"
            placeholder="可选；留空则继承上一轮验收标准"
          />
        </el-form-item>
        <el-alert type="info" :closable="false" show-icon
          title="将新建返工任务并在后台执行，旧任务标为「已替代」并保留修复结果；改动仍只发生在本地工作副本，不自动提交或推送。" />
      </el-form>
      <template #footer>
        <el-button @click="reworkVisible = false">取消</el-button>
        <el-button type="warning" :loading="reworkingTaskId !== null" @click="submitRework">开始重新修改</el-button>
      </template>
    </el-dialog>

    <!-- 项目说明书：AI 执行时读取并遵守 -->
    <el-dialog v-model="instructionsVisible" title="项目说明书 · AI 执行约束" width="560px">
      <el-alert type="info" :closable="false" show-icon
        title="AI 执行一键修复、继续修复与对话追问时都会读取并严格遵守此处内容，例如：不允许修改公共类、不允许直接修改数据库。" />
      <el-input
        v-model="instructionsDraft"
        type="textarea"
        :rows="8"
        :disabled="!canManage"
        placeholder="不允许修改公共类&#10;不允许直接修改数据库"
        style="margin-top: 12px"
      />
      <template #footer>
        <el-button @click="instructionsVisible = false">关闭</el-button>
        <el-button v-if="canManage" type="primary" :loading="savingInstructions" @click="saveInstructions">保存说明书</el-button>
      </template>
    </el-dialog>

    <!-- 批量修复确认弹窗 -->
    <el-dialog v-model="batchDialogVisible" title="批量修复" width="640px">
      <el-alert type="info" :closable="false" show-icon
        title="选中缺陷将加入同一批次，由 Cursor 在后台逐个串行修改本地工作副本；同一时刻只修复一个，避免并发写冲突。" />
      <el-alert v-if="batchDoneCount" type="warning" :closable="false" show-icon style="margin-top: 8px"
        :title="`其中 ${batchDoneCount} 条缺陷已修复或已解决，将被跳过。`" />
      <div class="batch-selected">
        <div class="batch-selected-title">待修复缺陷（{{ selectedBugs.length }}）</div>
        <div class="batch-selected-list">
          <div v-for="bug in batchPreview" :key="bug.id" class="batch-selected-item">
            <span class="batch-bug-id">#{{ bug.sourceBugId ?? bug.id }}</span>
            <el-tag v-if="isBugDone(bug.fixStatus)" size="small" type="info">跳过</el-tag>
            <el-tag v-else-if="bug.priority" size="small" effect="plain">{{ bug.priority }}</el-tag>
            <span class="batch-bug-title">{{ bug.title }}</span>
          </div>
        </div>
      </div>
      <el-form label-width="100px" style="margin-top: 14px">
        <el-form-item label="执行顺序">
          <el-radio-group v-model="batchSortPolicy">
            <el-radio value="PRIORITY">优先级高的先执行</el-radio>
            <el-radio value="SELECTED">按勾选顺序</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="失败处理">
          <el-radio-group v-model="batchFailPolicy">
            <el-radio value="CONTINUE">继续执行后续缺陷</el-radio>
            <el-radio value="STOP">停止批次</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="统一验收标准">
          <el-input
            v-model="batchAcceptance"
            type="textarea"
            :rows="3"
            placeholder="可选；每行一条，将作为本批次所有缺陷的补充要求，例如：修复空指针并补充单元测试"
          />
        </el-form-item>
        <el-form-item label="批次名称">
          <el-input v-model="batchName" placeholder="可选；留空自动生成" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="batchDialogVisible = false">取消</el-button>
        <el-button type="warning" :loading="batchStarting" :disabled="batchDoneCount === selectedBugs.length" @click="submitBatchFix">开始批量修复</el-button>
      </template>
    </el-dialog>

    <!-- 批量修复进度抽屉 -->
    <el-drawer v-model="batchProgressVisible" size="720px">
      <template #header>
        <div class="batch-progress-header">
          <span class="batch-progress-title">批量修复进度</span>
          <el-tag v-if="batchDetail" size="small" :type="batchStatusTag(batchDetail.batch.status)" effect="plain">
            {{ batchStatusLabel(batchDetail.batch.status) }}
          </el-tag>
          <el-tag v-if="lastBatchId" size="small" type="info" effect="plain">批次 #{{ lastBatchId }}</el-tag>
        </div>
      </template>
      <div v-if="batchDetail" class="batch-progress-body">
        <el-progress
          :percentage="batchPercent()"
          :status="batchDetail.batch.status === 'COMPLETED' ? 'success' : undefined"
          :stroke-width="18"
          text-inside
        />
        <div class="batch-stat-row">
          <span>总数 {{ batchDetail.batch.total }}</span>
          <span class="batch-stat ok">成功 {{ batchDetail.batch.succeeded }}</span>
          <span class="batch-stat bad">失败 {{ batchDetail.batch.failed }}</span>
          <span class="batch-stat skip">跳过 {{ batchDetail.batch.skipped }}</span>
          <span v-if="batchDetail.batch.failPolicy">{{ batchDetail.batch.failPolicy === 'STOP' ? '失败即停' : '失败后继续' }}</span>
          <span v-if="batchDetail.batch.sortPolicy">{{ batchDetail.batch.sortPolicy === 'PRIORITY' ? '优先级优先' : '按勾选顺序' }}</span>
        </div>
        <el-alert
          v-if="batchDetail.batch.status === 'RUNNING'"
          type="info"
          :closable="false"
          show-icon
          :title="batchDetail.batch.currentBugTitle
            ? `正在修复：#${batchDetail.batch.currentSourceBugId ?? batchDetail.batch.currentBugId} ${batchDetail.batch.currentBugTitle}`
            : '正在准备执行…'"
        />
        <RunningTasks v-if="batchRunning" :items="liveTasks.filter(p => p.bugId === batchDetail?.batch.currentBugId)" :now="now" />
        <div class="batch-items">
          <div v-for="item in batchDetail.items" :key="item.id" class="batch-item" :class="item.status.toLowerCase()">
            <div class="batch-item-head">
              <el-tag size="small" :type="itemStatusTag(item.status)" effect="plain">{{ itemStatusLabel(item.status) }}</el-tag>
              <span class="batch-item-bug">#{{ item.sourceBugId ?? item.bugId }} {{ item.bugTitle }}</span>
            </div>
            <div v-if="item.message" class="batch-item-msg">{{ item.message }}</div>
            <div v-if="item.changedFiles" class="batch-item-files">变更文件：{{ item.changedFiles }}</div>
            <div class="batch-item-actions">
              <el-button v-if="item.taskId" link type="primary" @click="taskDetailRef?.open(item.taskId!)">查看任务</el-button>
              <el-button
                v-if="item.taskId"
                link type="primary"
                @click="openChat(item.taskId!, item.chatId || undefined)"
              >查看 AI 对话</el-button>
            </div>
          </div>
        </div>
      </div>
      <div v-else class="batch-empty">
        <el-empty description="暂无批次数据" :image-size="60" />
      </div>
      <template #footer>
        <el-button
          v-if="batchDetail && batchDetail.batch.status === 'RUNNING'"
          type="danger"
          @click="cancelBatch"
        >取消批次</el-button>
        <el-button @click="batchProgressVisible = false">关闭</el-button>
        <el-button type="primary" @click="refreshBatch">刷新进度</el-button>
      </template>
    </el-drawer>

    <!-- Orca 统筹：Codex 决策者按标题/模块分批，Orca 建隔离工作树并选定执行 Agent -->
    <el-dialog v-model="dispatchDialogVisible" title="Orca 分配任务" width="680px">
      <el-alert type="info" :closable="false" show-icon
        title="可按缺陷标题指定修复范围（如「学协会管理」「成果库」），Codex 决策者按标题【】内的业务模块分批并给出理由，再由 Orca 为每条缺陷创建隔离工作树、动态选定执行 Agent 并串行修复。" />
      <el-form label-width="120px" style="margin-top: 14px">
        <el-form-item label="标题关键词">
          <el-select
            v-model="dispatchTitleKeywords"
            multiple filterable allow-create default-first-option
            collapse-tags collapse-tags-tooltip
            placeholder="选择标题中的业务模块，或直接输入关键词；输入 !词 可排除"
            style="width: 100%"
          >
            <el-option v-for="g in titleGroups" :key="g.name" :label="`${g.name}（${g.count}）`" :value="g.name" />
          </el-select>
          <div class="toolbar-tip">留空表示不限标题；多个关键词取并集，可与下方「分配模块」叠加筛选</div>
        </el-form-item>
        <el-form-item label="按标题业务模块分批">
          <el-switch v-model="dispatchGroupByTitle" />
          <span class="toolbar-tip" style="margin-left: 10px">开启后按标题【】内的业务模块分组，不再把所有缺陷挤在一个项目模块里</span>
        </el-form-item>
        <el-form-item v-if="dispatchGroupByTitle" label="标题分组层级">
          <el-select v-model="dispatchTitleLevel" style="width: 100%">
            <el-option :value="0" label="完整路径（如 学术交流管理 / 学协会管理 / 缴费管理）" />
            <el-option :value="1" label="仅一级模块（如 学术交流管理）" />
            <el-option :value="2" label="前两级（如 学术交流管理 / 学协会管理）" />
            <el-option :value="3" label="前三级" />
          </el-select>
        </el-form-item>
        <el-form-item label="分配模块">
          <el-select v-model="dispatchModuleIds" multiple clearable placeholder="留空表示全部已配置本地工作副本的模块" style="width: 100%">
            <el-option v-for="m in modules" :key="m.id" :label="m.name" :value="m.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="统一验收标准">
          <el-input v-model="dispatchAcceptance" type="textarea" :rows="3"
            placeholder="可选；每行一条，将作为本计划所有缺陷的补充要求" />
        </el-form-item>
        <el-form-item label="计划名称">
          <el-input v-model="dispatchName" placeholder="可选；留空自动生成" />
        </el-form-item>
        <el-form-item label="分配后立即执行">
          <el-switch v-model="dispatchAutoExecute" />
          <span class="toolbar-tip" style="margin-left: 10px">关闭则只生成分批计划，稍后可手动启动</span>
        </el-form-item>
      </el-form>
      <el-alert type="success" :closable="false" show-icon
        title='定时任务同样支持：在「系统管理 → 定时任务」选择 codexDispatchJob（Orca 统筹派单），参数可填 {"titleKeywords":"学协会管理","titleLevel":2}。' />
      <template #footer>
        <el-button @click="dispatchDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="dispatchStarting" @click="submitDispatch">生成派单计划</el-button>
      </template>
    </el-dialog>

    <!-- Codex 派单进度抽屉 -->
    <el-drawer v-model="dispatchProgressVisible" size="760px">
      <template #header>
        <div class="batch-progress-header">
          <span class="batch-progress-title">Orca 统筹派单计划</span>
          <el-tag v-if="dispatchDetail" size="small" :type="dispatchStatusTag(dispatchDetail.plan.status)" effect="plain">
            {{ dispatchStatusLabel(dispatchDetail.plan.status) }}
          </el-tag>
          <el-tag v-if="lastDispatchId" size="small" type="info" effect="plain">计划 #{{ lastDispatchId }}</el-tag>
        </div>
      </template>
      <div v-if="dispatchDetail" class="batch-progress-body">
        <el-alert v-if="dispatchDetail.plan.summary" type="info" :closable="false" show-icon
          :title="`分批计划说明（Codex 决策者）：${dispatchDetail.plan.summary}`" />
        <el-progress
          :percentage="dispatchPercent()"
          :status="dispatchDetail.plan.status === 'COMPLETED' ? 'success' : undefined"
          :stroke-width="18"
          text-inside
        />
        <div class="batch-stat-row">
          <span>总数 {{ dispatchDetail.plan.total }}</span>
          <span class="batch-stat ok">成功 {{ dispatchDetail.plan.succeeded }}</span>
          <span class="batch-stat bad">失败 {{ dispatchDetail.plan.failed }}</span>
          <span class="batch-stat skip">跳过 {{ dispatchDetail.plan.skipped }}</span>
          <span>批次 {{ dispatchDetail.plan.batchCount }}</span>
        </div>
        <div v-for="group in dispatchGroups()" :key="group.batchNo" class="dispatch-group">
          <div class="dispatch-group-head">
            <el-tag size="small" type="primary" effect="plain">第 {{ group.batchNo }} 批</el-tag>
            <span class="dispatch-group-module">{{ group.titleGroup || group.moduleName }}</span>
            <span class="dispatch-group-reason">{{ group.reason }}</span>
          </div>
          <div v-for="item in group.items" :key="item.id" class="batch-item" :class="item.status.toLowerCase()">
            <div class="batch-item-head">
              <el-tag size="small" :type="itemStatusTag(item.status)" effect="plain">{{ itemStatusLabel(item.status) }}</el-tag>
              <span class="batch-item-bug">#{{ item.sourceBugId ?? item.bugId }} {{ item.bugTitle }}</span>
            </div>
            <div v-if="item.message" class="batch-item-msg">{{ item.message }}</div>
            <div v-if="item.changedFiles" class="batch-item-files">变更文件：{{ item.changedFiles }}</div>
            <div class="batch-item-actions">
              <el-button v-if="item.taskId" link type="primary" @click="taskDetailRef?.open(item.taskId!)">查看任务</el-button>
              <el-button v-if="item.taskId" link type="primary" @click="openChat(item.taskId!, item.chatId || undefined)">
                查看 AI 对话
              </el-button>
            </div>
          </div>
        </div>
      </div>
      <div v-else class="batch-empty">
        <el-empty description="暂无派单计划" :image-size="60" />
      </div>
      <template #footer>
        <el-button
          v-if="dispatchDetail && dispatchDetail.plan.status === 'RUNNING'"
          type="danger"
          @click="cancelDispatch"
        >取消计划</el-button>
        <el-button
          v-if="dispatchDetail && dispatchDetail.plan.status === 'COMPLETED' && dispatchHasPending()"
          type="primary"
          @click="runPendingDispatch"
        >执行待办分配</el-button>
        <el-button @click="dispatchProgressVisible = false">关闭</el-button>
        <el-button @click="refreshDispatch">刷新进度</el-button>
      </template>
    </el-drawer>

    <TaskDetailDrawer ref="taskDetailRef" />
    <AiChatDrawer ref="chatDrawerRef" />
  </div>
</template>

<script setup lang="ts">
import { computed, onActivated, onMounted, onUnmounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { ArrowLeft } from '@element-plus/icons-vue'
import {
  getBugs, getBugStats, getBugTasks, getBugHistory, syncBugHistory, getModules,
  getSyncHistoryStatus, syncAllBugHistories,
  createTask, assignTask, autoFixBug, reworkTask, ignoreBug, resolveBug as resolveBugApi,
  markLocalAiResolved as markLocalAiResolvedApi, runSync,
  batchFixBug, getBatchFix, cancelBatchFix, listBatchFix, reopenBug, getBug,
  createCodexDispatch, getCodexDispatch, getCodexTitleGroups, cancelCodexDispatch, executeCodexDispatch,
  getModuleAiConfig, saveModuleAiConfig
} from '../../../api'
import AdvancedFilter from '../../../components/AdvancedFilter.vue'
import FuzzySearch from '../../../components/FuzzySearch.vue'
import AiChatDrawer from '../../../components/AiChatDrawer.vue'
import RunningTasks from '../../../components/RunningTasks.vue'
import TaskDetailDrawer from '../../../components/TaskDetailDrawer.vue'
import { trackTask, useTaskProgress } from '../../../hooks/useTaskProgress'
import { formatDateTime } from '../../../utils'
import { isBugDone, isChatReadonly, isReworkable, roundLabel } from '../../../utils/task'
import { buildFilterParams } from '../../../config/listFilters'
import { useListDesign } from '../../../hooks/useListDesign'
import { userState } from '../../../store/user'
import type { AutoFixResult, BatchFailPolicy, BatchSortPolicy, BatchFixResult, BugHistory, BugItem, BugStats, CodexDispatchItem, CodexDispatchResult, FixTask, ProjectModule } from '../../../types'

const canManage = computed(() => ['admin', 'manager'].includes(userState.user?.role || ''))
const { settings, columns, filters, filterSettings, fuzzySettings } = useListDesign('bugs')
const fuzzyKeyword = ref('')

const modules = ref<ProjectModule[]>([])
const bugs = ref<BugItem[]>([])
const total = ref(0)
const stats = ref<BugStats>({ resolved: 0, unresolved: 0, confirmed: 0, unconfirmed: 0, total: 0 })
const loading = ref(false)
const syncing = ref(false)
const creating = ref(false)
const detailVisible = ref(false)
const createVisible = ref(false)
const imagePreview = ref(false)
const previewUrl = ref('')
const current = ref<BugItem | null>(null)
const bugTasks = ref<FixTask[]>([])
const bugHistories = ref<BugHistory[]>([])
const loadingHistory = ref(false)
const historyProgress = ref<{ running: boolean; total: number; done: number; rows: number; failed: number; lastError: string } | null>(null)
const pullingAllHistory = ref(false)
let historyProgressTimer: ReturnType<typeof setInterval> | null = null
const autoFixingId = ref<number | null>(null)
const taskDetailRef = ref<InstanceType<typeof TaskDetailDrawer> | null>(null)
const reworkVisible = ref(false)
const reworkTarget = ref<FixTask | null>(null)
const reworkingTaskId = ref<number | null>(null)
const reworkForm = reactive({ comment: '', acceptance: '' })
const chatDrawerRef = ref<InstanceType<typeof AiChatDrawer> | null>(null)
const instructionsVisible = ref(false)
const instructionsDraft = ref('')
const savingInstructions = ref(false)

async function openInstructions() {
  if (!currentModuleId.value) return
  instructionsVisible.value = true
  try {
    const res = await getModuleAiConfig(currentModuleId.value)
    instructionsDraft.value = res.data?.agentInstructions || ''
  } catch {
    instructionsDraft.value = ''
  }
}

async function saveInstructions() {
  if (!currentModuleId.value) return
  savingInstructions.value = true
  try {
    await saveModuleAiConfig(currentModuleId.value, { agentInstructions: instructionsDraft.value.trim() })
    ElMessage.success('项目说明书已保存，AI 执行时将严格遵守')
    instructionsVisible.value = false
  } catch (e: unknown) {
    const err = e as { response?: { data?: { message?: string } }; message?: string }
    ElMessage.error(err.response?.data?.message || err.message || '保存失败')
  } finally {
    savingInstructions.value = false
  }
}

// ---- 批量修复 ----
const selectedBugs = ref<BugItem[]>([])
const batchDialogVisible = ref(false)
const batchAcceptance = ref('')
const batchName = ref('')
const batchFailPolicy = ref<BatchFailPolicy>('CONTINUE')
const batchSortPolicy = ref<BatchSortPolicy>('PRIORITY')
const batchDoneCount = computed(() => selectedBugs.value.filter(b => isBugDone(b.fixStatus)).length)
/** 与后端 FixGate.priorityRank 保持一致，仅用于预览执行顺序 */
const PRIORITY_RANK: Record<string, number> = { 紧急: 0, 最高: 0, P0: 0, 高: 1, 1: 1, P1: 1, HIGH: 1, 中: 2, 2: 2, P2: 2, MEDIUM: 2, 低: 3, 3: 3, P3: 3, LOW: 3, 4: 4, 最低: 4, P4: 4 }
const priorityRank = (b: BugItem) => PRIORITY_RANK[(b.priority || '').trim().toUpperCase()] ?? 9
const batchPreview = computed(() => batchSortPolicy.value === 'PRIORITY'
  ? [...selectedBugs.value].sort((a, b) => priorityRank(a) - priorityRank(b)) : selectedBugs.value)
const batchStarting = ref(false)
const batchProgressVisible = ref(false)
const batchDetail = ref<BatchFixResult | null>(null)
const lastBatchId = ref<number | null>(null)
let batchPollTimer: ReturnType<typeof setInterval> | null = null
const batchRunning = computed(() => batchDetail.value?.batch.status === 'RUNNING')

// ---- Codex 按模块分批派单 ----
const dispatchDialogVisible = ref(false)
const dispatchStarting = ref(false)
const dispatchModuleIds = ref<number[]>([])
const dispatchTitleKeywords = ref<string[]>([])
const dispatchGroupByTitle = ref(false)
const dispatchTitleLevel = ref(0)
const titleGroups = ref<{ name: string; count: number }[]>([])
const dispatchAcceptance = ref('')
const dispatchName = ref('')
const dispatchAutoExecute = ref(false)
const dispatchProgressVisible = ref(false)
const dispatchDetail = ref<CodexDispatchResult | null>(null)
const lastDispatchId = ref<number | null>(null)
let dispatchPollTimer: ReturnType<typeof setInterval> | null = null
const dispatchRunning = computed(() => dispatchDetail.value?.plan.status === 'RUNNING')

function openChat(taskId: number | null, chatId?: string, readonly = false) {
  chatDrawerRef.value?.open(taskId, chatId, readonly)
}

function onSelectionChange(rows: BugItem[]) {
  selectedBugs.value = rows || []
}

function openBatchFix() {
  if (!selectedBugs.value.length || batchRunning.value) return
  // 保留勾选的行可能是刷新前的旧数据，用当前列表更新状态
  const fresh = new Map(bugs.value.map(b => [b.id, b]))
  selectedBugs.value = selectedBugs.value.map(b => fresh.get(b.id) || b)
  batchAcceptance.value = ''
  batchName.value = ''
  batchDialogVisible.value = true
}

async function submitBatchFix() {
  if (batchStarting.value || !selectedBugs.value.length) return
  batchStarting.value = true
  try {
    const bugIds = selectedBugs.value.map(b => b.id)
    const acceptance = batchAcceptance.value.split('\n').map(s => s.trim()).filter(Boolean)
    const res = await batchFixBug(bugIds, acceptance, batchName.value.trim(), batchFailPolicy.value, batchSortPolicy.value)
    lastBatchId.value = res.data?.batch?.id ?? null
    batchDialogVisible.value = false
    ElMessage.success(`已提交 ${bugIds.length} 条缺陷，后台开始串行修复`)
    if (lastBatchId.value) {
      await openBatchProgress(lastBatchId.value)
    }
    await load()
  } catch (e: unknown) {
    ElMessage.error(apiError(e))
  } finally {
    batchStarting.value = false
  }
}

async function refreshBatch() {
  if (!lastBatchId.value) return
  try {
    const res = await getBatchFix(lastBatchId.value)
    batchDetail.value = res.data
    if (res.data?.batch?.status !== 'RUNNING') {
      stopBatchPolling()
    }
  } catch (e: unknown) {
    ElMessage.error(apiError(e))
  }
}

async function openBatchProgress(batchId: number) {
  lastBatchId.value = batchId
  batchProgressVisible.value = true
  await refreshBatch()
  if (batchDetail.value?.batch?.status === 'RUNNING') {
    startBatchPolling()
  }
}

function startBatchPolling() {
  stopBatchPolling()
  batchPollTimer = setInterval(() => {
    void refreshBatch()
  }, 2000)
}

function stopBatchPolling() {
  if (batchPollTimer !== null) {
    clearInterval(batchPollTimer)
    batchPollTimer = null
  }
}

async function cancelBatch() {
  if (!lastBatchId.value) return
  try {
    await cancelBatchFix(lastBatchId.value)
    ElMessage.success('已发送取消请求，当前缺陷修复完成后停止')
    await refreshBatch()
    stopBatchPolling()
  } catch (e: unknown) {
    ElMessage.error(apiError(e))
  }
}

async function loadTitleGroups(level = dispatchTitleLevel.value) {
  try {
    const res = await getCodexTitleGroups(level)
    titleGroups.value = res.data || []
  } catch {
    titleGroups.value = []
  }
}

watch(dispatchTitleLevel, () => {
  if (dispatchDialogVisible.value) void loadTitleGroups()
})

function openDispatchDialog() {
  dispatchModuleIds.value = []
  dispatchTitleKeywords.value = []
  dispatchGroupByTitle.value = false
  dispatchTitleLevel.value = 0
  dispatchAcceptance.value = ''
  dispatchName.value = ''
  dispatchAutoExecute.value = false
  dispatchDialogVisible.value = true
  void loadTitleGroups(0)
}

async function submitDispatch() {
  if (dispatchStarting.value) return
  dispatchStarting.value = true
  try {
    const res = await createCodexDispatch({
      name: dispatchName.value.trim(),
      triggerType: 'MANUAL',
      moduleIds: dispatchModuleIds.value.length ? dispatchModuleIds.value : undefined,
      titleKeywords: dispatchTitleKeywords.value.join(','),
      groupByTitle: dispatchGroupByTitle.value || dispatchTitleKeywords.value.length > 0,
      titleLevel: dispatchTitleLevel.value,
      autoExecute: dispatchAutoExecute.value,
      acceptance: dispatchAcceptance.value.trim()
    })
    lastDispatchId.value = res.data?.plan?.id ?? null
    dispatchDialogVisible.value = false
    ElMessage.success(`Codex 已生成按标题/模块分批派单计划${dispatchAutoExecute.value ? '，Cursor 开始串行执行' : ''}`)
    if (lastDispatchId.value) {
      await openDispatchProgress(lastDispatchId.value)
    }
    await load()
  } catch (e: unknown) {
    ElMessage.error(apiError(e))
  } finally {
    dispatchStarting.value = false
  }
}

async function refreshDispatch() {
  if (!lastDispatchId.value) return
  try {
    const res = await getCodexDispatch(lastDispatchId.value)
    dispatchDetail.value = res.data
    if (res.data?.plan?.status !== 'RUNNING') {
      stopDispatchPolling()
    }
  } catch (e: unknown) {
    ElMessage.error(apiError(e))
  }
}

async function openDispatchProgress(planId: number) {
  lastDispatchId.value = planId
  dispatchProgressVisible.value = true
  await refreshDispatch()
  if (dispatchDetail.value?.plan?.status === 'RUNNING') {
    startDispatchPolling()
  }
}

function startDispatchPolling() {
  stopDispatchPolling()
  dispatchPollTimer = setInterval(() => {
    void refreshDispatch()
  }, 2000)
}

function stopDispatchPolling() {
  if (dispatchPollTimer !== null) {
    clearInterval(dispatchPollTimer)
    dispatchPollTimer = null
  }
}

async function cancelDispatch() {
  if (!lastDispatchId.value) return
  try {
    await cancelCodexDispatch(lastDispatchId.value)
    ElMessage.success('已发送取消请求，当前缺陷修复完成后停止')
    await refreshDispatch()
    stopDispatchPolling()
  } catch (e: unknown) {
    ElMessage.error(apiError(e))
  }
}

async function runPendingDispatch() {
  if (!lastDispatchId.value) return
  try {
    await executeCodexDispatch(lastDispatchId.value, dispatchAcceptance.value.trim())
    ElMessage.success('已启动待办分配，Cursor 开始串行修复')
    await refreshDispatch()
    startDispatchPolling()
  } catch (e: unknown) {
    ElMessage.error(apiError(e))
  }
}

function dispatchPercent(): number {
  const p = dispatchDetail.value?.plan
  if (!p || !p.total) return 0
  return Math.round((p.processed / p.total) * 100)
}

function dispatchHasPending(): boolean {
  return (dispatchDetail.value?.items || []).some(i => i.status === 'PENDING')
}

function dispatchStatusLabel(status: string): string {
  return ({ RUNNING: '执行中', COMPLETED: '已完成', CANCELLED: '已取消' } as Record<string, string>)[status] || status
}

function dispatchStatusTag(status: string): string {
  return ({ RUNNING: 'primary', COMPLETED: 'success', CANCELLED: 'info' } as Record<string, string>)[status] || 'info'
}

function dispatchGroups(): Array<{ batchNo: number; moduleName: string; titleGroup?: string | null; reason: string; items: CodexDispatchItem[] }> {
  const map = new Map<number, { batchNo: number; moduleName: string; titleGroup?: string | null; reason: string; items: CodexDispatchItem[] }>()
  for (const item of dispatchDetail.value?.items || []) {
    let group = map.get(item.batchNo)
    if (!group) {
      group = {
        batchNo: item.batchNo,
        moduleName: item.moduleName || `模块 #${item.moduleId}`,
        titleGroup: item.titleGroup,
        reason: item.reason || '',
        items: []
      }
      map.set(item.batchNo, group)
    }
    group.items.push(item)
  }
  return Array.from(map.values()).sort((a, b) => a.batchNo - b.batchNo)
}

function batchPercent(): number {
  const b = batchDetail.value?.batch
  if (!b || !b.total) return 0
  return Math.round((b.processed / b.total) * 100)
}

function batchStatusLabel(status: string): string {
  return ({ RUNNING: '执行中', COMPLETED: '已完成', CANCELLED: '已取消', INTERRUPTED: '已中断' } as Record<string, string>)[status] || status
}
function batchStatusTag(status: string): string {
  return ({ RUNNING: 'primary', COMPLETED: 'success', CANCELLED: 'info', INTERRUPTED: 'warning' } as Record<string, string>)[status] || 'info'
}
function itemStatusLabel(status: string): string {
  return ({
    PENDING: '等待中', RUNNING: '修复中', SUCCESS: '成功',
    FAILED: '失败', SKIPPED: '跳过', CANCELLED: '已取消'
  } as Record<string, string>)[status] || status
}
function itemStatusTag(status: string): string {
  return ({
    PENDING: 'info', RUNNING: 'primary', SUCCESS: 'success',
    FAILED: 'danger', SKIPPED: 'warning', CANCELLED: 'info'
  } as Record<string, string>)[status] || 'info'
}

const statuses = [
  { value: 'PENDING', label: '待处理' },
  { value: 'ASSIGNED', label: '已分派' },
  { value: 'FIXING', label: '修复中' },
  { value: 'RESOLVED', label: '已解决（本地）' },
  { value: 'LOCAL_FIXED', label: '本地已修复' },
  { value: 'REVIEWING', label: '本地已修复' },
  { value: 'AI_RESOLVED', label: '本地 AI 已解决' },
  { value: 'FIXED', label: '已修复（复核通过）' },
  { value: 'FAILED', label: '失败' },
  { value: 'IGNORED', label: '已忽略' }
]

const statusLabels: Record<string, string> = { ...Object.fromEntries(statuses.map(s => [s.value, s.label])), CANCELLED: '已取消', SUPERSEDED: '已替代', CREATED: '已创建' }
const filterValues = ref<Record<string, unknown>>({})

const route = useRoute()
const router = useRouter()

/** 当前项目由 URL 的 moduleId 决定。页面按完整地址缓存，切换页签时沿用创建时的项目 */
const ownModuleId = route.query.moduleId ? Number(route.query.moduleId) : ''
const currentModuleId = computed<number | ''>(() => ownModuleId)
const ownResolveStatus = ['SOLVED', 'UNSOLVED'].includes(String(route.query.resolveStatus)) ? String(route.query.resolveStatus) : ''
const currentModule = computed(() => modules.value.find(m => m.id === currentModuleId.value))

function backToProjects() {
  void router.push({ path: '/projects' })
}

const query = reactive({
  pageNum: 1,
  pageSize: settings.value.pageSize
})
const taskForm = reactive({ acceptance: '' })

function statusLabel(s: string) {
  return statusLabels[s] || s
}

/** 禅道原始英文状态 -> 中文名（后端已带 sourceStatusName，此处仅作兜底） */
function sourceStatusLabel(s?: string) {
  if (!s) return ''
  const map: Record<string, string> = {
    active: '激活', confirmed: '已确认', resolved: '已解决', closed: '已关闭',
    delay: '过期Bug', reopened: '重新打开'
  }
  return map[s] || s
}

function sourceStatusType(s?: string): 'info' | 'primary' | 'success' | 'warning' | 'danger' {
  switch (s) {
    case 'closed': return 'success'
    case 'resolved': return 'primary'
    case 'confirmed': return 'warning'
    case 'delay': return 'danger'
    case 'reopened': return 'danger'
    default: return 'info'
  }
}

function statusType(s: string): 'info' | 'primary' | 'success' | 'warning' | 'danger' {
  const map: Record<string, 'info' | 'primary' | 'success' | 'warning' | 'danger'> = {
    PENDING: 'info', ASSIGNED: 'warning', CREATED: 'info', FIXING: 'primary',
    RESOLVED: 'primary', LOCAL_FIXED: 'success', REVIEWING: 'success', AI_RESOLVED: 'success',
    FIXED: 'success', FAILED: 'danger', IGNORED: 'info'
  }
  return map[s] || 'info'
}

function severityType(s?: string): 'info' | 'primary' | 'warning' | 'danger' {
  const map: Record<string, 'info' | 'primary' | 'warning' | 'danger'> = {
    致命: 'danger', 严重: 'warning', 一般: 'primary', 轻微: 'info'
  }
  return s ? map[s] || 'info' : 'info'
}

async function load() {
  loading.value = true
  try {
    const params = { ...buildFilterParams(filterValues.value), keyword: fuzzyKeyword.value, ...query }
    const [listRes, statsRes] = await Promise.all([getBugs(params), getBugStats(params)])
    bugs.value = listRes.data.records || []
    total.value = listRes.data.total || 0
    stats.value = statsRes.data || { resolved: 0, unresolved: 0, confirmed: 0, unconfirmed: 0, total: 0 }
  } finally {
    loading.value = false
  }
}

/** 后台刷新列表和已打开的详情，不显示加载遮罩 */
async function refreshQuietly() {
  try {
    const params = { ...buildFilterParams(filterValues.value), keyword: fuzzyKeyword.value, ...query }
    const [listRes, statsRes] = await Promise.all([getBugs(params), getBugStats(params)])
    bugs.value = listRes.data.records || []
    total.value = listRes.data.total || 0
    if (statsRes.data) stats.value = statsRes.data
    if (detailVisible.value && current.value) {
      const id = current.value.id
      const [bugRes, tasksRes] = await Promise.all([getBug(id), getBugTasks(id)])
      if (current.value?.id === id) {
        if (bugRes.data) current.value = { ...current.value, fixStatus: bugRes.data.fixStatus }
        bugTasks.value = tasksRes.data || []
      }
    }
  } catch {
    // 后台刷新失败时保留当前列表
  }
}

const { live: liveTasks, now } = useTaskProgress(refreshQuietly)
const liveBugIds = computed(() => new Set(liveTasks.value.map(p => p.bugId)))
let activated = false
onActivated(() => {
  if (activated) void refreshQuietly()
  activated = true
})

async function reopen(bug: BugItem) {
  try {
    await ElMessageBox.confirm('重新打开后，该缺陷恢复为待处理，可以再次发起修复。此操作只修改本地状态，不会同步到禅道。', '重新打开缺陷', { type: 'warning', confirmButtonText: '重新打开', cancelButtonText: '取消' })
  } catch {
    return
  }
  await reopenBug(bug.id)
  ElMessage.success('缺陷已重新打开')
  await refreshQuietly()
}

/** 统计卡点击：按禅道双维度的某一维度筛选，再次点击取消 */
function filterByStatus(field: 'resolveStatus' | 'confirmStatus', value: string) {
  filterValues.value = {
    ...filterValues.value,
    [field]: filterValues.value[field] === value ? '' : value
  }
  reload()
}

async function resolveBug(bug: BugItem) {
  await resolveBugApi(bug.id)
  ElMessage.success('已标记为已解决（仅本地，不同步禅道）')
  await load()
}

async function markLocalAiResolved(bug: BugItem) {
  await markLocalAiResolvedApi(bug.id)
  ElMessage.success('已标记为「本地 AI 已解决」（仅本地，不同步禅道）')
  await load()
}

function reload() {
  query.pageNum = 1
  load()
}

function onFuzzySearch(keyword: string) {
  fuzzyKeyword.value = keyword
  reload()
}

async function sync() {
  syncing.value = true
  try {
    const res = await runSync()
    const d = res.data
    const skipTip = d?.skippedProjects ? `，跳过 ${d.skippedProjects} 个未配置项目` : ''
    const sharedTip = d?.sharedImagesTotal !== undefined
      ? `，共享截图 +${d.sharedImages ?? 0} / 共 ${d.sharedImagesTotal} 张` : ''
    const historyTip = d?.historyQueued ? `，后台补拉历史 ${d.historyQueued} 条缺陷` : ''
    const countTip = `新增 ${d?.inserted ?? 0}，更新 ${d?.updated ?? 0}${skipTip}${sharedTip}${historyTip}`
    if (d?.error) {
      ElMessage.warning(`部分项目同步失败：${d.error}（${countTip}）`)
    } else {
      ElMessage.success(`同步完成：${countTip}`)
    }
    if (d?.historyQueued) startHistoryProgressPoll()
    await load()
  } finally {
    syncing.value = false
  }
}

async function openDetail(bug: BugItem) {
  current.value = bug
  detailVisible.value = true
  const res = await getBugTasks(bug.id)
  bugTasks.value = res.data || []
  await loadBugHistory(bug.id, false)
}

/** 读取禅道操作历史缓存；force=true 时先向禅道补拉最新记录 */
async function loadBugHistory(id: number, force = false) {
  loadingHistory.value = true
  try {
    let list = (await getBugHistory(id)).data || []
    if (force) {
      list = (await syncBugHistory(id)).data || []
    }
    bugHistories.value = list
    if (force) ElMessage.success('已从禅道刷新历史记录')
  } catch {
    bugHistories.value = []
  } finally {
    loadingHistory.value = false
  }
}

function stopHistoryProgressPoll() {
  if (historyProgressTimer !== null) {
    clearInterval(historyProgressTimer)
    historyProgressTimer = null
  }
}

/** 轮询后台历史补拉进度，完成后刷新当前缺陷的历史记录 */
function startHistoryProgressPoll() {
  stopHistoryProgressPoll()
  let refreshed = false
  const tick = async () => {
    try {
      const status = (await getSyncHistoryStatus()).data
      if (!status) return
      historyProgress.value = status
      if (!status.running) {
        stopHistoryProgressPoll()
        if (!refreshed && status.rows > 0) {
          refreshed = true
          if (current.value && detailVisible.value) {
            await loadBugHistory(current.value.id, false)
          }
        }
      }
    } catch {
      stopHistoryProgressPoll()
    }
  }
  void tick()
  historyProgressTimer = setInterval(tick, 3000)
}

/** 手动补拉全部本地缺陷的禅道操作历史（时间、备注、截图） */
async function pullAllHistories() {
  pullingAllHistory.value = true
  try {
    historyProgress.value = (await syncAllBugHistories()).data || null
    ElMessage.success('已启动禅道历史补拉，完成后将自动显示')
    startHistoryProgressPoll()
  } catch {
    ElMessage.error('启动历史补拉失败')
  } finally {
    pullingAllHistory.value = false
  }
}

/** 点击复现步骤或历史备注里的截图时放大预览 */
function onStepsClick(e: MouseEvent) {
  const target = e.target as HTMLElement
  if (target.tagName === 'IMG') {
    previewUrl.value = (target as HTMLImageElement).src
    imagePreview.value = true
  }
}

function openCreateTask(bug: BugItem) {
  current.value = bug
  taskForm.acceptance = ''
  createVisible.value = true
}

function goRepoConfig() {
  createVisible.value = false
  void router.push({ path: '/settings', query: { moduleId: currentModuleId.value } })
}

async function submitTask() {
  if (!current.value) return
  creating.value = true
  try {
    const res = await createTask({
      bugId: current.value.id,
      idempotencyKey: `web-${current.value.id}-${Date.now()}`,
      acceptance: taskForm.acceptance.split('\n').map(s => s.trim()).filter(Boolean)
    })
    await assignTask(res.data.id, 'bugflow-web')
    ElMessage.success('任务已创建并指派：#' + res.data.id)
    createVisible.value = false
    await load()
  } finally {
    creating.value = false
  }
}

function apiError(e: unknown): string {
  const err = e as { response?: { data?: { message?: string } }; message?: string }
  return err.response?.data?.message || err.message || '请求失败'
}

async function afterSubmit(data: AutoFixResult) {
  if (data?.async) {
    ElMessage.success(data.message || '已提交后台执行')
    await trackTask(data.task.id)
  } else if (data?.execSucceeded || data?.testPassed) {
    ElMessage.success(data.message)
  } else {
    ElMessage.warning(data?.message || '修复已执行，需人工复核')
  }
  await refreshQuietly()
}

async function autoFix(bug: BugItem) {
  if (autoFixingId.value !== null) return
  autoFixingId.value = bug.id
  try {
    const res = await autoFixBug(bug.id)
    await afterSubmit(res.data)
    // 后端仍按同步方式执行时，沿用原来的行为：完成后打开 AI 对话
    if (!res.data?.async && res.data?.task?.id) openChat(res.data.task.id, res.data.chatId)
  } catch (e: unknown) {
    ElMessage.error(apiError(e))
  } finally {
    autoFixingId.value = null
  }
}

function openRework(task: FixTask) {
  if (reworkingTaskId.value !== null) return
  reworkTarget.value = task
  reworkForm.comment = ''
  reworkForm.acceptance = ''
  reworkVisible.value = true
}

async function submitRework() {
  if (!reworkTarget.value || reworkingTaskId.value !== null) return
  reworkingTaskId.value = reworkTarget.value.id
  try {
    const res = await reworkTask(reworkTarget.value.id, {
      comment: reworkForm.comment.trim() || '上一轮修复未通过，请沿用同一 AI 会话继续修正',
      acceptance: reworkForm.acceptance.split('\n').map(s => s.trim()).filter(Boolean)
    })
    reworkVisible.value = false
    await afterSubmit(res.data)
  } catch (e: unknown) {
    ElMessage.error(apiError(e))
  } finally {
    reworkingTaskId.value = null
  }
}

async function ignore(bug: BugItem) {
  await ignoreBug(bug.id)
  ElMessage.success('已标记为忽略')
  await load()
}

watch(
  () => settings.value.pageSize,
  size => {
    if (query.pageSize !== size) {
      query.pageSize = size
      reload()
    }
  }
)

onMounted(async () => {
  const res = await getModules()
  modules.value = res.data || []
  // 以 URL 上的 moduleId 作为初始筛选条件（从项目入口页点击进入）
  if (ownModuleId) {
    filterValues.value = { ...filterValues.value, moduleId: ownModuleId }
  }
  if (ownResolveStatus) {
    filterValues.value = { ...filterValues.value, resolveStatus: ownResolveStatus }
  }
  void restoreLastBatch()
  await load()
})

/** 刷新页面后仍可查看最近一次批次；一天内仍在执行的批次继续跟踪 */
async function restoreLastBatch() {
  try {
    const latest = (await listBatchFix()).data?.[0]
    if (!latest || lastBatchId.value) return
    lastBatchId.value = latest.id
    const created = new Date(formatDateTime(latest.createdAt).replace(' ', 'T')).getTime()
    if (latest.status === 'RUNNING' && Date.now() - created < 24 * 3600 * 1000) {
      await refreshBatch()
      if (batchRunning.value && !unmounted) startBatchPolling()
    }
  } catch {
    // 不影响缺陷列表
  }
}

let unmounted = false
onUnmounted(() => {
  unmounted = true
  stopBatchPolling()
  stopDispatchPolling()
  stopHistoryProgressPoll()
})
</script>

<style scoped>
/* ---- Codex 按模块分批派单 ---- */
.dispatch-group {
  border: 1px solid color-mix(in srgb, var(--bf-primary) 18%, var(--bf-border, #e2e8f0));
  border-radius: var(--bf-radius, 8px);
  overflow: hidden;
}
.dispatch-group-head {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 8px 12px;
  background: color-mix(in srgb, var(--bf-primary) 8%, transparent);
  border-bottom: 1px solid color-mix(in srgb, var(--bf-primary) 14%, var(--bf-border, #e2e8f0));
}
.dispatch-group-module {
  font-size: 13px;
  font-weight: 600;
  color: var(--bf-text, #0f172a);
}
.dispatch-group-reason {
  font-size: 12px;
  color: var(--bf-muted, #64748b);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.dispatch-group .batch-item {
  border-radius: 0;
  border-bottom: 1px solid var(--bf-border, #e2e8f0);
  margin: 0;
}
.dispatch-group .batch-item:last-child {
  border-bottom: none;
}

/* ---- 批量修复 ---- */
.toolbar-tip {
  font-size: 12px;
  color: var(--bf-muted, #94a3b8);
}
.batch-selected {
  margin-top: 14px;
  border: 1px solid var(--bf-border, #e2e8f0);
  border-radius: var(--bf-radius, 8px);
  overflow: hidden;
}
.batch-selected-title {
  padding: 8px 12px;
  font-size: 12px;
  font-weight: 600;
  color: var(--bf-text, #0f172a);
  background: color-mix(in srgb, var(--bf-primary) 8%, transparent);
}
.batch-selected-list {
  max-height: 220px;
  overflow-y: auto;
  padding: 6px 12px;
}
.batch-selected-item {
  display: flex;
  align-items: baseline;
  gap: 8px;
  padding: 4px 0;
  font-size: 13px;
}
.batch-bug-id {
  flex: 0 0 auto;
  font-weight: 600;
  color: var(--bf-primary, #0b7285);
}
.batch-bug-title {
  color: var(--bf-text, #0f172a);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.batch-progress-header {
  display: flex;
  align-items: center;
  gap: 8px;
}
.batch-progress-title {
  font-size: 16px;
  font-weight: 600;
  color: var(--bf-text, #0f172a);
}
.batch-progress-body {
  display: flex;
  flex-direction: column;
  gap: 12px;
}
.batch-stat-row {
  display: flex;
  gap: 16px;
  flex-wrap: wrap;
  font-size: 12px;
  color: var(--bf-muted, #64748b);
}
.batch-stat.ok { color: var(--el-color-success, #16a34a); }
.batch-stat.bad { color: var(--el-color-danger, #dc2626); }
.batch-stat.skip { color: var(--el-color-warning, #d97706); }
.batch-items {
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.batch-item {
  padding: 10px 12px;
  border-radius: var(--bf-radius, 8px);
  border: 1px solid var(--bf-border, #e2e8f0);
  background: var(--bf-card-bg, transparent);
}
.batch-item.running {
  border-color: var(--el-color-primary, #0b7285);
  box-shadow: 0 0 0 1px color-mix(in srgb, var(--el-color-primary) 30%, transparent);
}
.batch-item-head {
  display: flex;
  align-items: center;
  gap: 8px;
}
.batch-item-bug {
  font-size: 13px;
  font-weight: 500;
  color: var(--bf-text, #0f172a);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.batch-item-msg {
  margin-top: 6px;
  font-size: 12px;
  line-height: 1.6;
  color: var(--bf-muted, #64748b);
  white-space: pre-wrap;
  word-break: break-word;
}
.batch-item-files {
  margin-top: 4px;
  font-size: 11px;
  color: var(--bf-muted, #94a3b8);
  word-break: break-all;
}
.batch-item-actions {
  margin-top: 4px;
}
.batch-empty {
  margin-top: 40px;
}
.stats-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(120px, 1fr)) auto;
  gap: 12px;
  align-items: stretch;
  margin-bottom: 14px;
}
.stat-card {
  position: relative;
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 5px;
  padding: 13px 16px 13px 30px;
  text-align: left;
  cursor: pointer;
  overflow: hidden;
  background:
    linear-gradient(135deg,
      color-mix(in srgb, var(--bf-primary) 9%, var(--bf-card-bg, #fff)),
      var(--bf-card-bg, #fff) 62%);
  border: 1px solid color-mix(in srgb, var(--bf-primary) 12%, var(--bf-border, #e2e8f0));
  border-radius: var(--bf-radius, 8px);
  box-shadow: inset 0 1px 0 color-mix(in srgb, #fff 45%, transparent);
  transition: transform 0.18s cubic-bezier(0.23, 1, 0.32, 1), border-color 0.18s ease, box-shadow 0.18s ease;
}
/* 顶部流光条：主题色渐变，悬浮时加亮 */
.stat-card::before {
  content: '';
  position: absolute;
  left: 0;
  right: 0;
  top: 0;
  height: 2px;
  background: linear-gradient(90deg,
    var(--bf-vib-hi, color-mix(in srgb, var(--bf-primary) 70%, #67e8f9)),
    var(--bf-primary),
    color-mix(in srgb, var(--bf-primary) 55%, transparent));
  opacity: 0.55;
  transition: opacity 0.18s ease;
}
.stat-card:hover,
.stat-card.active {
  transform: translateY(-2px);
  border-color: color-mix(in srgb, var(--bf-primary) 55%, var(--bf-border));
  box-shadow:
    0 10px 24px color-mix(in srgb, var(--bf-primary) 20%, transparent),
    inset 0 1px 0 color-mix(in srgb, #fff 60%, transparent);
}
.stat-card:hover::before,
.stat-card.active::before { opacity: 1; }
.stat-dot {
  position: absolute;
  left: 13px;
  top: 18px;
  width: 9px;
  height: 9px;
  border-radius: 50%;
  box-shadow: 0 0 0 4px color-mix(in srgb, currentColor 18%, transparent);
}
.stat-dot.done { background: #18a058; color: #18a058; }
.stat-dot.confirm { background: #e6a23c; color: #e6a23c; }
.stat-dot.resolved { background: var(--el-color-primary); color: var(--el-color-primary); }
.stat-dot.open { background: #dc2626; color: #dc2626; }
.stat-value {
  font-size: 24px;
  font-weight: 800;
  line-height: 1.15;
  letter-spacing: -0.02em;
  background: linear-gradient(135deg, var(--bf-primary), color-mix(in srgb, var(--bf-primary) 60%, #0f172a));
  -webkit-background-clip: text;
  background-clip: text;
  -webkit-text-fill-color: transparent;
  color: var(--bf-primary);
}
html.dark .stat-value {
  background: linear-gradient(135deg, color-mix(in srgb, var(--el-color-primary) 75%, #fff), var(--el-color-primary));
  -webkit-background-clip: text;
  background-clip: text;
}
.stat-name {
  font-size: 12px;
  font-weight: 500;
  letter-spacing: 0.03em;
  color: var(--bf-muted, #64748b);
}
.stat-total {
  background: linear-gradient(135deg,
    color-mix(in srgb, var(--bf-primary) 12%, var(--bf-card-bg, #fff)),
    color-mix(in srgb, var(--bf-primary) 4%, var(--bf-card-bg, #fff)));
  border: 1px solid color-mix(in srgb, var(--bf-primary) 18%, var(--bf-border));
  border-radius: var(--bf-radius, 8px);
}
.stat-total {
  display: flex;
  flex-direction: column;
  justify-content: center;
  align-items: flex-end;
  padding: 0 16px;
  min-width: 110px;
}
.stat-total-label {
  font-size: 12px;
  color: var(--bf-muted, #64748b);
}
.stat-total-value {
  font-size: 20px;
  font-weight: 600;
  color: var(--bf-text, #0f172a);
}
@media (max-width: 1100px) {
  .stats-grid { grid-template-columns: repeat(2, minmax(120px, 1fr)); }
  .stat-total { align-items: flex-start; padding: 8px 0; }
}
.project-bar {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 10px 14px;
  margin-bottom: 14px;
  background: var(--bf-primary-soft, rgba(11, 114, 133, 0.06));
  border: 1px solid var(--bf-border);
  border-radius: var(--bf-radius);
}
.project-bar-label {
  font-size: 13px;
  font-weight: 600;
  color: var(--bf-text);
  white-space: nowrap;
}
.project-bar-name {
  font-size: 15px;
  font-weight: 600;
  color: var(--el-color-primary);
}
.project-bar-tip {
  font-size: 12px;
  color: #94a3b8;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
@media (max-width: 900px) {
  .project-bar-tip { display: none; }
}
.steps {
  white-space: pre-wrap;
  background: var(--bf-card-bg);
  border: 1px solid var(--bf-border);
  color: var(--bf-text);
  border-radius: 6px;
  padding: 12px;
  line-height: 1.7;
}
.steps-html {
  background: var(--bf-card-bg);
  border: 1px solid var(--bf-border);
  color: var(--bf-text);
  border-radius: 6px;
  padding: 12px;
  line-height: 1.7;
  font-size: 13px;
  word-break: break-word;
}
.steps-html :deep(img) {
  max-width: 100%;
  height: auto;
  border-radius: 4px;
  margin: 8px 0;
  cursor: zoom-in;
  border: 1px solid var(--bf-border);
  background: var(--bf-card-bg);
}
.steps-html :deep(strong), .steps-html :deep(b) { font-weight: 700; }
.steps-html :deep(p) { margin: 3px 0; }
.steps-html :deep(ul), .steps-html :deep(ol) { padding-left: 20px; margin: 4px 0; }
.history-head { display: flex; align-items: center; justify-content: space-between; margin-top: 18px; }
.history-head h4 { margin: 0; }
.history-actions { display: flex; align-items: center; gap: 10px; }
.history-progress { margin: 6px 0 2px; font-size: 12px; color: var(--bf-primary); }
.bug-history-timeline { padding-left: 4px; }
.history-item { font-size: 13px; line-height: 1.6; }
.history-actor { font-weight: 600; margin-right: 8px; }
.history-rich { margin-top: 4px; word-break: break-word; color: var(--bf-text); }
.history-rich :deep(p) { margin: 2px 0; }
.history-rich :deep(strong), .history-rich :deep(b) { font-weight: 700; }
.history-rich :deep(img) { max-width: 100%; height: auto; border-radius: 4px; border: 1px solid var(--bf-border); cursor: zoom-in; }
.history-comment { color: var(--bf-text); }
.muted { color: var(--bf-muted); font-size: 12px; }
.status-tags { display: flex; gap: 4px; flex-wrap: wrap; }
.drawer-actions { display: flex; gap: 8px; margin: 14px 0; }
/* 操作列：按钮紧凑单行，避免「一键修复」等被拆行；两列对齐更省宽 */
.col-actions :deep(.cell) {
  white-space: nowrap;
}
.col-actions :deep(.el-button.is-link) {
  padding: 0 4px;
  margin: 0;
  height: auto;
  white-space: nowrap;
}
.col-actions :deep(.el-button.is-link + .el-button.is-link) {
  margin-left: 2px;
}
@media (prefers-reduced-motion: reduce) {
  .stat-card { transition: none !important; }
  .stat-card:hover,
  .stat-card.active { transform: none; }
}
h4 { margin: 18px 0 8px; }
</style>
