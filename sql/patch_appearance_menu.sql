-- 外观与列表合并（隐藏旧列表设计菜单；去掉组织默认独立页）
-- 可重复执行
-- 注意：本库菜单权限字段名为 `code`（不是 perms）

-- 原「界面设计」更名为「外观与列表」
UPDATE `sys_menu`
SET `name` = '外观与列表',
    `path` = '/system/theme',
    `code` = 'system:theme:list',
    `icon` = 'Brush',
    `sort` = 5,
    `visible` = 1,
    `enabled` = 1
WHERE `id` = 11;

-- 隐藏旧「列表设计」菜单（路由仍 redirect 到 /system/theme?tab=list）
UPDATE `sys_menu`
SET `visible` = 0,
    `enabled` = 0,
    `name` = '列表设计（已合并）'
WHERE `id` = 12;

-- 若曾插入「组织默认主题」独立菜单，隐藏它（功能保留在「外观与列表」的「设为组织默认」按钮）
UPDATE `sys_menu`
SET `visible` = 0,
    `enabled` = 0,
    `name` = '组织默认主题（已合并）'
WHERE `id` = 16
   OR `path` = '/system/org-theme';
