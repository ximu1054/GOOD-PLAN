# Tasks: add-homepage-progress-tab

- [x] 1. **规格增量（不写代码）**：在变更目录下新建 `openspec/changes/add-homepage-progress-tab/specs/homepage-progress-tab/spec.md`（内容见 design 第 4.1 节）与 `openspec/changes/add-homepage-progress-tab/specs/homepage-shell/spec.md`（变更增量，内容见 design 第 4.2 节：只把「查看占位面板」Scenario 的 WHEN 从「进度/目标/复盘/同伴」改为「目标/复盘/同伴」；经第 10 条回填后最终收敛为「复盘/同伴」）。验收：两份文件存在且与 design 一致；`homepage-shell` 的 Requirement 正文、复盘/同伴占位要求及其余 Scenario 未被改动。

- [x] 2. **RED 后端契约与算法**：`stats` 包新增 `ProgressResponse`（含 `MonthHeatmap` / `MonthDay` / `WeekPoint`，字段全部 `requiredMode = REQUIRED`）、`ProgressService`（骨架返回空 month + 空 trend）、`ProgressController`（`GET /api/home/progress`，`weeks` 默认 8）；`StatsService` 增加包内 `getStats(Goal, LocalDate)` 重载（原逻辑搬移，`getStats(LocalDate)` 委托）。写 `ProgressServiceTest`（design 2.5 的 8 组用例，TODAY 固定 2026-12-15）与 `ProgressControllerTest`（默认 8 / `?weeks=12` / 契约字段）。运行 `cd backend; mvn test`：新增用例失败且失败原因为功能未实现，`StatsServiceTest` 等既有用例保持绿。

- [x] 3. **GREEN 后端实现**：按 design 2.3 实现整月网格（`due` 标注 + 复用 `StatsService` 月度数字）、趋势周切片（周一起始、不补零周、末周截到今天）、`weeks` 规范化（1–52，越界回退 8）。运行 `mvn test`：全部绿。

- [x] 4. **运行验证 + 类型生成**：重启后端，`curl` 核对契约（库内有上轮冒烟残留，种子态 `dueDays=1` 的校验按用户决定顺延至 task 9 冒烟前）：`/api/home/progress` → `month.month=2026-12`、`month.days` 为当月整月 31 项、`due` 与目标创建日起算一致、`trend` 为周一起始升序；`?weeks=12` 与 `?weeks=0` 均 200 且点数一致（目标周期不足 12 周）。执行 `cd frontend; npm run gen:api`，核对 `ProgressResponse / MonthHeatmap / MonthDay / WeekPoint` 字段齐全且必 present、端点路径存在。

- [x] 5. **RED 前端**：`progressApi.test.ts` 增加 `getProgress`（默认请求 `/api/home/progress?weeks=8`、`getProgress(12)` 请求 `?weeks=12`、非 2xx 抛错）；新增 `ProgressPage.test.tsx`（两卡标题/百分比/说明行、月历日格数=days.length、三类格子着色、趋势圆点数=trend.length、无 `/连续|streak/`、无目标空态、失败兜底）；更新 `App.test.tsx`（mock `getProgress`；"进度"tab 展示 `ProgressPage` 且导航选中态正确（进度选中、今日取消选中）、不出现「进度功能即将上线」；默认仍为今日；复盘/同伴仍占位（目标 tab 实际已为 U8 `GoalsTab`，见第 10 条）且切到复盘/同伴时 `getProgress` 未被调用；进度 tab 下品牌栏仍在；占位面板断言改用复盘/同伴 tab）。建 `getProgress` 抛错与 `ProgressPage` 返回 null 的骨架。运行 `cd frontend; npm test`：新增用例失败，既有用例保持绿。

- [x] 6. **GREEN 前端实现与接线**：实现 `getProgress`（`ProgressData = components['schemas']['ProgressResponse']`）与 `ProgressPage`（月历 7 列周一起始 + 星期表头 + 前导空格、透明非应打卡格；SVG 折线含 0/50/100 参考线与 `M/D` 横轴；全部走既有 token）；`App.tsx` 中 `tab === 'progress'` 渲染 `<ProgressPage />`（仍在原 `main` 滚动容器内，不新增滚动区、不动品牌栏/导航/占位分支），其余 tab 维持占位。运行 `npm test` 全绿 + `npm run build` 通过。

- [x] 7. **REFACTOR（DRY）**：新增 `PanelCard.tsx`（`testId` / `className` / children 透传），替换 `ProgressSummary`（2 处）、`RejoinBanner`、`NudgeCard`、`App` 占位、`ProgressPage`（2 处）的重复卡片类名；新增 `useRemoteData.ts`（`{ data, failed }` + deps），替换三处既有取数副作用，`NudgeCard` 的 `hidden` 重置改为独立 effect。验收：`npm test` + `npm run build` 全绿，渲染结构与视觉类名不变（`App.test.tsx` 的卡片断言按 `data-testid`/`section` 调整）。

- [x] 8. **审计**：grep 确认无手写后端字段类型/interface、字号仅 `text-[28px] / text-xl / text-base / text-sm / text-xs` 五类、无新增色相 hex、无 `连续|streak` 文案、趋势纵轴不含其它指标；重跑 `mvn test` + `npm test` + `npm run build` 三套全绿。

- [x] 9. **端到端冒烟**：冒烟前先关闭其它同 URL 标签页并查库清理残留 `check_in`（历史教训）；临时把种子目标 `created_at` 回拨至 9 周前、插入近 8 周 done 记录（含 1 条降级、若干漏日）；浏览器打开 5173 → 进度 tab：两张卡片、月历 31 格且 `due` 格三态正确、趋势 8 点、轴标签完整可见（纵轴「100%」与横轴首末周不被 viewBox 裁切）、无 streak 文案；≤480px 视口滚动无遮挡且**无横向溢出**、底部导航固定、品牌栏仍可见；复盘/同伴占位文案不变且点击复盘/同伴无 `/api/home/progress` 请求（目标 tab 为 U8 已落地的 `GoalsTab`，不属于本变更占位验收范围）；切回今日 tab 迷你热力图不受影响。验证后恢复种子态（删临时 `check_in`、`created_at` 还原、`GET /api/home/stats` 回到 `dueDays=1`、`GET /api/home/progress` 回到 1 个周点）。截图 `progress-tab-smoke.png` 存变更目录。

- [x] 10. **U8 交叉评审回填（文档，无代码）**：按 `add-homepage-goals-tab` design 第 10 节的结论，把 U7 内 4 处过期假设改为 U8 定稿口径——①`proposal.md` 依赖段与 Impact 待办：C1–C3 改为引用 `GoalResponse` 八字段 / `status ∈ active·archived` / 主目标口径不变 / 起点仍为 `created_at`；②`design.md` 2.2 与 4.1 的「待定稿」改为已定稿，4.2 delta 与 spec delta 的 WHEN 收敛为「复盘/同伴」，3.4 的 `goals` 分支改为渲染 U8 `GoalsTab`（不回退），3.5 占位断言只针对复盘/同伴；③`specs/homepage-shell/spec.md` 的 WHEN 只保留「复盘/同伴」；④`specs/homepage-progress-tab/spec.md` 的主目标段改为引用定稿契约。验收：全文 grep 不再命中「目标/复盘/同伴」占位与「待定稿」；U8 design 第 10 节列的 4 项逐条有对应修改。
