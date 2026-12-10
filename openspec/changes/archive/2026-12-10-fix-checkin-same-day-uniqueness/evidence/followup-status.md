# `add-repository-layer-tests` 遗留缺陷 2 的处置状态

来源：`openspec/changes/archive/2026-12-10-add-repository-layer-tests/evidence/findings-for-followup.md`（已归档，**按 `archive/README.md` 第 5 条「归档后的目录不再修改」保持只读**，故状态标注写在本文件，不改那份归档文件）。

本文件随 `fix-checkin-same-day-uniqueness` 归档，读者从本变更即可看到缺陷 2 的最终去向。

## 汇总

| 编号 | 原结论 | 本变更处置 | 状态 | 证据 |
| --- | --- | --- | --- | --- |
| 缺陷 2（中） | `check_in` 缺 `(goal_id, actual_date)` 唯一约束，同日两行时打卡主路径 500 且无法自愈 | T3 把普通索引 `idx_check_in_goal_date` 换成唯一索引 `uk_check_in_goal_date`；T5 给 `checkIn()` 加冲突兜底（并发重复打卡表现为幂等覆盖） | **已实现，待用户验收**（验收前不写「已解决」） | `t2-red.log`、`t3-alter-exec.log`、`db-snapshot-01-after-ddl.txt`、`t4-red.log`、`t5-green.log`、`t6-green.log` |

## 逐条说明

### 缺陷 2 — 已实现，待验收

原结论（归档文件 §汇总）：`check_in` 缺 `(goal_id, actual_date)` 唯一约束；同日两行时 `findByGoalIdAndActualDate` 抛 `IncorrectResultSizeDataAccessException`，而 `CheckInService.checkIn` 走的正是这个方法 → 一旦出现同日两行，打卡接口 500 且**无法自愈**。

原实测链路（归档文件 `evidence/t2-t4-first-run.log` 的 `OBS-T3-6` 段）：

```
同日两行（skipped id=9015, done id=9016）
→ findByGoalIdAndActualDate THREW IncorrectResultSizeDataAccessException:
  Query did not return a unique result: 2 results were returned
```

本变更终态实测（`evidence/t6-green.log` 的 `OBS-T6-6` 两行）：

```
OBS-T6-6| second row on same goal_id + actual_date -> could not execute statement [Duplicate entry '9464-2026-03-10' for key 'check_in.uk_check_in_goal_date'] ...
OBS-T6-6| rowCount after rejected insert       = 1
```

两个机制各自被治住：

- **库里有了唯一约束** → 同日第二行根本写不进去（`rowCount = 1`），「两行并存时查询会抛异常」这个形状从源头不再可达。
- **`checkIn()` 有了冲突兜底** → 即使并发撞上约束，也按 `homepage-checkin-action` 既有的「同日重复打卡覆盖该日记录，不重复计次」口径覆盖那一行并返回正常视图，不再把异常甩给用户。

原文件 §「观测用例的后续处置要求」要求「加约束的那次变更必须同步下线或改写该用例」——已执行：`observation6` 从「断言两行并存时查询抛异常」改写为「断言第二行被唯一约束拒绝 + `Optional` 查询稳定返回那唯一一行」，方法名与 javadoc 同步改写（见 T6）。

### 同一份归档文件里的其它三项

缺陷 1、可疑点 3 的舍入路径、缺陷 4 由 `fix-datetime-day-rollover` 处置，其状态标注见该变更归档目录内的 `evidence/followup-status.md`（其中缺陷 2 一行写的是「待该变更处理」，由本文件接续）。

## 为何不改归档文件

`openspec/changes/archive/README.md` 第 5 条：「**只读约束**：归档后的目录不再修改。如需推翻已归档的决策，走新的变更提案（必要时新增 ADR），而不是改写历史。」

`findings-for-followup.md` 位于已归档目录内，故保持原样；本文件承担「后续状态标注」职责，并随本变更一起归档。
