# T2–T4 场景覆盖映射与观测记录

本文件是 `add-repository-layer-tests` 的 T2/T3/T4 证据，对应 design §6 的 **Scenario 7（查询语义被真跑）**。
测试类清单（三类注解与属性完全相同，无 `@MockitoBean`）：

| 文件 | 用例数 | SHA256（还原后终态） |
| --- | --- | --- |
| `backend/src/test/java/com/kuajing/backend/goal/GoalRepositoryTest.java` | 3 | `D55789C09139479F48197726F37FBBE7C1B453E7764279ADA572C8FDE34FD29B` |
| `backend/src/test/java/com/kuajing/backend/checkin/CheckInRepositoryTest.java` | 6 | `D5925B8164F2DF26421F940D200D20009D1AFD55B7E34DBCF06B2AD8AE85E3AD` |
| `backend/src/test/java/com/kuajing/backend/nudge/NudgeRepositoryTest.java` | 3 | `810C9330626B5540CB37E9808E812AEDE8460D280488D4F5D856E1BDC2A19BE4` |
| `backend/src/test/java/com/kuajing/backend/RepoTestFixtures.java`（共用造数工厂） | — | 见 T5 报告 |
| **合计** | **12** | |

三类共同的类级注解（逐字一致，故共享同一 Spring 上下文，实测见 T10 报告）：

```java
@NoVendorKeysSpringBootTest
@TestPropertySource(properties = "spring.jpa.hibernate.ddl-auto=validate")
@Transactional
```

首轮全绿日志：`evidence/t2-t4-first-run.log`（`Tests run: 12, Failures: 0, Errors: 0, Skipped: 0` / `BUILD SUCCESS`）。

---

## 1. Scenario 7 覆盖映射：7 个查询方法 × 真库用例

design §3 列了 7 个查询。**逐条对应如下，7/7 全覆盖，无 mock。**

| # | 查询方法 | 要钉的语义（design §3） | 测试方法 | 状态 |
| --- | --- | --- | --- | --- |
| 1 | `GoalRepository.findFirstByUserIdAndStatusOrderByCreatedAtAsc` | 多条 active 取创建**最早**；archived 不参与；别的 `user_id` 不串味 | `GoalRepositoryTest.findFirstByCreatedAtAsc_picksEarliestCreatedActiveAndIgnoresArchived`<br>`GoalRepositoryTest.findFirstByCreatedAtAsc_doesNotLeakAcrossUserIds` | ✅ 覆盖（2 条） |
| 2 | `GoalRepository.findByUserIdAndStatusOrderByArchivedAtDesc` | 归档列表按 `archived_at` 倒序；active 不混入 | `GoalRepositoryTest.findByArchivedAtDesc_returnsArchivedOnlyInDescendingOrder` | ✅ 覆盖 |
| 3 | `CheckInRepository.findByGoalIdAndActualDateAndStatus` | 只认当天+指定状态；相邻日不误命中；跨目标隔离 | `CheckInRepositoryTest.findByDateAndStatus_matchesOnlyThatDateAndThatStatus`<br>`CheckInRepositoryTest.queriesAreIsolatedByGoalId` | ✅ 覆盖（2 条） |
| 4 | `CheckInRepository.findByGoalIdAndActualDate` | 单行能取到；**同日两行的真实行为先观测再定契约** | `CheckInRepositoryTest.observation6_sameGoalAndDateTwoRows_behaviourOfFindByGoalIdAndActualDateIsRecorded` | ✅ 覆盖（观测型，结论见 §3.3） |
| 5 | `CheckInRepository.findByGoalIdAndActualDateBetweenAndStatus` | `BETWEEN` **两端都含**；状态过滤生效 | `CheckInRepositoryTest.betweenAndStatus_includesBothEndpointsAndExcludesSkipped` | ✅ 覆盖 |
| 6 | `CheckInRepository.findFirstByGoalIdAndStatusOrderByActualDateDesc` | 取实际日期最近一条而非 id 最大一条；更晚日期但状态不同时不命中 | `CheckInRepositoryTest.findFirstByActualDateDesc_sortsByActualDateNotById` | ✅ 覆盖 |
| 7 | `NudgeRepository.findFirstByGoalIdAndTriggeredAtBetweenOrderByIdDesc` | 窗口 `[00:00:00, 23:59:59]` 与 `DATETIME(0)` 舍入的交互；同日多条取 id 最大 | `NudgeRepositoryTest.findFirstByTriggeredAtBetweenOrderByIdDesc_picksLargestIdInsideWindow`<br>`NudgeRepositoryTest.observation2_nudgeAtLastSecondOfDay_isRecordedAgainstServiceWindow` | ✅ 覆盖（2 条） |

附带覆盖（非 7 个查询之一，但 tasks.md T4 第 3 条要求）：

| 目标 | 测试方法 | 状态 |
| --- | --- | --- |
| `UserSettings.nudgeEnabled` 列映射（此前无任何测试经过） | `NudgeRepositoryTest.userSettingsNudgeEnabled_columnMappingReadsAndWrites` | ✅ 覆盖（写法偏离 tasks 字面，见 §4 偏离 3） |

### 关键用例设计要点（为什么这些断言不是恒绿桩）

- **Goal 用例 1**：archived 那条的 `created_at` 刻意设为**全场最早**。若状态过滤失效或排序方向反了，取到的就是 archived 行或最晚行 → 必红。一条用例同时钉住"取最早 active"与"状态过滤不漏"。
- **Goal 用例 2**：用另一个 `user_id` 造一条**更早**的 active，并正反各查一次。若 WHERE 少了 `user_id`，两次都会取错 → 必红。
- **Goal 用例 3**：`containsExactly("archived-later", "archived-earlier")`——顺序写反即红，active 混入即长度不符。
- **CheckIn 用例 1**：窗口 `[BASE, BASE+3]`，另加"只含起点日"与"只含终点日"两个单日窗各 `hasSize(1)`，以及 skipped 单日窗 `isEmpty`。`BETWEEN` 若退化成半开区间，单日窗断言立刻红。
- **CheckIn 用例 4**：**先插晚日期拿小 id，再插早日期拿大 id**，另加一条日期最晚但状态为 skipped 的行。这样"id 最大"与"日期最近"指向不同的行，排序键被钉死；`OrderByActualDateDesc` 若被写成 `OrderByIdDesc` 必红。
- **Nudge 用例 1**：同日三条的 `triggered_at` 刻意按 18:00 → 09:00 → 12:00 顺序插入，使 **id 最大者不是当天最晚触发者**，从而区分 `OrderByIdDesc` 与 `OrderByTriggeredAtDesc`；窗口外两侧各一条且 id 更大（次日 08:00、前一日 23:59:59），若窗口失效会取到窗口外的大 id 行 → 必红。

---

## 2. 观测点一：`DATETIME(0)` 舍入越界（tasks T4 用例 2 / design §4.1）

`NudgeService.java:122-125` 的当天去重窗口逐字为：

```java
return nudgeRepository.findFirstByGoalIdAndTriggeredAtBetweenOrderByIdDesc(goalId, today.atStartOfDay(),
        today.atTime(23, 59, 59));
```

测试内 `findWithServiceWindow(goalId, today)` 照抄同一窗口，未做任何"改良"。

### 实测原文（`evidence/t2-t4-first-run.log`）

```
OBS-T4-2| triggered_at (JPA written)   = 2026-12-10T23:59:59.600
OBS-T4-2| triggered_at (DB literal)    = 2026-12-10 16:00:00
OBS-T4-2| triggered_at (JdbcTemplate)  = 2026-12-10T16:00
OBS-T4-2| triggered_at (JPA readBack)  = 2026-12-11T00:00
OBS-T4-2| serviceWindow=[today 00:00:00, today 23:59:59] hit = MISS
OBS-T4-2| nextDayWindow hit = HIT id=15 triggeredAt=2026-12-11T00:00
```

### 结论：**确认为缺陷（当天去重会失效）**

四个环节逐一读通：

1. JPA 写入值 `2026-12-10T23:59:59.600`（本地，UTC+8）。
2. 库内字面值 `2026-12-10 16:00:00`——`serverTimezone=UTC` 使本地值 −8h 入库（23:59:59.6 − 8h = 15:59:59.6），随后 `DATETIME(0)` 把 `.6` **四舍五入进位到 16:00:00**（不是截断为 15:59:59）。
3. JdbcTemplate（`getObject`）读出 `2026-12-10T16:00`，即库内 UTC 字面值。
4. JPA 读回 `2026-12-11T00:00`——+8h 还原后**跨到了次日零点**。

因此按 `NudgeService` 现有窗口 `[今天 00:00:00, 今天 23:59:59]` 查询 → **MISS**；按次日窗口查询 → **HIT**。

**用户可见后果**：在跨零点前那不足 1 秒的区间内产生的提醒，会被记到"次日"，导致当天去重失效——同一目标当天可能**重复推送提醒**，且用户点"知道了"也关不掉（因为关闭/去重逻辑查的是"今天"，而那行的 `triggered_at` 已落在明天）。

**本变更不改窗口、不改表结构**（tasks T4 验收明令）。已写入 `findings-for-followup.md` 交控制方另立 `fix-*` 变更。候选修法（design §4.1 已列，均涉表结构或语义，须走 `database.md §2` 的 `ALTER` 流程）：窗口终点改 `23:59:59.999999999`，或列改 `DATETIME(6)`。

### 该用例的断言性质声明

`observation2_...` 的断言是**刻画实测行为**（`serviceWindow` 未命中、`nextDayWindow` 命中、库内字面值等于 UTC 进位值），不是规格认定的契约。测试类 javadoc 中已显式写明：若后续另立 fix 变更修好窗口，**该用例必须同步更新**。这是为了避免"把缺陷固化成契约"（tasks T11 审查重点 ②）。

---

## 3. 观测点二：时区往返是否对称（tasks T3 用例 5 / design §4.3）

用**固定时刻**造数（未用 `now()` 参与断言，避免跨零点抖动）：`actual_date = 今天`、`recorded_at = 今天 01:30`（本地凌晨，跨 UTC 日界）。

### 实测原文（`evidence/t2-t4-first-run.log`）

```
OBS-T3-5| actual_date (JPA written)  = 2026-12-10
OBS-T3-5| recorded_at (JPA written)  = 2026-12-10T01:30
OBS-T3-5| actual_date (DB literal)   = 2026-12-10
OBS-T3-5| recorded_at (DB literal)   = 2026-12-09 17:30:00
OBS-T3-5| recorded_at (JPA readBack) = 2026-12-10T01:30
OBS-T3-5| readBack.actualDate        = 2026-12-10
OBS-T3-5| baseline-1.4 backfill      = false
```

### 结论：**JPA 路径上不是缺陷——当天凌晨打卡没有被误判成补签**

三个值对照：

| 环节 | 值 | 说明 |
| --- | --- | --- |
| JPA 写入 | `2026-12-10T01:30` | 本地（UTC+8） |
| 库内字面值 | `2026-12-09 17:30:00` | UTC，**日期落到了前一天**（01:30 − 8h） |
| JPA 读回 | `2026-12-10T01:30` | 与写入**逐字相同** → 往返对称 |

`actual_date` 库内字面值 `2026-12-10`（`DATE` 类型无时区，不参与换算）。

按 `shared-contract-baseline.md` §1.4 口径（`recorded_at` 的日期**晚于** `actual_date` 才算补签）判定：`2026-12-10` 不晚于 `2026-12-10` → `backfill = false`。**"当天正常打卡被判成补签"这一可疑点排除。**

### 两条次生事实（非缺陷，但需备案）

1. **绕过 JPA 直读库会看到"前一天"**。库内字面值是 `2026-12-09 17:30:00`，任何直接对 `check_in.recorded_at` 写原生 SQL、或用非 JDBC 工具（mysql 客户端、报表、DBA 排查）比对日期的场景，都会把这条"12-10 凌晨 01:30 的打卡"看成 12-09 的记录。这不是 JPA 路径的问题，但**任何将来的原生 SQL 统计都必须显式做时区换算**，否则日期归属会错一天。
2. **同一列存在两种读法，相差 8 小时**：`JdbcTemplate.queryForObject(..., LocalDateTime.class)` 走 `ResultSet.getObject` 拿到**库内 UTC 字面值**（`2026-12-09T17:30`），Hibernate 走 `getTimestamp` 拿到**换算回本地的值**（`2026-12-10T01:30`）。因此**今后写取数测试时，"库内字面值"必须用 JdbcTemplate 读、"JPA 读回值"必须先 `entityManager.flush(); entityManager.clear();` 再 `findById`**——否则会命中 JPA 一级缓存拿到同一受管实例，读数与写入值完全相同（含纳秒），看似"往返一致"实则根本没查库。T1 探针首轮就踩过这个坑并自我纠正，记录见 `t1-probe-report.md`。

---

## 4. 额外观测：同日两行 `check_in`（design §4.2，tasks.md 未列）

tasks.md T3 只给了 5 条用例，**完全没有 `findByGoalIdAndActualDate` 的用例**；而 design §6 Scenario 7 要求 7 个查询方法每个都有至少一条真库用例。故按 design §4.2 补写观测用例 6，不预设结论（try/catch 记录 `RETURNED` / `EMPTY` / `THREW` 三种可能，只断言前置事实"两行确实存在"）。

### 实测原文

```
OBS-T3-6| findByGoalIdAndActualDate with 2 rows (skipped id=9015, done id=9016) -> THREW org.springframework.dao.IncorrectResultSizeDataAccessException: Query did not return a unique result: 2 results were returned
OBS-T3-6| CheckInService.checkIn 走的正是这个方法（不带状态过滤、期望一行）
```

### 结论：**命中 design §4.2 预判的"若抛异常"分支，属真实缺陷**

`CheckInService.java:34` 走的正是这个方法：

```java
checkInRepository.findByGoalIdAndActualDate(goal.getId(), LocalDate.now()).orElseGet(CheckIn::new);
```

而 `schema.sql` 的 `check_in` 表**没有 `(goal_id, actual_date)` 唯一约束**。因此一旦同目标同日出现两行（例如并发打卡、或任何历史数据修复脚本重复插入），打卡主路径会抛 `IncorrectResultSizeDataAccessException` → 接口 500。

**本变更不加约束、不改查询**（design §1 非目标明令"不给 `check_in` 加唯一约束"）。已写入 `findings-for-followup.md`，定夺方向由控制方决定（加唯一约束 vs 查询带状态过滤 vs 改返回 `List`）。

> 注意：这与 design §5 的说明互相印证——`validate` **抓不到**唯一约束缺失（它只核对表/列存在性与基本类型），所以"是否真的有唯一约束"只能靠这条用例，二者不互相替代。

---

## 5. 附：`user_settings.nudge_enabled` 列映射（tasks T4 第 3 条）

### 实测原文

```
OBS-T4-3| user_settings(id=1).nudge_enabled read-only = true
OBS-T4-3| inserted user_settings id = 2
OBS-T4-3| nudge_enabled (DB literal)  = 0
OBS-T4-3| nudge_enabled (JPA readBack)= false
```

结论：`UserSettings.nudgeEnabled` ↔ `user_settings.nudge_enabled` 的映射**读写双向都成立**（写入 `false` → 库内 `0` → JPA 读回 `false`）。

**写法偏离 tasks 字面，理由见 `deviations-and-gaps.md` 偏离 3**：tasks 原文要求"断言 `user_settings(id=1)` 的 `nudge_enabled` 能写入并读回"，但 `id=1` 是 `data.sql` 种下的既有业务行，对该表单行表而言"写入"只能是 `UPDATE`，与本变更硬性边界"禁止 UPDATE 任何既有行"直接冲突（且 `data.sql` 用的是 `INSERT IGNORE`，一旦被改就无法自动恢复）。故改为：**`id=1` 只读验证映射读向**，**可写性用 `SELECT COALESCE(MAX(id),0)+1` 现算 id 后 INSERT 一条新行验证**，同样在事务内回滚。映射校验的目的（该列此前无任何测试经过）已达成。

---

## 6. 未覆盖项（如实报缺口，不用其它用例冒充）

| 项 | 出处 | 为什么没覆盖 |
| --- | --- | --- |
| `archived_at` 为空（NULL）时 `OrderByArchivedAtDesc` 的排序落点 | proposal「What Changes」第 2 条 | tasks.md T2 的三条用例**未列**该项；且 `GoalService.archive()` 总是同时设置 `status` 与 `archived_at`，该形状在生产路径**不可达**。按 tasks.md（验收权威）+ YAGNI 未造此数据。已作为缺口回报，由控制方决定是否补。 |

MySQL 对 `ORDER BY ... DESC` 中 NULL 的处理是"NULL 排最后"（升序时排最前），但这属数据库常识而非本项目已确认的契约，**未经实测不得写成断言**。
