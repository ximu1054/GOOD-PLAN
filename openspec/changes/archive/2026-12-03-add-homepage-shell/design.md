# Design: add-homepage-shell

## 技术方案

### 1. 导航与页面切换：状态切换，不引入路由库

- App 内用 `useState` 管理当前 tab（`today | progress | goals | review | buddy`），底部导航点击切换，内容区按 tab 条件渲染。
- **取舍**：react-router 能提供 URL 深链，但本期只有 5 个面板、无分享/无深链需求（本地单用户工具），引入路由属 YAGNI 预留；后续单元若产生真实路由需求再提案引入。
- "复盘""同伴"与三个 tab 共用同一切换机制，仅视觉弱化 + 内容为占位文案，不做独立逻辑。

### 2. UI 基座：Tailwind v4 + shadcn/ui 最小安装

- Tailwind CSS v4 走 `@tailwindcss/vite` 插件（与 Vite 5.4 兼容），CSS 入口 `@import "tailwindcss"`，不写 postcss 配置。
- shadcn/ui 初始化生成 `components.json`、`src/lib/utils.ts`（cn）、CSS 变量主题；**只安装 `button` 组件**（底部导航项使用），验证组件管线可用即止。
- **取舍**：不整包安装组件（ADR-0003 约定按需引入）；cn 工具是 shadcn 脚手架自带件，不算提前抽象。
- 视觉基调：移动端优先（内容区最大宽度约 480px 居中）、底部导航固定、克制配色；热力图/大数字等定制件属后续单元，本期不做。

### 3. 测试基座：Vitest + jsdom + React Testing Library

- `vite.config.ts` 增加 `test` 配置段（jsdom 环境），新增 `npm test` 脚本（`vitest run`）。
- 行为测试用 RTL 从用户视角断言：默认 tab、点击切换、占位文案存在；不测实现细节（不测 state 变量）。
- **取舍**：不引入 jest（Vite 生态 Vitest 零额外转换配置）；不做 E2E（本期静态壳，组件测试足够）。

### 4. 组件与文件结构

```
frontend/src/
  App.tsx                 # 壳：tab 状态 + 内容区 + 底部导航（替换旧占位页）
  components/BottomNav.tsx # 底部导航（3 tab + 2 弱化占位入口）
  components/ui/button.tsx # shadcn 生成件
  lib/utils.ts             # shadcn cn 工具
  App.test.tsx             # 壳行为测试（RED 先行）
  index.css                # Tailwind 入口 + 主题变量
```

- 面板本期均为占位内容（含"今日"），后续单元逐个替换为真实实现；**不预建空组件文件预留挂载点**（YAGNI），后续变更自行新增。

### 5. 数据流与接口

- 无 API、无数据库、无后端改动；纯静态壳。与后续单元的契约仅为"内容区挂载位置"，不涉及数据接口。

### 6. spec 落盘方式

- 新能力规格以 delta 形式随变更存放：`openspec/changes/add-homepage-shell/specs/homepage-shell/spec.md`（Requirement + WHEN/THEN 格式）；归档时合入 `openspec/specs/homepage-shell/spec.md`。