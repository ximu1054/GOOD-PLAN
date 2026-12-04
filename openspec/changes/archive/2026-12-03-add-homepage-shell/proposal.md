# Proposal: add-homepage-shell

## Why

首页已拆分为 8 个独立 Spec 开发单元，`homepage-shell`（页面骨架 + 底部导航）是第 1 个：它是其余 7 个单元的挂载基座，必须先行交付。同时：

- ADR-0003 已决策 shadcn/ui + Tailwind CSS，但依赖尚未安装（"决策先行、安装后置"），本变更兑现安装；
- 前端目前无任何测试设施，TDD 硬规则无法执行，须随本变更建立最小测试基座；
- `frontend/src/App.tsx` 占位页仍是"跨境电商平台"旧文案（定位变更登记的已知遗留），本变更一并替换。

## What Changes

- **前端测试基座**：引入 Vitest + jsdom + React Testing Library，`npm test` 可运行（仅测试设施，不含业务逻辑）。
- **UI 基座安装**：Tailwind CSS（v4，`@tailwindcss/vite` 插件方式）+ shadcn/ui 初始化（components.json、cn 工具、CSS 变量）；按需只安装本期用到的 `button` 组件。
- **首页骨架与底部导航**（本变更的核心行为）：
  - 打开应用默认选中"今日"tab，显示今日内容区（本期为占位容器，焦点区/打卡由后续单元填充）；
  - 底部导航含 3 个可用 tab：今日（默认）/ 进度 / 目标，点击切换对应内容面板；
  - "复盘""同伴"两个弱化占位入口置于底部导航，点击仅显示占位内容，无任何业务逻辑；
  - 移动端优先布局：底部导航固定，内容区可滚动。
- **移除旧占位页**："跨境电商平台"文案与内联样式占位实现被替换。
- **规格落盘**：新能力 spec 草案随本变更写入 `openspec/changes/add-homepage-shell/specs/homepage-shell/spec.md`，归档时合入 `openspec/specs/homepage-shell/spec.md`。

## Impact

- 影响代码：仅 `frontend/`（package.json、vite.config.ts、src/ 下新增组件与测试、index.html 标题、新增 tailwind/shadcn 配置）；`backend/` 零改动。
- 影响 specs：新增能力 `homepage-shell`（归档时合入）；`http-server` spec 不变。
- 数据依赖：**静态**，无任何 API 调用（与拆分清单一致）。
- 破坏性变更：无（替换的占位页无业务行为）；旧文案遗留就此消除。
- 明确不做（YAGNI）：不引入路由库（tab 用状态切换）、不装本期用不到的 shadcn 组件、不做今日焦点区/打卡/热力图的任何逻辑、不做主题切换。