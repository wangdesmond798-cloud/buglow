---
name: element-plus-theming
description: >-
  Customize Element Plus / BugFlow themes with CSS variables, auto-save, org default,
  look presets, login branding, and customer self-service UI. Use when changing primary
  colors, dark mode, sidebar, login branding, appearance merge, or theme persistence.
---

# Element Plus / BugFlow Theming

Prefer **runtime CSS variables** for customer-adjustable styles. Tokens live in `cmbp-ui-admin-vue3-dev/src/store/theme.ts`.

## When to Invoke

- Change primary / dark mode / sidebar / radius / font / content width
- Theme look presets（默认 / 紧凑 / 高对比）
- Auto-save or org-default theme behavior
- Login branding（title / tagline / mark / logoUrl）
- Appearance page（界面 + 列表合并）
- Contrast warnings for custom primary colors

## BugFlow Token Map

| Token | CSS / behavior | Notes |
|-------|----------------|-------|
| `mode` | `html.dark` | light / dark / auto |
| `primary` / `primaryCustom` | `--bf-primary`, `--el-color-primary` + light-1..9 / dark-2 | Custom HEX when `primary=custom` |
| `sidebar` | `data-sidebar` | dark / light; submenu text must use `--bf-sidebar-text` |
| `sidebarWidth` | `--bf-sidebar-width`, Layout `el-aside` width | 180-280px |
| `radius` | `--bf-radius`, `--el-border-radius-*` | |
| `fontScale` | `--bf-font-scale` | 90/100/110/120 |
| `contentWidth` | `--bf-content-max` | fluid / wide / compact |
| `size` | `el-config-provider` | large / default / small |
| `branding` | login + sidebar brand | title / tagline / mark / logoUrl |

## Look Presets

`THEME_LOOK_PRESETS` + `applyThemeLookPreset(key)`：`default` / `compact` / `contrast`。不覆盖 `branding` 与列显隐配置。

## Persistence Rules

1. `updateTheme()` applies CSS + localStorage + debounce 1.5s then `PUT /api/auth/theme`
2. Personal theme on `sys_user.theme`
3. Org default on `sys_config.config_key=org_default_theme` via `GET/PUT /api/auth/theme/default`
4. Load order: built-in default → org default → personal (local cache for instant paint)
5. `GET /api/auth/theme/default` is anonymous (login page); PUT requires admin
6. New DB: `sql/patch_sys_config.sql`；菜单合并：`sql/patch_appearance_menu.sql`

## UI Entry Points

- Header: moon/sun toggle、brush → `ThemeQuickDrawer`（含一键预设）
- `/system/theme`：**外观与列表**（tabs：界面外观 / 列表设计；管理员可「设为组织默认」）
- `/system/list-design` → redirect `?tab=list`
- Shared form: `ThemeForm.vue`（`showBranding` 控制登录品牌编辑）

## Login / Sidebar Branding

`themeState.branding` drives `LoginView` left narrative and `Layout` brand mark/title. Admin 在外观页改品牌后点「设为组织默认」即可对登录页生效。

## Sidebar Contrast Fix

Dark sidebar nested EP menu items must not use default dark text. Override `--el-menu-text-color` and force submenu item color to `--bf-sidebar-text`.

## Do / Don't

Do: extend ThemeForm once; generate full EP palette; keep auto-save; normalize legacy JSON; keep list-design redirect.

Don't: SCSS rebuild for pickers; ConfigProvider for primary; dark-sidebar submenu on EP default dark text; forget SQL patches.
