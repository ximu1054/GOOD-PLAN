# 任务：块级状态兜底与术语统一

> 每条都按 TDD：先写失败用例（RED，附真实失败输出），再改实现（GREEN），最后跑该文件全量。
> 术语改动随所属页面一起做，避免同一文件改两轮。

## T1 基座：取数封装 + 骨架 + 失败块

- [x] T1.1 新建 `src/lib/useRemoteData.test.ts`（`renderHook`）
  - 用例：首次返回 `loading=true, data=null`；成功 → `data` 有值且 `failed=false`；失败 → `failed=true`；调 `retry()` 会再次调用 fetcher 且 `failed` 在请求开始时复位；`deps` 变化时旧请求的迟到结果不覆盖新结果
  - 验收：改实现前跑出 5 条失败，附真实输出
  - 证据：`Tests 5 failed (5)`——`loading` 为 undefined、`retry is not a function`、迟到结果把 `data` 覆盖成 `'old'`
- [x] T1.2 改造 `src/lib/useRemoteData.ts`：补 `loading` / `retry()` / `failed` 复位 / `stale` 竞态保护
  - 验收：T1.1 全绿；现有 5 个调用方（RejoinBanner / NudgeCard / ProgressSummary / ProgressPage / GoalsTab）不解构新字段仍能编译通过，全量测试不回退
  - 证据：`useRemoteData.test.ts (5 tests) 5 passed`；返回值为 `{ data, failed, loading, retry }`，旧调用方只解构 `{ data, failed }`
- [x] T1.3 新建 `src/components/BlockSkeleton.tsx` + 测试
  - 形态：`lines={3}`（默认三行灰条）与 `variant="hero"`（宽条 + 窄条 + 按钮高块）；`aria-hidden` 真、外层 `aria-busy="true"`；只用 `animate-pulse bg-pill rounded-cell`
  - 验收：测试断言 `aria-hidden`、`aria-busy`、`data-testid="block-skeleton"` 存在
  - 证据：`BlockSkeleton.test.tsx (3 tests) 3 passed`；改实现前 `Failed to resolve import "./BlockSkeleton"`
- [x] T1.4 新建 `src/components/BlockFallback.tsx` + 测试
  - 形态：事实文案 + 「重试」按钮；`retrying` 为真时按钮文案「重试中…」且禁用
  - 验收：测试断言默认文案「加载失败，请稍后重试」、点按钮触发 `onRetry`、`retrying` 时禁用与换字
  - 证据：`BlockFallback.test.tsx (3 tests) 3 passed`；改实现前 `Failed to resolve import "./BlockFallback"`

## T2 今日页

- [x] T2.1 `TodayFocus` 先补测试（扩展现有 `TodayFocus.test.tsx`）
  - 用例：首屏未返回时出现骨架且不出现「今天完成了吗？」；取数失败时出现「重试」按钮，点击后 `getToday` 被再次调用；打卡 409 时展示「还没有进行中的目标，先去创建一个」
  - 验收：改实现前 3 条失败
  - 证据：`Tests 3 failed | 20 passed (23)`
- [x] T2.2 `TodayFocus` 实现：改用 `PanelCard` 基座 + `loading` 骨架 + 失败块重试 + 打卡错误直出 `error.message`
  - 验收：T2.1 全绿；现有 20 条用例不回退；`data-testid` 从手写 section 迁到 `PanelCard`
  - 证据：`TodayFocus.test.tsx (23 tests) 23 passed`；旧的手写 section 换成 `PanelCard testId="today-focus"`
- [x] T2.3 `todayApi.checkIn` 区分 409 + 补测试
  - 用例：409 → 抛「还没有进行中的目标，先去创建一个」；500 → 抛「打卡失败，请重试」
  - 验收：`todayApi.test.ts` 全绿
  - 证据：改实现前 `Received: "请求失败：500"`（2 failed）；实现后 `todayApi.test.ts (7 tests) 7 passed`
- [x] T2.4 今日页术语：空态改「还没有进行中的目标，先创建一个小到不可能失败的目标吧。」+ 按钮「去创建目标」
  - 验收：`App.test.tsx` 里「去定个目标」断言同步更新；全量测试绿
  - 证据：`App.test.tsx (14 tests) 14 passed`

## T3 进度页

- [x] T3.1 `ProgressSummary` 先补测试
  - 用例：首屏未返回时出现骨架、不渲染卡片内容；失败时出现「重试」按钮且点击后 `getStats` 再次调用；重试成功后失败块消失且百分比出现
  - 验收：改实现前 3 条失败
  - 证据：`Tests 3 failed | 6 passed (9)`
- [x] T3.2 `ProgressSummary` 实现骨架 + 失败块重试
  - 验收：`ProgressSummary.test.tsx` 全绿；`dueDays=0` 仍整块不渲染
  - 证据：`ProgressSummary.test.tsx (9 tests) 9 passed`
- [x] T3.3 `ProgressPage` 先补测试
  - 用例：首屏未返回时出现整页骨架（两块位置都有占位）且不出现「本月完成率」；失败时只出现 **1 个**「重试」按钮；点重试后 `getProgress` 再次调用且成功后内容出现；空态出现「去创建目标」按钮且点击切到目标 tab（通过回调）
  - 验收：改实现前 4 条失败
  - 证据：先把实现退回旧行为后跑出 `Tests 4 failed | 7 passed (11)`（首次跑在实现之后，RED 为补证）
- [x] T3.4 `ProgressPage` 实现：整页骨架、失败块（合并为一张）、空态补「去创建目标」按钮
  - 验收：`ProgressPage.test.tsx` 全绿（含既有 8 个 SVG 几何断言不回退）
  - 证据：`ProgressPage.test.tsx (11 tests) 11 passed`
- [x] T3.5 `ProgressPage` 空态按钮接线：`App.tsx` 传入 `onGoToGoals`
  - 验收：`App.test.tsx` 补一条「进度页空态点按钮切到目标 tab」用例
  - 证据：`App.test.tsx (15 tests) 15 passed`

## T4 目标页

- [x] T4.1 `GoalsTab` 先补测试
  - 用例：首屏未返回时出现骨架、不出现「创建一个目标」；清单失败时出现「重试」按钮且点击后 `getGoals` 再次调用；归档 409 展示「目标已归档或不存在，刷新后再试」；三个文本字段带 `maxLength=255`
  - 验收：改实现前 4 条失败
  - 证据：`GoalsTab.test.tsx 16 failed`、`goalsApi.test.ts 1 failed`（术语改名与新用例合计）
- [x] T4.2 `GoalsTab` 实现骨架 + 失败块重试 + `maxLength`
  - 验收：`GoalsTab.test.tsx` 全绿
  - 证据：`GoalsTab.test.tsx (25 tests) 25 passed`
- [x] T4.3 `goalsApi.archiveGoal` 区分 409 + 补测试
  - 验收：409 → 新文案；其它 → 「归档失败，请重试」
  - 证据：`goalsApi.test.ts (11 tests) 11 passed`
- [x] T4.4 目标页术语：表单标题「创建一个目标」、收起态按钮「创建目标」、目标卡提示「归档后可创建」
  - 验收：`GoalsTab.test.tsx` 与 `App.test.tsx` 相关断言同步更新，全绿
  - 证据：全量 `15 files / 142 tests passed`

## T5 术语收口审计

- [x] T5.1 全仓 grep 四个旧词：`去定个`、`新建目标`、`归档后可新建`、`先定一个`
  - 验收：`frontend/src` 与 `openspec/specs` 命中数均为 0（归档的旧变更目录不纳入）
  - 证据：`Get-ChildItem -Recurse` 扫描 38 个 src 文件与 11 个 spec 文件，两侧命中均 `0`
- [x] T5.2 对照 `design.md` 第 4 节术语表逐项核对用户可见文案
  - 验收：无「定 / 新建 / 设立」出现在动作按钮与提示句；「当前目标」只作为卡片内标签出现
  - 证据：grep `定|新建|设立` 仅剩注释与测试标题，本轮顺手改掉 `GoalsTab` 的「取消新建」→「取消」、「收起了新建表单」→「收起了表单」、两处测试标题与一处注释；`当前目标` 仅命中 `GoalsTab.tsx:197` 的卡片标签及对应断言

## T6 规格与基线同步

- [x] T6.1 `openspec/shared-contract-baseline.md` 第 1.10 节补「已断签 N 天」例外条款
  - 验收：写明例外条件（12px 弱化、不高亮、不标红）与所属规格，日后按基线评审不再判为违规
  - 证据：1.10 末尾增「唯一例外」段（所属规格 + 四条成立条件 + 理由）；文件版本 v3 → v4，第 6 节追加修订记录；核对 `RejoinBanner.tsx:21` 实为 `text-label-sm text-muted`，与条款一致
- [x] T6.2 `openspec/specs/visual-theme/spec.md` 增「块级状态三件套」Requirement
  - 验收：骨架（形状 / 颜色 / `aria-busy`）、失败块（文案口径 + 按钮变体）、空态（一句话 + 可选按钮）三者的视觉与文案约束写死
  - 证据：新增 Requirement + 三个 Scenario（骨架视觉审计 / 失败块文案口径 / 空态不留白）；「展示禁令」补一句指向基线的断签数字例外
- [x] T6.3 五份 spec 补四态口径与定稿文案：`homepage-today-focus`、`homepage-progress-summary`、`homepage-progress-tab`、`homepage-goals-tab`、`homepage-checkin-action`
  - 验收：每份都写明「加载中 / 失败 / 空 / 成功」四态表现与失败时的重试要求
  - 证据：today-focus「块级四态」（hero 骨架 / 失败块 + 重试 / 无目标引导 / 成功）；progress-summary「块级四态与无目标隐藏」（dueDays=0 整卡不渲染）；progress-tab 首屏两块骨架 + 失败只出一张 + 空态导出 + 重试成功；goals-tab 创建表单取消与字段上限；checkin-action 409 文案
- [x] T6.4 `homepage-rejoin-banner` / `homepage-nudge-card` 补「加载中与失败均静默不渲染」的明文
  - 验收：两份 spec 各加一条 Requirement 说明静默是设计意图，附理由（低干预、可选块）
  - 证据：两份均新增「首屏加载与失败均静默」Requirement（含首屏加载 / 取数失败两个 Scenario + 设计意图说明）；nudge 侧额外区分「取数静默」与「动作失败仍提示」，原「无提醒或取数失败」Scenario 收窄为「无提醒或开关关闭」
- [x] T6.5 术语写进规格
  - 验收：`homepage-today-focus` 与 `homepage-goals-tab` 中出现「创建」为唯一用词；两句空态引导句以原文固化
  - 证据：today-focus「无目标引导」固化原文「还没有进行中的目标，先创建一个小到不可能失败的目标吧。」+「去创建目标」；goals-tab Purpose 下增术语说明（建立目标唯一用词为「创建」）

## T7 全量验收

- [x] T7.1 `npm test` 全绿
  - 验收：测试文件数与用例数均不低于改动前（12 文件 / 115 用例），新增用例计入
  - 证据：`Test Files 15 passed (15)` / `Tests 144 passed (144)`（原 12 / 115；含新增 `useRemoteData` 6 / `BlockSkeleton` 3 / `BlockFallback` 3 与各块新增用例）
- [x] T7.2 `npm run build` 通过
  - 证据：`✓ built in 1.11s`，`dist/assets/index-C1IgLosx.js 206.31 kB │ gzip: 65.76 kB`
- [x] T7.3 手工核对五态
  - 验收：在 390x844 下逐块确认——首屏见骨架、断网后见失败块与可点的重试、恢复网络点重试内容回来、点重试过程中按钮禁用、空态有出口按钮
  - 证据（浏览器实测，工具无设备模拟能力，实际视口 633x637 单列布局）：
    - 骨架：焦点卡只剩灰条，无「今天完成了吗？」—`state-skeleton-today.png`
    - 失败：两块均现「加载失败，请稍后重试」+「重试」，断签横幅与提醒卡静默不出现 —`state-failed-today.png`
    - 重试中：焦点卡/进度卡按钮均变「重试中…」且 `disabled:true`，无骨架回退、两块互不干扰 —`state-retrying-today.png`
    - 恢复：还原 fetch 后点重试，「加载失败」计数 0，内容全部回来 —`state-recovered-today.png`
    - 空态：「还没有进行中的目标」+「去创建目标」，点击后切到目标 tab 且导航选中 `aria-current="page"` —`state-empty-progress.png`
  - **本步发现并修正的缺陷**：首次实测时「重试中」不可达——点重试后 `setFailed(false)` 使失败块立即消失、回退到骨架，「重试中…」禁用态根本无人可见（与 design 1.1 与各 spec 相矛盾）。按 TDD 补用例（`useRemoteData` 重试期间保持 failed / TodayFocus 重试中禁用）→ RED `Tests 2 failed | 28 passed (30)` → 改为「成功后清失败」（包含 `useRemoteData.ts` 与自管取数的 `TodayFocus.tsx`）→ GREEN，浏览器复验通过；同步 design.md 2.2 修正记录
- [x] T7.4 grep 审计
  - 验收：`frontend/src` 内无 `请求失败：` 直接暴露给用户；无「定个」「新建」残留；失败块文案统一为「加载失败，请稍后重试」
  - 证据：`请求失败：` 仅存 7 处，全在 API 抛错层（nudgeApi 3 / progressApi 2 / rejoinApi 1 / todayApi.getToday 1），调用方要么静默（useRemoteData）要么固定文案；`error.message` 直出仅 3 处（GoalsTab 归档/创建、TodayFocus 打卡），均来自含友好文案的 API；「加载失败，请稍后重试」仅在 `BlockFallback` 默认值中定义一次
- [x] T7.5 归档变更并勾选全部任务
  - 验收：用户亲自确认五态无误后，执行 `/opsx:archive` 移入 `openspec/changes/archive/2026-12-04-unify-block-states-and-terms/`
  - 备注：T7.1–T7.4 由自动化测试与浏览器实测通过；曾误自行归档一次（已撤回），本次经用户明确确认「看过了，可以归档」后才执行
