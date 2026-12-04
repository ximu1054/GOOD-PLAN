# Tasks: add-homepage-shell

> 行为任务严格 TDD（RED → GREEN → REFACTOR），每条以真实命令输出为证据。按依赖顺序执行。

- [x] 1. 建立前端测试基座（设施，非行为实现）
  - 安装 vitest、jsdom、@testing-library/react、@testing-library/jest-dom；`vite.config.ts` 增加 test 配置段；package.json 增加 `"test": "vitest run"` 脚本。
  - **验收**：`npm test` 可运行并正常退出（此时无用例或仅设施自检，不允许包含壳行为断言）；`npm run build` 仍通过。

- [x] 2. RED：编写首页壳行为测试并确认失败
  - 在 `src/App.test.tsx` 用 RTL 编写最小行为测试：① 打开应用默认选中"今日"；② 点击"进度"/"目标"切换对应面板且导航高亮更新；③ "复盘""同伴"入口存在，点击仅显示占位内容；④ 页面不再出现"跨境电商平台"文案。
  - **验收**：`npm test` 运行，测试失败且失败原因是"功能尚未实现"（旧占位页无导航），而非语法/导入错误；保留失败输出作证据。

- [x] 3. GREEN：安装 UI 基座并实现壳，使测试通过
  - 安装配置 Tailwind CSS v4（@tailwindcss/vite）；shadcn/ui 初始化并仅添加 button 组件；实现 App.tsx（tab 状态 + 内容区占位面板）与 components/BottomNav.tsx（3 tab + 2 弱化占位入口，移动端优先、底部固定）；替换 index.html 旧标题。
  - **验收**：`npm test` 全绿；`npm run build`（tsc + vite build）通过；不引入路由库、不安装 button 之外的 shadcn 组件。

- [x] 4. REFACTOR：绿色保护下清理
  - 移除旧占位页残留（内联样式、无用文案）；检查命名与结构；不做超出测试要求的新设计。
  - **验收**：重构后重跑 `npm test` 与 `npm run build` 均通过；`src/` 中无"跨境电商"字样残留。

- [x] 5. 运行验证与规格核对
  - `npm run dev` 启动，浏览器移动视口验证：默认今日、tab 切换、占位入口、底部导航固定；对照 `specs/homepage-shell/spec.md`（本变更目录内）逐条 Scenario 核对。
  - **验收**：每个 Scenario 有对应的可见行为证据（预览截图或测试输出）；spec 与实现一致，无"将要/计划"措辞残留。