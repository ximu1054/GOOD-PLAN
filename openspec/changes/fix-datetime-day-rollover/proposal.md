# Proposal: fix-datetime-day-rollover

> 范围来源：变更 `add-repository-layer-tests` 真库用例实测出的 `evidence/findings-for-followup.md` 缺陷 1（高）与缺陷 4（中高），以及可疑点 3 中**未被排除**的那条舍入路径。用户 2026-12-10 明确「三个小毛病要修」，本变更治其中两个（提醒关不掉、当天打卡被算成补签／目标起始日后移），第三个（打卡表缺唯一约束）另见 `fix-checkin-same-day-uniqueness`。

## Why

库里四个时间列声明成 `DATETIME`（无小数秒），而写入用的是带亚秒的时刻。MySQL 8.4.9 对这种列**四舍五入而不是截断**（实测阈值 `.500`），叠加连接层的 UTC 换算后，**当天最后 0.5 秒写入的记录会被归到次日**。真库用例已经把这个链路跑出来过（`evidence/t2-t4-first-run.log` 的 `OBS-T4-2` 段）：

```
写入 2026-12-10T23:59:59.600 → 库内字面值 2026-12-10 16:00:00 → 读回 2026-12-11T00:00
现有「今天」窗口 [00:00:00, 23:59:59] → MISS；「次日」窗口 → HIT
```

由此产生三个用户可见后果（均已核对代码路径）：

1. **提醒重复推送、且"知道了"关不掉**。`NudgeService.findTodayNudge:122-125` 是当天去重与关闭本次提醒的唯一依据，窗口终点是 `today.atTime(23, 59, 59)`。那行提醒的读回值已属次日 → 当天去重认为"今天还没提醒过"（重复推送），`dismiss():98` 同样按"今天"查 → 点了没反应。
2. **当天正常打卡可能被标成补签**。`CheckInService.java:37-38` 把 `actual_date`（当天，DATE 列不换算）与 `recorded_at`（可能被舍入到次日）一起写入，`StatsService.isBackfilled:72-74` 与 `ReviewService.java:81` 都用「`recorded_at` 的日期晚于 `actual_date`」判补签 → 热力图那一格被标成补签格，`ReviewService.java:101-103` 还会据此对用户输出"本周有 N 天是事后补上的"（**事实陈述错误**）。而且**不可自愈**：`CheckInService.java:53-55` 拒绝补今天、`:59-61` 拒绝覆盖已有 done 行，被误标的行改不回来。
3. **目标起始日可能整体后移一天**。`GoalService.java:69` 写 `created_at`，`StatsService.java:47` / `ProgressService.java:50` / `ReviewService.java:52` / `NudgeService.java:131` / `AssistantService.java:291` 都取 `createdAt.toLocalDate()` 当起点。若创建时刻落在最后 0.5 秒，起点变成明天 → 当天那条打卡落在统计窗口之外，**从热力图与已打卡天数里彻底消失**；`CheckInService.java:56` 的"这天还没开始这个目标"守卫下界也一起后移。

现有 359 条测试一条也挡不住这件事：提醒的取数用例（`NudgeRepositoryTest.observation2`）刻意**刻画的是当前这个错行为**（javadoc 已写明修复时必须同步改它），补签那条（`CheckInRepositoryTest.observation5`）只验了**时区**日界（01:30），没验**舍入**日界（23:59:59.6）。

## What Changes

1. **四个时间列一并带上小数秒精度**：`schema.sql` 里 `goal.created_at`、`goal.archived_at`、`check_in.recorded_at`、`nudge.triggered_at` 由 `DATETIME` 改为 `DATETIME(6)`。这是根因修复，一次覆盖四列，不给"下一处写入忘了改"留机会。列类型变更**必须同时给出对已存在的本机库手工执行的 `ALTER TABLE` 语句**（`database.md §2` 强制），见 design §3。
2. **提醒的"当天"窗口改成半开区间**：`NudgeRepository` 的当天查询由 `Between [今天 00:00:00, 今天 23:59:59]` 改为 `>= 今天 00:00:00 且 < 明天 00:00:00`。理由：光改列精度仍会漏掉 `23:59:59.x` 这一批值（窗口终点截在整秒），而"今天"在语义上就是 `[今天零点, 明天零点)`。**补签判定口径（基线 1.4）一字不改**，只是让它拿到不再跨日的输入。
3. **两条先行的真库用例（必须先红）**：① 写入当天 `23:59:59.600` 的提醒/打卡，读回后日期必须仍是当天；② 用生产实际使用的当天窗口查这条提醒，必须命中。两条都用真库跑，改完 DDL 与窗口后才绿。
4. **同步更新那条刻画缺陷的用例**：`NudgeRepositoryTest.observation2` 从"记录 MISS 现状"改为"断言 HIT（回归护栏）"，javadoc 一并改写；`CheckInRepositoryTest.observation5` 补上**舍入日界**这一侧（原来只覆盖时区日界）。
5. **既有 3 条目标数据与 0 条打卡/提醒数据不受影响**：`ALTER ... MODIFY COLUMN` 只加小数位（存量值补 `.000000`），不改任何行内容。跑前跑后仍按变更二建立的快照纪律核对。

**明确不做（防范围膨胀）**

- **不给 `check_in` 加唯一约束、不改 `findByGoalIdAndActualDate`**：那是第三个毛病，属 `fix-checkin-same-day-uniqueness`。
- **不改写入侧代码去"截断纳秒"**（`now().withNano(0)`）：能治同样的症状，但要求 4 个写入点以及将来每个新写入点都记得截断，漏一处静默复现；且会永久丢掉亚秒精度（`OrderByCreatedAtAsc` 的并列打破依赖它）。取舍理由见 design §2。
- **不新增 `triggered_date` 这类派生日期列**：与 `database.md §6`「不存冗余派生字段，一律查询层计算」冲突。
- **不动 `serverTimezone=UTC` 连接配置**（`database.md §1` 明令），不动任何端点、DTO、字段、响应结构。
- **不去追"最后一微秒"这个残余概率**（见 design §5），只在规格里写明边界。

## Impact

**代码**

- `backend/src/main/resources/schema.sql`：四个列类型改为 `DATETIME(6)`。
- `backend/src/main/java/.../nudge/NudgeRepository.java`：当天查询方法改名（`Between` → `GreaterThanEqual` + `LessThan`）。
- `backend/src/main/java/.../nudge/NudgeService.java:122-125`：窗口参数改为半开区间。
- 测试：`NudgeRepositoryTest`（用例 1 调用点 + observation2 翻转）、`NudgeServiceTest:78`（mock 打桩方法名）、`CheckInRepositoryTest`（observation5 扩一条舍入日界）、新增精度日界用例；`GoalRepositoryTest` 视需要补 `created_at` 亚秒往返断言。
- **不改**：`CheckInService`、`StatsService`、`ProgressService`、`ReviewService`、`GoalService`、`AssistantService`、任何 DTO / Controller / 前端代码。

**已存在的库**：需手工执行 3 条 `ALTER TABLE`（design §3 原文给出），执行后重启确认列精度已生效。不引入迁移工具（2026-12-04 拍板）。

**specs 增量**（随本变更归档时合入）

- `homepage-nudge-card`：MODIFY Requirement「干预端点与当天去重」，把"当天"定义为半开区间，并新增 Scenario「当天最后一秒的提醒仍属当天」。
- `backend-repository-semantics`：新增 Scenario「日界时刻的归属由列精度钉住」（该能力由变更二建立，故**本变更以变更二先归档为前置**）。
- 不动 `homepage-checkin-action` / `homepage-progress-summary` / `weekly-review`：补签口径与文案规则均未变，本变更只是修掉喂给它们的错误输入。

**共享契约基线**：不动（零新端点、零新字段、零口径变化）。

**前端与类型链**：`GoalView.createdAt` 的 JSON 值今后可能带小数秒（如 `2026-12-10T09:30:00.123456`）。已核对：前端唯一消费点 `GoalsTab.tsx:33 formatMonthDay` 只取字符串前 10 位（日期部分），不受影响；`api-schema.d.ts` 里该字段仍是 `Format: date-time` 的 `string`，故 `npm run gen:api` 应无 diff（以哈希举证）。

**破坏性**：无。存量行的时间值逐字保留；接口字段与状态码不变。

**前置依赖**：① 变更二（`add-repository-layer-tests`）先验收归档，本变更要用它的真库用例基建与规格家；② 与 `fix-checkin-same-day-uniqueness` 无逻辑依赖，但两者都会改 `schema.sql` 和 `CheckInRepositoryTest.java`，**必须串行执行，先本变更后那个**。
