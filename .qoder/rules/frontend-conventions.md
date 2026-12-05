# 前端约定（frontend-conventions）

对 `frontend/` 下所有代码改动强制生效。违反任一「禁止」项即视为不合规，需在本次变更内修正。

## 1. 技术栈固定

- React 18.3 + TypeScript 5.6 + Vite 5；样式用 Tailwind CSS 4（`@tailwindcss/vite`）+ shadcn/ui 风格组件（`src/components/ui/`）。
- 不引入新的状态管理库（redux / zustand / jotai）、数据请求库（react-query / swr）或 UI 框架（antd / mui）。取数用 `src/lib/useRemoteData.ts`。
- 新增依赖必须先在提案 `design.md` 写明理由与替代方案，经确认后才能装。

**禁止**：为单个组件引入新依赖；用 `any` 或 `as unknown as` 绕过类型检查。

## 2. 目录与文件职责

| 路径 | 职责 |
| --- | --- |
| `src/App.tsx` | 页面壳与 tab 切换状态，不放业务规则 |
| `src/components/*.tsx` | 首页单元组件，与同名 `.test.tsx` 同目录 |
| `src/components/ui/` | 基础 UI 原子组件（按钮等） |
| `src/lib/*Api.ts` | 一个后端资源一个封装文件，导出请求函数与类型别名 |
| `src/lib/useRemoteData.ts` | 统一取数与失败标记 |
| `src/lib/api-schema.d.ts` | **生成物**，不手改 |

## 3. API 类型只能来自生成物

- 类型别名必须写成 `components['schemas']['XxxResponse']` 形式（参考 `goalsApi.ts`）。
- **禁止**手写后端字段、拼接 `interface` 模拟后端结构、用 `Record<string, any>` 兜底。
- 后端 DTO 或接口有变，必须重新生成：`cd frontend; npm run gen:api`（需后端 8080 在线），生成物随变更一起提交。

## 4. 请求封装约定

- 每个对外接口在 `xxxApi.ts` 里包成函数，统一处理 `fetch` 失败与非 2xx：抛 `new Error('中文可读文案')`。
- 业务状态码就地转人话：如 409 → 「已有进行中目标，请先归档」（见 `goalsApi.ts`）。
- URL 只写相对路径 `/api/...`，依赖 Vite 代理到 `http://localhost:8080`；**禁止**在代码里写死后端域名或端口。
- 请求体统一 `Content-Type: application/json` + `JSON.stringify`。

## 5. 取数与状态

- 页面/卡片取数用 `useRemoteData(fetcher, deps)`；`fetcher` 必须是模块级函数或 `useCallback` 包裹的稳定引用。
- 每个取数点都要有失败态（`failed`）与空态；加载中不得闪出错误文案。
- 写操作（打卡、新建目标、归档）成功后要就地更新界面状态，不要求用户手动刷新。

## 6. 测试与构建

- 测试栈：vitest + jsdom + `@testing-library/react`，入口配置在 `vite.config.ts` 的 `test` 段与 `src/setupTests.ts`。
- 测试文件与被测组件同目录同前缀（`GoalsTab.tsx` ↔ `GoalsTab.test.tsx`）。
- 断言用户可观察的行为与文案，不断言内部 state 或私有函数。
- 完成标准：`npm test` 全绿 且 `npm run build`（含 `tsc` 类型检查）通过。

**禁止**：用 `it.skip`、`@ts-ignore`、放宽断言让结果变绿。

## 7. 边界与合规

- 不改 `openspec/` 下的规格与提案；发现规格不足，回报由提案角色处理。
- 不展示 streak / 连续天数；漏打卡显示为空格，不标红、不打叉（`shared-contract-baseline.md` 第 1.10 节）。
- 视觉类改动同时受 `styling-conventions` 约束。
- 第三次重复才提炼公共组件（YAGNI / DRY，见 `coding-conventions.md`）。
