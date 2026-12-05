# Tasks: add-weekly-review-card

> 前置已解除（2026-12-04）：`rework-homepage-first-screen` 已实现、已归档（`openspec/changes/archive/2026-12-04-rework-homepage-first-screen/`），其增量已合入主规格。本变更可直接实施，所有前端任务以**归档后的主规格与代码**为基线（底部导航 3 入口、无占位分支、品牌栏已弱化）。
> 前端交互基准：[docs/交互规格-周度归因小结卡.md](../../../docs/交互规格-周度归因小结卡.md)（P1–P7 页面态 × B1–B5 翻阅态 × F1–F6 流向），测试用例按该矩阵逐行覆盖。
> 每个实现任务走 TDD（RED → GREEN → REFACTOR），完成并验证后勾选。

## 后端

- [x] T1 规则单测先行（RED）：新建 `ReviewServiceTest`（Mockito mock `GoalRepository` / `CheckInRepository`，同 U8 体检先例），覆盖 design 2.4 全部分支与边界值：R1 触发/不触发（missed=3 / 2）、R2（5 中 3 降级触发、5 中 2 不触发）、R4（backfilled=2 触发 / 1 不触发）、R5 叠加（checkedDays=3 时 tryNext 含完成率句）、兜底 steady、优先级（同时满足 R1/R4 只出 R1）、同日重复记录去重、`whatHappened` 固定模板；另覆盖：无 active 目标 → 空列表、目标创建不满完整周 → 空列表、本周永不出卡、`weeks` 参数越界取 8。另加措辞审计断言：全部分支的 `whatHappened` / `possibleWhy` / `tryNext` SHALL NOT 含「漏」「连续」「坚持」「加油」「失败」字样（基线 1.10）。运行确认全部因功能未实现而失败。（2026-12-05 修订：原列的 R3「同星期漏 2 天」分支经用户拍板整条删除——单周内恒不可触发；原 R2 举例「4 中 2」同样不可达（打卡 4 天必漏 3 天，先被 R1 抢占），改用「5 中 3 / 5 中 2」。实现按修订后口径完成。）
- [x] T2 实现（GREEN）：新增 `review` 包 `ReviewController`（`GET /api/home/review`）+ `ReviewService` + `ReviewResponse`（内嵌 `ReviewWeekView`，DTO 按 design 2.1 标注 `@Schema(requiredMode = REQUIRED)`）；取数只用 `CheckInRepository` 既有的 `findByGoalIdAndActualDateBetweenAndStatus`，**不改仓储接口**（基线 1.4：新增查询前先确认能否复用）。`mvn test` 中 `ReviewServiceTest` 全绿（含 T1 的措辞断言）。
- [x] T3 端点集成测试：`ReviewApiTest` 走随机端口真实请求（同既有 Controller 测试先例），断言 200 + 契约字段齐全 + 无目标空数组；全量 `mvn test` 绿。验收：接口异常信息不含堆栈泄漏，正常路径无写库行为（测试前后 `check_in` 行数不变）。

## 类型对齐（与后端同一次变更，硬规则）

- [x] T4 本地起后端 → `cd frontend && npm run gen:api`，确认 `api-schema.d.ts` 出现 `ReviewResponse` / `ReviewWeekView` 且字段与 design 2.1 一致，`npm run test` + `npm run build` 绿。验收：生成物 diff 仅新增这两个 schema，无既有 schema 变化。

## 前端

- [ ] T5 `reviewApi`（RED→GREEN）：`reviewApi.test.ts` 先断言 URL、成功解析、非 2xx 与网络异常抛「加载失败，请稍后重试」；再实现 `reviewApi.ts`（类型仅 `components['schemas'][*]` 别名）。测试绿。
- [ ] T6 `ReviewPage`（RED→GREEN）：`ReviewPage.test.tsx` 按交互矩阵逐行覆盖——P1 骨架（1 块、无文字）、P4 失败块 + P5「重试中…」禁用 + P7 重试仍失败、P3 空态文案与「去今日打卡」回调、P2 卡内 5 块结构（周区间行 + 三行块 + 翻阅行）、三行字段原样渲染（含 R5 两句形态，前端不拼接）、B1–B5 翻阅（N=1 不出按钮、翻到底「上一周」消失、「返回最新」仅 i>1 出现、切换不发二次请求）；另外断言页面文本不含「漏」字（1.10 对外措辞硬约束）；实现 `ReviewPage.tsx`（复用 `PanelCard` / `BlockSkeleton` / `BlockFallback` / `useRemoteData` / `Button`，仅 `text-label-sm` / `text-body-md`）。测试绿。
- [ ] T7 导航与 App 接线（RED→GREEN）：`App.test.tsx` 补断言：`BottomNav` 含「复盘」第 4 入口且非弱化、点击展示周报面板并选中（aria-current）、切到进度/目标不调 `getReview`；实现 `BottomNav.tsx`（`TabId` 加 `'review'`、`items` 加第 4 项）与 `App.tsx` review 分支（基线为 rework 后的 3 入口版）。全量前端测试 + 构建绿。

## 规格与收尾

- [x] T8 spec delta 校对（增量稿已在提案阶段落盘于本目录 `specs/`）：实现完成后逐项核对 delta 与实际行为一致——`weekly-review`（端点契约 / 周窗口 / 五条规则（R3 已删）/ 页面与三态 / 措辞约束）、`homepage-shell`（「底部导航切换面板」三个→四个 tab + 「图标底部导航」 4 入口）、`visual-theme`（「组件语言」去入口个数 + 「形状与阴影」Scenario）。验收：delta 中无「同伴」相关改动、无占位文案恢复、无未实现的 Scenario。

  > T8 执行结果（2026-12-05）：`weekly-review` delta 已随本次 R3 删除同步修订（去掉 R3 行、锚点退化 Scenario，优先级 Scenario 改为 R1/R4，补上 R2 可触发边界与「不出 `missed_clustered`、不读 `goal.anchor`」的守卫句），逐条对照实现与真机走查均一致；`homepage-shell` 两条（4 个可用 tab、无弱化）与 `visual-theme` 两条由走查截图 A1/B1 证实（导航 4 入口均为真实按钮、无占位文案、无横向滚动）。
- [x] T9 端到端冒烟：真实后端 + 前端，构造上上周与上周的打卡数据（含一条降级、一条补签、若干漏卡），逐态走查 P1–P7 与 B1–B5（至少覆盖：正常出卡、翻阅到底、空态、失败重试），验证三行内容与规则命中一致；冒烟后按 rework/进度页先例恢复种子态。验收：截图存档于本变更目录，数据库回到种子态（`check_in` / `goal` 行数与冒烟前一致）。

  > T9 执行结果（2026-12-05）：①正常出卡——四张卡分别命中 `low_attendance`（叠 R5 完成率 43%）/ `all_downgraded` / `mostly_backfill` / `steady`，倒序、本周不出卡、skipped 不计入、隔两天补记计为补签，均与 design 2.4 一致；②翻阅到底——最早一张无「查看上一周」、有「返回最新」，返回后回到首张；③空态——把目标创建日改为本周一后显示「还没有可复盘的完整一周」+「去今日打卡」；④失败重试——停后端后显示「加载失败，请稍后重试」+「重试」，重试不卡加载态，今日页各块独立降级不白屏。截图 16 张存本目录 `验收截图/`；冒烟数据（goal 501 + check_in 401–425）已全部删除，`goal` 回 3 行、`check_in` 回 4 行（与冒烟前一致）。
  >
  > **走查遗留事项**：
  > - **导航胶囊黑底黑字（已修，2026-12-05）**：真实鼠标点击激活「复盘」后，激活项文字与图标不可见（黑底黑字）。根因：`BottomNav.tsx` 激活分支为 `bg-ink text-on-ink ... hover:bg-ink`，而 shadcn `ghost` 变体自带 `hover:text-accent-foreground`，本主题 `--accent-foreground: var(--ink)`，`:hover` 特异性更高→悬停时字色被拉回墨色（脚本 `el.click()` 不产生 `:hover`，所以此前部分截图看着正常）。**TDD 修复**：先新建 `frontend/src/components/BottomNav.test.tsx`，RED = `expected '…' to contain 'hover:text-on-ink'`；GREEN = 激活分支补 `hover:text-on-ink`（单文件 2/2）；全量前端 **18 files / 182 tests 绿 + tsc & vite build 通过**；真机复验（指针停在激活项上）：字色 `rgb(255,255,255)` / 底色 `rgb(20,20,22)`，图标与文字可见（截图 F1/F2/F3）；其余三入口悬停无撞色。**注意**：`BottomNav.tsx` 与 `BottomNav.test.tsx` 两处在 **frontend worktree**（本次经用户口头授权后跨工作区写入），**合流时必须随对侧一并带走**；对侧工区根部曾遗留四个探测/日志垃圾文件（`.write-probe`、`.write-probe2`、`vitest-run.log`、`build-run.log`），对侧无法直接删除，已于 2026-12-05 用“挪回本侧再删”的方式清理完毕（已用 `git status` 复核，对侧工作区已无这些文件）。
  > - **桌面 1280 视口未覆盖**：自动环境视口锁定 454×672（`resizeTo` 被拦），本轮所有截图均为窄视口。该应用为 `max-w-120` 居中单列、无桌面断点分支，风险低，但按验收口径建议人工补拍一张 1280×900。
- [ ] T10 全量回归 + 代码审查：`mvn test` 与前端 `npm run test` / `build` 全绿；code-reviewer 过一遍 diff（对照本提案与 design，无越界实现）。

  > T10 前半已完成（2026-12-05，test-agent 对账 + 本侧复核）：
  > - **场景→测试映射**：三个 spec delta 文件的 Scenario 后端侧全部有测试对应（含 R3 删除守卫、零写入行数比对、边界值 3/2 与 1/2、措辞五词审计）；前端侧 7 个展示场景由对侧 `ReviewPage.test.tsx`（P1–P7、B1–B5）+ `App.test.tsx` + `BottomNav.test.tsx` 覆盖。
  > - **本次补写 3 个后端断言**（均为覆盖护栏，落地即绿，无 RED 证据，如实记录）：`ReviewApiTest.responseCarriesOnlyContractFieldsWithoutNumericLeak`（契约字段集恰为 6 个，`missedDays` 等内部量不得外泄）、`ReviewServiceTest.fullyMissedWeekReportsZeroDaysAndZeroRateOverlay`（整周 0 天打卡的三行文案）、`ReviewServiceTest.allDowngradedWinsOverMostlyBackfill`（R2 与 R4 同时成立时先出 R2，补齐原只有 R1>R4 的顺序缺口）。
  > - **回归**：后端 `mvn test` = **Tests run: 132 → 133, Failures: 0, BUILD SUCCESS**；前端（对侧目录）`npm run test` = **18 files / 182 tests 绿** + `npm run build` 通过。
  > - **发现的前端侧缺口（移交 frontend-agent，本侧无写权限）**：① `ReviewPage.test.tsx` 夹具仍用过时的 `ruleHit:'missed_clustered'` 与“集中在周三/绑到吃完早饭”文案（R3 已删、不读锚点，不影响通过但误导）；② 前端文案审计只断「漏」，未断「连续/坚持/加油/失败」（注意别误伤通用加载态文案「加载失败，请稍后重试」）；③ 「不出现占位入口」靠 svg==4 间接保证，未显式断同伴入口不存在；④ 未专项断 `ReviewPage` 套 `PanelCard` 白卡。
  > - **待办**：后半的 code-reviewer 过 diff 尚未执行，等用户验收后一并做。
- [ ] T11 归档（**待用户验收确认后才可执行**）：合入 specs（新建 `weekly-review/spec.md`；`homepage-shell` 替换两条 Requirement；`visual-theme` 替换两条 Requirement）、基线第 6 节追加 **v8**（同步 1.5 / 1.7；v6=契约文档、v7=1.5 补录 `GoalWarning`，均已占用）、AGENTS.md 目录地图里后端“五组业务接口”的描述同步为含复盘、目录移入 `archive/2026-12-XX-add-weekly-review-card/`。
