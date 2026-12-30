# Storybook 与 Cursor MCP

```powershell
npm run storybook
```

Storybook 页面：<http://127.0.0.1:6006/>。
Codex 和 Cursor 全局 MCP `storybook-bugflow` 均连接 <http://127.0.0.1:6006/mcp>，CLI 使用相同连接。
项目 `AGENTS.md` 和 Cursor 规则要求修改 UI 前查询组件文档，编写 Story 前读取说明，修改后获取预览。
MCP 随 Storybook 开发服务运行，关闭服务后连接会断开；下次使用前重新运行上述命令。

使用兼容现有 TypeScript 5.6、Vite 6 的 Storybook 10.6.5。通过
`@storybook/vue3-vite`、`@storybook/addon-mcp` 和组件 manifest 提供组件文档及开发工具。
已有 `FuzzySearch` 的默认、加载中、嵌入式三个 Story 作为接入示例。
新增组件的 `*.stories.ts` 文件放在 `src` 目录内即可自动发现。

未安装 `@storybook/addon-vitest`，MCP 测试工具集关闭。可通过
`npm run build-storybook` 验证静态构建；这不代表浏览器交互或视觉测试通过。
