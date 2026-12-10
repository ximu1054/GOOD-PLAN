# `add-repository-layer-tests` 遗留缺陷的处置状态

来源：`openspec/changes/archive/2026-12-10-add-repository-layer-tests/evidence/findings-for-followup.md`（已归档，**按 `archive/README.md` 第 5 条「归档后的目录不再修改」保持只读**，故状态标注写在本文件，不改那份归档文件）。

本文件随 `fix-datetime-day-rollover` 归档，读者从本变更即可看到那四项的最终去向。

## 汇总

| 编号 | 原结论 | 本变更处置 | 状态 | 证据 |
| --- | --- | --- | --- | --- |
| 缺陷 1（高） | `DATETIME(0)` 四舍五入使当天最后 0.5 秒写入落到次日 → nudge 当天去重窗口失效、「知道了」关不掉 | 四个时间列改 `DATETIME(6)`（T3）+ 当天窗口改半开区间 `[今天零点, 明天零点)`（T5） | **已修** | `t2-t4-red.log`、`t3-alter-exec.log`、`db-snapshot-01-after-ddl.txt`、`t3-green.log`、`t5-t6-green.log`、`t7-m1-red.log` / `t7-m2-red.log` |
| 缺陷 2（中） | `check_in` 缺 `(goal_id, actual_date)` 唯一约束，打卡主路径可 500 | **不在本变更范围**；由 `fix-checkin-same-day-uniqueness` 处理（已立项，三件套已写） | **待该变更处理** | 该变更目录 |
| 可疑点 3（部分排除） | 时区往返已排除；同一症状可经 `DATETIME(0)` 舍入在 `recorded_at` / `created_at` 上重现 | 舍入路径已由列精度修复；`CheckInRepositoryTest` 补了舍入日界用例 | **舍入路径已修**（时区路径本就已排除） | `t5-t6-green.log`、`t7-m5-red.log` |
| 缺陷 4（中高） | `goal.created_at` 跳日舍入可让当天打卡从热力图与 `checkedDays` 里消失 | `goal.created_at` 已改 `DATETIME(6)`；`GoalRepositoryTest` 补了起始日用例 | **已修** | `db-snapshot-01-after-ddl.txt`、`t5-t6-green.log`、`t7-m6-red.log` |

## 逐条说明

### 缺陷 1 — 已修

原实测链路（归档文件 §「实测链路」）：

```
OBS-T4-2| triggered_at (JPA written)   = 2026-12-10T23:59:59.600
OBS-T4-2| triggered_at (DB literal)    = 2026-12-10 16:00:00
OBS-T4-2| triggered_at (JPA readBack)  = 2026-12-11T00:00
OBS-T4-2| serviceWindow=[today 00:00:00, today 23:59:59] hit = MISS
```

本变更终态实测（`RED-T2` 四行取自 `t7-m8-restored-green.log`，`OBS-T4-2` 两行取自 `t7-final-green.log`；`t5-t6-green.log` 里是同一组读数的首次留档）：

```
RED-T2| triggered_at (JPA written)   = 2026-12-10T23:59:59.600
RED-T2| triggered_at (DB literal)    = 2026-12-10 15:59:59.600000
RED-T2| triggered_at (JPA readBack)  = 2026-12-10T23:59:59.600
OBS-T4-2| todayWindow=[today 00:00:00, tomorrow 00:00:00) hit = HIT
OBS-T4-2| nextDayWindow=[tomorrow 00:00:00, dayAfter 00:00:00) hit = MISS
```

两个机制各自被治住：列有了小数秒 → 不再进位；窗口取半开 → 当天最后一秒内的时刻在窗口内。原文件 §「候选修法」里的方案 B 被采纳，方案 A 的风险提示（只放宽终点无效，因为入库值已跨日）已由本变更的 RED 阶段实测证实——T2 的 RED 原文 `expected: 2026-12-10 but was: 2026-12-11` 正是「入库值已跨日」的直接证据。

原文件 §「观测用例的后续处置要求」要求「一旦另立变更修好窗口，该用例必须同步更新」——已执行：`observation2_...` 从「断言 MISS 的现状记录」改为「断言 HIT 的回归护栏」，方法名与四个读数留档保留，javadoc 与类注释同步改写（见 T6）。

### 缺陷 2 — 不在本变更范围

按用户确认的拆分（先时间、后一天一条），缺陷 2 归 `fix-checkin-same-day-uniqueness`，本变更 `design §1` 非目标已写明「不给 `check_in` 加约束（另一变更）」。本变更对该表只改了 `recorded_at` 的列精度，**未动索引与约束**（T8 快照已核对索引 22 行与 T1 逐字一致）。

### 可疑点 3 的舍入路径 — 已修

原文件 §「⚠️ 但同一症状可从舍入这条路重现」列出的链路（`StatsService.isBackfilled()` / `ReviewService` 的 `mostly_backfill` / `goal.created_at` 起始日后移）根因都是同一个列精度。本变更把四列一并改 `DATETIME(6)`，并按 T6 在 `CheckInRepositoryTest` 补了 `todayCheckInAtLastHalfSecondOfDay_isNotJudgedAsBackfill`（断言基线 1.4 下当天最后一秒打卡**不**被判补签），在 `GoalRepositoryTest` 补了 `createdAtAtLastHalfSecondOfDay_readBackStaysOnSameDay`。

**本变更未改补签判定口径**（`StatsService` / `ReviewService` 一行未动）——它们的输入变干净了，判定本身是对的。

### 缺陷 4 — 已修

与缺陷 1 同源同修法（列改 `DATETIME(6)` 一次覆盖四列），已由同一次 ALTER 解决；`GoalRepositoryTest` 的起始日用例为回归护栏。

## 原文件里仍然有效的部分（不因本变更而过期）

- §「本变更为何不修」的各条说明（属那份变更自身的执行边界）。
- §「但留下两条必须备案的次生事实」两条：绕过程序直读库日期会错一天、同一列两种读法相差 8 小时——已按用户授权写进 `.qoder/rules/database.md §7`「查数据的三条硬注意事项」。
- §「汇总」表格里缺陷 2 的状态（待另立变更）——已由 `fix-checkin-same-day-uniqueness` 立项承接。

## 为何不改归档文件

`openspec/changes/archive/README.md` 第 5 条：「**只读约束**：归档后的目录不再修改。如需推翻已归档的决策，走新的变更提案（必要时新增 ADR），而不是改写历史。」

`findings-for-followup.md` 位于已归档目录内，故保持原样；本文件承担「后续状态标注」职责，并随本变更一起归档。
