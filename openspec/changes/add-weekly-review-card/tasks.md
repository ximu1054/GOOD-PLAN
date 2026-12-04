# Tasks: add-weekly-review-card

> 前置已解除（2026-12-04）：`rework-homepage-first-screen` 已实现、已归档（`openspec/changes/archive/2026-12-04-rework-homepage-first-screen/`），其增量已合入主规格。本变更可直接实施，所有前端任务以**归档后的主规格与代码**为基线（底部导航 3 入口、无占位分支、品牌栏已弱化）。
> 前端交互基准：[docs/交互规格-周度归因小结卡.md](../../../docs/交互规格-周度归因小结卡.md)（P1–P7 页面态 × B1–B5 翻阅态 × F1–F6 流向），测试用例按该矩阵逐行覆盖。
> 每个实现任务走 TDD（RED → GREEN → REFACTOR），完成并验证后勾选。

## 后端

- [ ] T1 规则单测先行（RED）：新建 `ReviewServiceTest`（Mockito mock `GoalRepository` / `CheckInRepository`，同 U8 体检先例），覆盖 design 2.4 全部分支与边界值：R1 触发/不触发（missed=3 / 2）、R2（4 中 2 降级触发、5 中 2 不触发）、R3（同星期漏 2 天触发 + 锚点非空/为空两种文案）、R4（backfilled=2 触发 / 1 不触发）、R5 叠加（checkedDays=3 时 tryNext 含完成率句）、兜底 steady、优先级（同时满足 R1/R3 只出 R1）、`whatHappened` 固定模板；另覆盖：无 active 目标 → 空列表、目标创建不满完整周 → 空列表、本周永不出卡、`weeks` 参数越界取 8。另加措辞审计断言：全部分支的 `whatHappened` / `possibleWhy` / `tryNext` SHALL NOT 含「漏」「连续」「坚持」「加油」「失败」字样（基线 1.10）。运行确认全部因功能未实现而失败。
- [ ] T2 实现（GREEN）：新增 `review` 包 `ReviewController`（`GET /api/home/review`）+ `ReviewService` + `ReviewResponse`（内嵌 `ReviewWeekView`，DTO 按 design 2.1 标注 `@Schema(requiredMode = REQUIRED)`）；取数只用 `CheckInRepository` 既有的 `findByGoalIdAndActualDateBetweenAndStatus`，**不改仓储接口**（基线 1.4：新增查询前先确认能否复用）。`mvn test` 中 `ReviewServiceTest` 全绿（含 T1 的措辞断言）。
- [ ] T3 端点集成测试：`ReviewApiTest` 走随机端口真实请求（同既有 Controller 测试先例），断言 200 + 契约字段齐全 + 无目标空数组；全量 `mvn test` 绿。验收：接口异常信息不含堆栈泄漏，正常路径无写库行为（测试前后 `check_in` 行数不变）。

## 类型对齐（与后端同一次变更，硬规则）

- [ ] T4 本地起后端 → `cd frontend && npm run gen:api`，确认 `api-schema.d.ts` 出现 `ReviewResponse` / `ReviewWeekView` 且字段与 design 2.1 一致，`npm run test` + `npm run build` 绿。验收：生成物 diff 仅新增这两个 schema，无既有 schema 变化。

## 前端

- [ ] T5 `reviewApi`（RED→GREEN）：`reviewApi.test.ts` 先断言 URL、成功解析、非 2xx 与网络异常抛「加载失败，请稍后重试」；再实现 `reviewApi.ts`（类型仅 `components['schemas'][*]` 别名）。测试绿。
- [ ] T6 `ReviewPage`（RED→GREEN）：`ReviewPage.test.tsx` 按交互矩阵逐行覆盖——P1 骨架（1 块、无文字）、P4 失败块 + P5「重试中…」禁用 + P7 重试仍失败、P3 空态文案与「去今日打卡」回调、P2 卡内 5 块结构（周区间行 + 三行块 + 翻阅行）、三行字段原样渲染（含 R5 两句形态，前端不拼接）、B1–B5 翻阅（N=1 不出按钮、翻到底「上一周」消失、「返回最新」仅 i>1 出现、切换不发二次请求）；另外断言页面文本不含「漏」字（1.10 对外措辞硬约束）；实现 `ReviewPage.tsx`（复用 `PanelCard` / `BlockSkeleton` / `BlockFallback` / `useRemoteData` / `Button`，仅 `text-label-sm` / `text-body-md`）。测试绿。
- [ ] T7 导航与 App 接线（RED→GREEN）：`App.test.tsx` 补断言：`BottomNav` 含「复盘」第 4 入口且非弱化、点击展示周报面板并选中（aria-current）、切到进度/目标不调 `getReview`；实现 `BottomNav.tsx`（`TabId` 加 `'review'`、`items` 加第 4 项）与 `App.tsx` review 分支（基线为 rework 后的 3 入口版）。全量前端测试 + 构建绿。

## 规格与收尾

- [ ] T8 spec delta 校对（增量稿已在提案阶段落盘于本目录 `specs/`）：实现完成后逐项核对 delta 与实际行为一致——`weekly-review`（端点契约 / 周窗口 / 六条规则 / 页面与三态 / 措辞约束）、`homepage-shell`（「底部导航切换面板」三个→四个 tab + 「图标底部导航」 4 入口）、`visual-theme`（「组件语言」去入口个数 + 「形状与阴影」Scenario）。验收：delta 中无「同伴」相关改动、无占位文案恢复、无未实现的 Scenario。
- [ ] T9 端到端冒烟：真实后端 + 前端，构造上上周与上周的打卡数据（含一条降级、一条补签、若干漏卡），逐态走查 P1–P7 与 B1–B5（至少覆盖：正常出卡、翻阅到底、空态、失败重试），验证三行内容与规则命中一致；冒烟后按 rework/进度页先例恢复种子态。验收：截图存档于本变更目录，数据库回到种子态（`check_in` / `goal` 行数与冒烟前一致）。
- [ ] T10 全量回归 + 代码审查：`mvn test` 与前端 `npm run test` / `build` 全绿；code-reviewer 过一遍 diff（对照本提案与 design，无越界实现）。
- [ ] T11 归档（**待用户验收确认后才可执行**）：合入 specs（新建 `weekly-review/spec.md`；`homepage-shell` 替换两条 Requirement；`visual-theme` 替换两条 Requirement）、基线第 6 节追加 v6（同步 1.5 / 1.7）、AGENTS.md 目录地图里后端“五组业务接口”的描述同步为含复盘、目录移入 `archive/2026-12-XX-add-weekly-review-card/`。
