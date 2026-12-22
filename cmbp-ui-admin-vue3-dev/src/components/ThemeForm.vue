<template>
  <div class="theme-form" :class="{ compact }">
    <section class="option-block">
      <h3>一键预设</h3>
      <div class="preset-list">
        <button
          v-for="preset in THEME_LOOK_PRESETS"
          :key="preset.key"
          type="button"
          class="preset-card"
          @click="onLookPreset(preset.key)"
        >
          <strong>{{ preset.label }}</strong>
          <span v-if="!compact">{{ preset.desc }}</span>
        </button>
      </div>
    </section>

    <section class="option-block">
      <h3>主题模式</h3>
      <el-radio-group :model-value="themeState.mode" :size="controlSize" @update:model-value="onMode">
        <el-radio-button value="light">浅色</el-radio-button>
        <el-radio-button value="dark">深色</el-radio-button>
        <el-radio-button value="auto">{{ compact ? '跟随' : '跟随系统' }}</el-radio-button>
      </el-radio-group>
    </section>

    <section class="option-block">
      <h3>主色调</h3>
      <div class="color-list">
        <button
          v-for="preset in PRIMARY_PRESETS"
          :key="preset.key"
          type="button"
          :class="[compact ? 'color-dot' : 'color-swatch', { active: themeState.primary === preset.key }]"
          :style="{ backgroundColor: preset.color }"
          :title="preset.label"
          @click="onPreset(preset.key)"
        >
          <span v-if="!compact">{{ preset.label }}</span>
        </button>
        <div v-if="!compact" class="custom-color" :class="{ active: themeState.primary === 'custom' }">
          <el-color-picker
            :model-value="themeState.primaryCustom"
            color-format="hex"
            @update:model-value="onCustom"
          />
          <span>自定义</span>
        </div>
        <el-color-picker
          v-else
          :model-value="themeState.primaryCustom"
          color-format="hex"
          size="small"
          @update:model-value="onCustom"
        />
      </div>
      <el-alert
        v-if="contrastTip"
        class="contrast-tip"
        type="warning"
        :closable="false"
        show-icon
        :title="contrastTip"
      />
    </section>

    <section class="option-block">
      <h3>{{ compact ? '侧边栏' : '侧边栏样式' }}</h3>
      <el-radio-group :model-value="themeState.sidebar" :size="controlSize" @update:model-value="onSidebar">
        <el-radio-button value="dark">{{ compact ? '深色' : '深色侧边栏' }}</el-radio-button>
        <el-radio-button value="light">{{ compact ? '浅色' : '浅色侧边栏' }}</el-radio-button>
      </el-radio-group>
    </section>

    <section class="option-block">
      <h3>侧边栏宽度 <span class="hint">{{ themeState.sidebarWidth }}px</span></h3>
      <el-slider
        :model-value="themeState.sidebarWidth"
        :min="SIDEBAR_WIDTH_MIN"
        :max="SIDEBAR_WIDTH_MAX"
        :step="10"
        @update:model-value="onSidebarWidth"
      />
    </section>

    <section class="option-block">
      <h3>控件尺寸</h3>
      <el-radio-group :model-value="themeState.size" :size="controlSize" @update:model-value="onSize">
        <el-radio-button value="large">宽松</el-radio-button>
        <el-radio-button value="default">默认</el-radio-button>
        <el-radio-button value="small">紧凑</el-radio-button>
      </el-radio-group>
    </section>

    <section class="option-block">
      <h3>圆角 <span class="hint">{{ themeState.radius }}px</span></h3>
      <el-slider
        :model-value="themeState.radius"
        :min="0"
        :max="16"
        :step="1"
        :show-stops="!compact"
        @update:model-value="onRadius"
      />
    </section>

    <section class="option-block">
      <h3>页面字号</h3>
      <el-radio-group :model-value="themeState.fontScale" :size="controlSize" @update:model-value="onFontScale">
        <el-radio-button v-for="opt in FONT_SCALE_OPTIONS" :key="opt.value" :value="opt.value">
          {{ opt.label }}
        </el-radio-button>
      </el-radio-group>
    </section>

    <section class="option-block">
      <h3>内容区宽度</h3>
      <el-radio-group :model-value="themeState.contentWidth" :size="controlSize" @update:model-value="onContentWidth">
        <el-radio-button v-for="opt in CONTENT_WIDTH_OPTIONS" :key="opt.value" :value="opt.value">
          {{ opt.label }}
        </el-radio-button>
      </el-radio-group>
    </section>

    <section v-if="showBranding" class="option-block">
      <h3>登录品牌 <span class="hint">建议保存为组织默认后对全员生效</span></h3>
      <div class="brand-fields">
        <div class="field-row">
          <span>产品名</span>
          <el-input
            :model-value="themeState.branding.title"
            maxlength="40"
            show-word-limit
            placeholder="BugFlow"
            @update:model-value="onBranding('title', $event)"
          />
        </div>
        <div class="field-row">
          <span>角标文字</span>
          <el-input
            :model-value="themeState.branding.mark"
            maxlength="4"
            show-word-limit
            placeholder="BF"
            style="max-width: 120px"
            @update:model-value="onBranding('mark', $event)"
          />
        </div>
        <div class="field-row">
          <span>副标题</span>
          <el-input
            :model-value="themeState.branding.tagline"
            maxlength="80"
            show-word-limit
            placeholder="一句话说明产品"
            @update:model-value="onBranding('tagline', $event)"
          />
        </div>
        <div class="field-row">
          <span>Logo 地址</span>
          <el-input
            :model-value="themeState.branding.logoUrl"
            maxlength="500"
            clearable
            placeholder="可选，图片 URL；有值时优先显示"
            @update:model-value="onBranding('logoUrl', $event)"
          />
        </div>
      </div>
    </section>
  </div>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import {
  CONTENT_WIDTH_OPTIONS,
  FONT_SCALE_OPTIONS,
  PRIMARY_PRESETS,
  SIDEBAR_WIDTH_MAX,
  SIDEBAR_WIDTH_MIN,
  THEME_LOOK_PRESETS,
  applyThemeLookPreset,
  primaryContrastWarning,
  resolvePrimaryColor,
  setPrimaryCustom,
  setPrimaryPreset,
  themeState,
  updateBranding,
  updateTheme,
  type ContentWidth,
  type FontScale,
  type SidebarTheme,
  type ThemeMode,
  type UiSize
} from '../store/theme'

const props = withDefaults(defineProps<{
  compact?: boolean
  /** 是否展示登录品牌编辑（完整页 / 组织默认页） */
  showBranding?: boolean
}>(), {
  compact: false,
  showBranding: false
})

const controlSize = computed(() => (props.compact ? 'small' : 'default'))
const contrastTip = computed(() => primaryContrastWarning(resolvePrimaryColor()))

function onLookPreset(key: string) {
  applyThemeLookPreset(key)
}
function onMode(value: ThemeMode) {
  updateTheme({ mode: value })
}
function onPreset(key: string) {
  setPrimaryPreset(key)
}
function onCustom(value: string | null) {
  if (!value) return
  setPrimaryCustom(value)
}
function onSidebar(value: SidebarTheme) {
  updateTheme({ sidebar: value })
}
function onSidebarWidth(value: number) {
  updateTheme({ sidebarWidth: value })
}
function onSize(value: UiSize) {
  updateTheme({ size: value })
}
function onRadius(value: number) {
  updateTheme({ radius: value })
}
function onFontScale(value: FontScale) {
  updateTheme({ fontScale: value })
}
function onContentWidth(value: ContentWidth) {
  updateTheme({ contentWidth: value })
}
function onBranding(key: 'title' | 'tagline' | 'mark' | 'logoUrl', value: string) {
  updateBranding({ [key]: value })
}
</script>

<style scoped>
.option-block {
  margin-bottom: 20px;
}
.option-block h3 {
  margin: 0 0 10px;
  font-size: 14px;
  color: var(--bf-text);
}
.theme-form.compact .option-block h3 {
  font-size: 13px;
}
.hint {
  font-weight: 400;
  color: #94a3b8;
  font-size: 12px;
}
.color-list {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  align-items: flex-start;
}
.color-swatch {
  width: 62px;
  height: 46px;
  border: 2px solid transparent;
  border-radius: var(--bf-radius);
  cursor: pointer;
  color: #fff;
  font-size: 11px;
  display: flex;
  align-items: flex-end;
  justify-content: center;
  padding-bottom: 4px;
  transition: transform 0.15s ease;
}
.color-swatch:hover {
  transform: translateY(-2px);
}
.color-swatch.active {
  border-color: var(--bf-text);
  box-shadow: 0 0 0 2px var(--bf-card-bg) inset;
}
.color-dot {
  width: 28px;
  height: 28px;
  border-radius: 50%;
  border: 2px solid transparent;
  cursor: pointer;
  padding: 0;
}
.color-dot.active {
  border-color: var(--bf-text);
  box-shadow: 0 0 0 2px var(--bf-card-bg) inset;
}
.custom-color {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 4px;
  padding: 4px 6px;
  border: 2px solid transparent;
  border-radius: var(--bf-radius);
  font-size: 11px;
  color: var(--bf-text);
}
.custom-color.active {
  border-color: var(--bf-primary);
}
.contrast-tip {
  margin-top: 10px;
}
.preset-list {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 8px;
}
.preset-card {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 2px;
  padding: 10px 12px;
  border: 1px solid var(--bf-border);
  border-radius: var(--bf-radius);
  background: color-mix(in srgb, var(--bf-card-bg) 92%, var(--bf-page-bg));
  color: var(--bf-text);
  cursor: pointer;
  text-align: left;
  transition: border-color 0.15s ease, background 0.15s ease;
}
.preset-card:hover {
  border-color: var(--bf-primary);
  background: var(--bf-primary-soft, rgba(11, 114, 133, 0.08));
}
.preset-card strong {
  font-size: 13px;
}
.preset-card span {
  font-size: 11px;
  color: var(--bf-muted, #94a3b8);
}
.theme-form.compact .preset-list {
  grid-template-columns: repeat(3, minmax(0, 1fr));
}
.theme-form.compact .preset-card {
  padding: 8px;
  align-items: center;
}
.brand-fields {
  display: grid;
  gap: 10px;
}
.field-row {
  display: flex;
  align-items: center;
  gap: 10px;
}
.field-row > span {
  flex: none;
  width: 72px;
  font-size: 13px;
  color: var(--bf-muted, #64748b);
}
.field-row .el-input {
  flex: 1;
}
</style>
