# Proposal: add-homepage-progress-tab

## Why

首页第 7 单元：进度 tab 完整页。当前「进度」tab 仍是「进度功能即将上线」占位（`homepage-shell`），用户只能在今日 tab 看到当月迷你热力图（U4），无法在独立页面查看完整月历热力图与完成率走势。产品方案模块③「断签无损热力图」的核心价值是"漏一天可见但不致命"，完整页让这一价值可以被主动查看。

用户决策（2026-12-04，记录于 `shared-contract-baseline.md` 第 3 节，以及本次提案澄清）：

- **D1**：只允许 1 个 active 目标 → 本变更**不做**目标切换，接口**不带** `goalId`；
- **D2**：U7 要做热力图 + 趋势图 → 属**扩 scope**（产品方案第 303 行把趋势折线/多维统计列为模块③ Out of Scope、归 P1），由用户明确决策引入；趋势只表达完成率随时间变化，**严禁 streak**（基线 1.10）；
- 趋势口径：**最近 8 周、按周统计**（本次澄清定稿）；
- 热力图范围：**仅本月整月日历**，不做月份切换（本次澄清定稿）；
- **D4**：冒烟用**临时插库构造历史数据 + 验后完整恢复种子态**（本次澄清定稿，不写入 `data.sql`）。

依赖核查：主目标口径（基线 1.2）、月度完成率口径（1.3，可复用 `StatsService`）、打卡判定（1.4）、卡片基座（`homepage-shell`）、视觉规范（`visual-theme`）、类型生成管道（`api-type-alignment`）均已就绪。目标字段 / 主目标口径 / 统计起点归 U8（C1–C3），已由 `add-homepage-goals-tab` 定稿（`GoalResponse` 八字段 + `status ∈ active / archived`；主目标口径不变；起点仍为 `goal.created_at` 日期），本提案按定稿口径引用，不留占位表述。

## What Changes

- **新增端点 `GET /api/home/progress?weeks=8`**（C4 由本提案定稿）：查询参数 `weeks` 为整数，范围 1–52，缺省或越界取 8；不使用 `goalId`、不使用路径参数。响应 `{ month, trend }`：
  - `month`：当月**全部自然日**（1 日至月末，升序）的 `{ date, due, checkedIn }` 月历数据，附 `month / ratePercent / checkedDays / dueDays`；月度口径与 `homepage-progress-summary` **完全一致**（区间起点 = max(目标创建日, 当月 1 日)，终点 = 今天，done 按 `actual_date` 去重），实现上直接复用 `StatsService` 计算，不另写一套。
  - `trend`：周一起始、升序的周点 `{ weekStart, ratePercent, checkedDays, dueDays }`；**只返回与目标周期（创建日至今天）有交集的周**，最多 `weeks` 个，不补零周。
- **进度 tab 从占位改为完整页**：两张卡片——「本月完成率 + 整月月历热力图」与「完成率趋势」折线；月历 7 列、周一起始、带星期表头；创建日前与未来日不渲染可见格；漏打卡为空格，非红色；趋势纵轴仅完成率 0–100%。
- **空态与兜底**：无 active 目标 → 「还没有进行中的目标」；取数失败 → 「加载失败，请稍后重试」。
- **图表零新依赖**：趋势折线用内联 SVG 手写，不引入图表库。
- **同步壳的 delta**：`homepage-shell` 仅改「内容卡片基座 · 查看占位面板」Scenario 的 tab 枚举（去掉"进度"与"目标"——前者由本变更承载、后者由 U8 `add-homepage-goals-tab` 承载，最终只剩「复盘/同伴」），Requirement 正文与复盘/同伴占位不动（基线 4.1）。
- **壳其余部分零改动**：品牌栏、底部导航（5 入口/选中态/弱化透明度）、目标 tab（U8 已落地的 `GoalsTab`，本变更不回退）、`main` 滚动容器与底部留白（`pb-20`）保持现状；进度面板仍渲染在同一 `main` 内，不新增独立滚动区；复盘/同伴仍为纯占位、不渲染进度面板、不发起网络请求（shell「复盘与同伴」「移动端优先布局」Requirement 不变）。
- **REFACTOR（DRY 第 3 次以上重复）**：卡片基座类名已重复 5 处、取数副作用已重复 3 处，本变更新增进度页后会继续复制 → 提炼 `PanelCard` 与 `useRemoteData`，替换全部调用点，**行为与视觉不变**。

**不做**：月份切换 / 历史月浏览（趋势已覆盖回看）、按目标筛选或切换（D1）、多维统计（星期分布、降级占比、排行榜）、周度归因复盘与周报文案（P1）、补签、streak / 连续天数任何展示、导出、图表库依赖、`goal` 表结构或目标字段定义（归 U8）、今日 tab 与既有四组件的行为改动。

## Impact

- **specs**：新增能力 `homepage-progress-tab`；修改 `homepage-shell`（仅「内容卡片基座 · 查看占位面板」Scenario 的 tab 枚举收敛为「复盘/同伴」，不含其它改动）。
- **代码**：
  - backend：`stats` 包新增 `ProgressResponse` / `ProgressService` / `ProgressController`；`StatsService` 增加包内 `getStats(Goal, LocalDate)` 重载（行为不变，供进度页复用月度口径）；**无** `schema.sql` / `data.sql` 改动。
  - frontend：新增 `ProgressPage.tsx`（+测试）、`PanelCard.tsx`、`useRemoteData.ts`；`progressApi.ts` 增加 `getProgress`；`App.tsx` 进度 tab 接线；`api-schema.d.ts` 重新生成；`ProgressSummary` / `RejoinBanner` / `NudgeCard` 改用提炼后的公共实现。
- **破坏性变更**：无。既有 8 个端点与 DTO 契约不变；今日 tab 行为不变。
- **风险**：
  1. 趋势与将来 P1「周度归因复盘」的"趋势"可能重叠——本变更是纯完成率视图，不含归因/建议文案，边界在 spec 中写死；
  2. 种子库无历史数据，趋势初次只有 1 个点——由冒烟任务临时构造历史数据并恢复（D4）；
  3. 整月网格与今日 tab 迷你热力图口径不同（整月 vs 截至今天）——spec 写明，今日 tab 不回改；
  4. 公共组件提炼会改动 4 个既有组件的 DOM 外层（`div` → `PanelCard` 的 `section`），需同步更新 `App.test.tsx` 多处断言（进度占位、占位卡片容器、打卡后切 tab），验收以"视觉与行为不变 + 全部测试绿"为准；
  5. 进度页比占位面板高，若新起滚动容器或忘保留底部留白会违反壳的「移动端优先布局 / 内容区底部留白」——实现与冒烟均需显式验收 ≤480px 无遮挡、无横向溢出。
- **待办**：与 U8 的交叉评审已完成（结论见 `add-homepage-goals-tab` design 第 10 节），C1–C3 引用与 shell delta 枚举已按定稿回填（tasks 第 10 条）。
