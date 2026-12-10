# 本变更暴露的真实缺陷（只报告、不修）

依据用户指令第 6 条与 tasks T3/T4 验收："发现真实缺陷只报告、不修"、"不在本变更改判定逻辑/改窗口/改表结构"。
以下 **3 个确认缺陷 + 1 个部分排除的可疑点**，均附实测原文与复现用例，交控制方另立变更处理。（本轮已经 T11 审查纠正：原稿把可疑点 3 写成"已排除"，属过度推广，现拆出第 4 项。）

复现方式：`cd backend; mvn -Dtest=CheckInRepositoryTest,NudgeRepositoryTest test`（多类用**逗号**分隔，surefire 3.5.3 不认 `+`）。

---

## 缺陷 1（高优先级）：`DATETIME(0)` 四舍五入使跳日写入落到次日（已确认：nudge 当天去重窗口失效；同机制在另两列未覆盖）

| 项 | 内容 |
| --- | --- |
| 严重度 | **高**——影响用户可见行为（重复推送提醒 + "知道了"关不掉） |
| 归属 | **后端**（根因在 schema 列类型，不只在某一处 Service） |
| 触发条件 | 写入时刻落在**当天最后 0.5 秒**（本地 `23:59:59.500`–`.999`）。实测阈值是 `.500`：`CAST('…23:59:59.499999' AS DATETIME)` = `23:59:59`，而 `.500000` 与 `.600000` 均 = **次日 `00:00:00`** |
| 涉及代码 | **已确认**：`NudgeService.java:122-125`（窗口终点 `today.atTime(23, 59, 59)`）+ `nudge.triggered_at`。**同机制但未覆盖**：`check_in.recorded_at`（`CheckInService.java:38` 写 `LocalDateTime.now()`）、`goal.created_at` 与 `goal.archived_at`（`GoalService.java:69`/`:81`）——`schema.sql` 里四个 `DATETIME` 列全受同一舍入规则影响 |
| 复现用例 | `NudgeRepositoryTest.observation2_nudgeAtLastSecondOfDay_isRecordedAgainstServiceWindow` |
| 实测日志 | `evidence/t2-t4-first-run.log`（`OBS-T4-2` 段） |

### 实测链路

```
OBS-T4-2| triggered_at (JPA written)   = 2026-12-10T23:59:59.600
OBS-T4-2| triggered_at (DB literal)    = 2026-12-10 16:00:00
OBS-T4-2| triggered_at (JdbcTemplate)  = 2026-12-10T16:00
OBS-T4-2| triggered_at (JPA readBack)  = 2026-12-11T00:00
OBS-T4-2| serviceWindow=[today 00:00:00, today 23:59:59] hit = MISS
OBS-T4-2| nextDayWindow hit = HIT id=15 triggeredAt=2026-12-11T00:00
```

两个独立机制叠加：

1. `serverTimezone=UTC` → 本地 `23:59:59.600` 入库为 UTC `15:59:59.600`；
2. MySQL 8.4.9 的 `DATETIME(0)` 对小数秒是**四舍五入（round-half-up）而非截断** → 库内变成 `16:00:00`；
3. JPA 读回 +8h → `2026-12-11T00:00`，**日期跨到了次日**。

于是 `NudgeService.findTodayNudge(goalId, today)` 的窗口 `[今天 00:00:00, 今天 23:59:59]` **查不到这行**（MISS），而次日窗口能查到（HIT）。

### 用户可见后果

- **当天去重失效**：同一目标当天可能收到**重复提醒**（`findTodayNudge` 返回 empty，Service 认为"今天还没提醒过"）。
- **"知道了"关不掉**：关闭/已读逻辑同样按"今天"查，那行 `triggered_at` 已在"明天"，操作不生效。
- 数据上表现为：一条逻辑上属于 12-10 的提醒，在库里/在 JPA 读回后归属 12-11。

### 候选修法（design §4.1 已列，**均须另立变更**，其中涉表结构的要走 `database.md §2` 的 `ALTER` 流程）

| 方案 | 代价 | 备注 |
| --- | --- | --- |
| A. 窗口终点改为 `today.atTime(23,59,59,999_999_999)` 或 `LocalTime.MAX` | 只改 Service，零 DDL | **最小改动**。但需先确认：终点变大后，`BETWEEN` 比较是否会因列精度为 0 而仍然漏（列里存的是 `16:00:00`，换算回本地是次日 `00:00`，**改终点并不能把它拉回今天的窗口**）→ 该方案对本例**可能无效**，须实测 |
| B. `nudge.triggered_at` 改 `DATETIME(6)` | 需 `ALTER TABLE` | 保留小数秒，`.600` 不再进位，从根上消除舍入越界 |
| C. 去重不再依赖时间窗口，改用"日期列"（如新增 `triggered_date DATE`）或按 `id` + 业务日判定 | 需 `ALTER TABLE` + 改 Service | 语义最稳，但改动面最大 |

**注意方案 A 的风险**：本缺陷的根因是**入库值已经跨日**，不只是"窗口边界差 0.5 秒"。仅放宽窗口终点未必能覆盖，因为那行的读回值是**次日 00:00:00**，落在今天窗口之外一整天。建议另立变更时**先用真库用例验证候选方案确实能命中**，再改生产代码。

**方案 B 的额外价值（T11 审查后补记）**：把列类型改为 `DATETIME(6)` **一次覆盖 `schema.sql` 里全部四个 `DATETIME` 列**（`goal.created_at` / `goal.archived_at` / `check_in.recorded_at` / `nudge.triggered_at`），而不只修 nudge 一个症状；若走方案 A 或 C，则剩下三列的同形风险仍然存在，必须分开评估。

### 本变更为何不修

tasks T4 验收原文："若为'不命中'，写入本变更目录的观测记录并在 T12 前回报，**不在本变更改窗口或改表结构**。"已按此执行。

### 观测用例的后续处置要求

`observation2_...` 当前的断言是**刻画现状**（`serviceWindow` MISS / `nextDayWindow` HIT / 库内字面值 = UTC 进位值）。测试类 javadoc 已写明：**一旦另立变更修好窗口，该用例必须同步更新**，否则它会反过来阻止修复。这一点请 T11 审查者重点核对（tasks T11 审查重点 ②：观测类用例是否被偷偷写成"固化现状"）。

---

## 缺陷 2（中优先级）：`check_in` 缺 `(goal_id, actual_date)` 唯一约束，打卡主路径存在 500 的形状

| 项 | 内容 |
| --- | --- |
| 严重度 | **中**——需要先出现同日两行才触发；一旦出现，打卡接口直接 500 |
| 归属 | **后端**（schema + Service/Repository 查询形状） |
| 触发条件 | 同一 `goal_id` + 同一 `actual_date` 存在 ≥ 2 行 `check_in`（并发打卡、历史数据修复脚本重复插入、或任何绕过 Service 的写入） |
| 涉及代码 | `CheckInService.java:34`、`CheckInRepository.findByGoalIdAndActualDate`（返回 `Optional`）、`schema.sql` 中 `check_in` 表定义 |
| 复现用例 | `CheckInRepositoryTest.observation6_sameGoalAndDateTwoRows_behaviourOfFindByGoalIdAndActualDateIsRecorded` |
| 实测日志 | `evidence/t2-t4-first-run.log`（`OBS-T3-6` 段） |

### 实测原文

```
OBS-T3-6| findByGoalIdAndActualDate with 2 rows (skipped id=9015, done id=9016) -> THREW org.springframework.dao.IncorrectResultSizeDataAccessException: Query did not return a unique result: 2 results were returned
OBS-T3-6| CheckInService.checkIn 走的正是这个方法（不带状态过滤、期望一行）
```

### 为什么这是真问题

`CheckInService.checkIn` 第 34 行：

```java
checkInRepository.findByGoalIdAndActualDate(goal.getId(), LocalDate.now()).orElseGet(CheckIn::new);
```

该方法返回 `Optional<CheckIn>`。Spring Data 对返回 `Optional` 的派生查询，**命中多行时抛 `IncorrectResultSizeDataAccessException`**（不是取第一行，也不是返回 empty）。而 `schema.sql` 的 `check_in` 表**没有 `(goal_id, actual_date)` 唯一约束**，数据库层面允许同日多行共存。

因此"打卡"这条**主路径**存在一个未受保护的形状：只要库里出现同日两行，用户点打卡就 500，且**无法自愈**（再次打卡仍然 500）。

### 与 `validate` 的关系（重要）

design §5 已预判：`ddl-auto=validate` **抓不到**索引与唯一约束（它只核对表存在、列存在、基本类型兼容）。所以"是否真的有唯一约束"这件事**只能靠这条用例**，T6 的映射校验不能替代它。本次两者都做了，结论互补：映射层无不一致（T1/T6），但约束层缺失（本条）。

### 候选修法（**均须另立变更**）

| 方案 | 代价 | 备注 |
| --- | --- | --- |
| A. `schema.sql` 加 `UNIQUE KEY (goal_id, actual_date)` | 需 `ALTER TABLE`；**且必须先清理既有重复行**（当前 `check_in` 为 0 行，是加约束的最佳时机） | 从数据层根绝。但要注意 `database.md §6` 的"断签不清空"底线——加约束本身不删数据，安全 |
| B. `CheckInService` 改用带状态过滤的查询，或改返回 `List` 后自行取一条 | 只改 Java，零 DDL | 容忍脏数据，但"同日两行"仍是未定义状态，属治标 |
| C. A + B 同时做 | 最大 | 数据层与代码层双保险 |

**建议优先 A**：当前 `check_in` 表**恰好为 0 行**（实测 `check_in_total = 0`），没有历史重复数据需要清理，加唯一约束的迁移成本处于历史最低点。拖得越久，出现重复行的概率越高，将来加约束就越难。

### 本变更为何不修

design §1「非目标」原文："不给 `check_in` 加唯一约束"。tasks 也未授权。已按"只报告"执行。

---

## 可疑点 3（**部分排除，不得当作整体已排除**）："当天打卡被判成补签"

| 项 | 内容 |
| --- | --- |
| 结论 | **时区往返（JPA 路径）已排除**；但 `DATETIME(0)` round-half-up 的跨日进位是 **schema 级**问题，同样作用于 `check_in.recorded_at` 与 `goal.created_at`，**本变更未覆盖、未排除**（T11 审查纠正） |
| 依据 | `database.md §7` 记着"实测 `nudge.triggered_at` 入库为 UTC（本地 09:02 → 库 01:02）"，据此怀疑 `check_in.recorded_at` 与无时区的 `actual_date` 比较时会错位一天，把当天凌晨的正常打卡判成补签 |
| 复现用例 | `CheckInRepositoryTest.observation5_todayCheckInAtLocalEarlyMorning_isNotJudgedAsBackfill`（只验了 **01:30** 这个**时区**日界，未验 **23:59:59.5+** 这个**舍入**日界） |

### 实测原文（用**固定时刻**造数，未用 `now()` 参与断言）

```
OBS-T3-5| actual_date (JPA written)  = 2026-12-10
OBS-T3-5| recorded_at (JPA written)  = 2026-12-10T01:30
OBS-T3-5| actual_date (DB literal)   = 2026-12-10
OBS-T3-5| recorded_at (DB literal)   = 2026-12-09 17:30:00
OBS-T3-5| recorded_at (JPA readBack) = 2026-12-10T01:30
OBS-T3-5| readBack.actualDate        = 2026-12-10
OBS-T3-5| baseline-1.4 backfill      = false
```

### 为什么排除

库内字面值确实**跨了 UTC 日界**（`2026-12-09 17:30:00`，比本地日期早一天），怀疑的前提是对的。但 **JPA 读回时 +8h 还原，得到 `2026-12-10T01:30`，与写入值逐字相同**——往返是**对称**的。基线 §1.4 的补签判定发生在 JPA 读回值上，因此 `recorded_at` 的日期（12-10）不晚于 `actual_date`（12-10）→ `backfill = false`。**当天凌晨打卡没有被误判成补签。**

### ⚠️ 但同一症状可从**舍入**这条路重现（本变更未覆盖，T11 审查补记）

上面只排除了**时区**这一条路径。缺陷 1 已实测证明的 `DATETIME(0)` round-half-up 与列无关，因此：

- `CheckInService.java:37-38` 写的是 `actualDate = LocalDate.now()` 与 `recordedAt = LocalDateTime.now()`（带亚秒）。若打卡发生在**当天最后 0.5 秒**，`recorded_at` 入库进位、JPA 读回落到**次日 00:00:00**，而 `actual_date` 仍是当天（DATE 列不换算，`observation5` 已证）。
- 于是 `StatsService.java:72-74` 的 `isBackfilled()` 与 `ReviewService.java:81` 的同一判定都会得到 **true**，再经 `ProgressService.java:58-60` 传到 `MonthDay.backfilled` → **当天正常打卡被判成补签**，正是本可疑点声称已排除的症状。
- 不止展示层：`ReviewService.java:101-103` 把 `backfilledDates.size() >= 2` 直接变成周复盘卡的 `mostly_backfill` 规则，对用户输出"本周有 N 天是事后补上的"——**事实陈述错误**。
- 且**不可自愈**：`CheckInService.java:53-55` 拒绝 `date.isEqual(today)` 的补签、`:59-61` 拒绝已有 done 行的日期，那条被误标的行永远改不回来。
- `goal.created_at` 同形（`GoalService.java:69`）：若创建落在最后 0.5 秒，`start = getCreatedAt().toLocalDate()` 整体后移一天，波及 `StatsService.java:47`（热力图起点与完成率分母）、`ProgressService.java:50`、`ReviewService.java:52`、`NudgeService.java:131`、`AssistantService.java:291` 与 `CheckInService.java:56` 的补签下界守卫；最坏形状是当天那条打卡（`actual_date = D`）落在 `[start=D+1, today]` 窗口之外，**从热力图与 `checkedDays` 里彻底消失**。

**因此本项的正确结论是**：时区往返对称（已验）；舍入跨日进位对 `recorded_at` / `created_at` 的影响**未验、未排除**，与缺陷 1 同源、修法相同（列改 `DATETIME(6)` 一次解决四列）。另立变更时应把四列一并纳入范围，不得只修 nudge。

### 证伪确认（这条不是恒绿桩）

T5 的 MUT-C5 把造数的 `actual_date` 改成"今天 −1"，用例立刻变红，且观测行打出 `OBS-T3-5| baseline-1.4 backfill = true`（见 `t5-falsification-report.md` §2）。说明 `backfill` 判定**真的会随日期关系翻转**，"false" 是测出来的而不是写死的。

### 但留下两条必须备案的次生事实（非缺陷，是给未来的约束）

1. **任何绕过 JPA 直读 `check_in.recorded_at` 的地方，日期归属会错一天。**
   库内是 UTC 字面值（`2026-12-09 17:30:00`），而 `actual_date` 是无时区 `DATE`（`2026-12-10`）。用 mysql 客户端排查、写原生 SQL 统计、做报表或数据导出时，若直接比较这两列的日期，会把"12-10 凌晨 01:30 的打卡"看成 12-09 的记录。**将来的原生 SQL 必须显式做时区换算**（例如 `CONVERT_TZ(recorded_at,'+00:00','+08:00')`）。

2. **同一列有两种读法，相差 8 小时。**
   `JdbcTemplate.queryForObject(..., LocalDateTime.class)` 走 `ResultSet.getObject`，拿到**库内 UTC 字面值**（`2026-12-09T17:30`）；Hibernate 走 `getTimestamp`，拿到**换算回本地的值**（`2026-12-10T01:30`）。
   → **今后写取数测试的硬规则**：要断言"库内字面值"必须用 `JdbcTemplate`；要断言"JPA 读回值"必须先 `entityManager.flush(); entityManager.clear();` 再 `findById`，否则会命中 **JPA 一级缓存**拿到同一受管实例，读数与写入值连纳秒都完全相同，看似"往返一致"实则根本没查库。T1 探针首轮就踩了这个坑并自我纠正（`evidence/t1-probe-report.md`）。

   建议把这两条写进 `.qoder/rules/database.md`（属 T9 文档同步的候选内容，但 T9 不在本次执行范围，故仅在此提出）。

---

## 汇总

| 编号 | 结论 | 优先级 | 归属 | 状态 |
| --- | --- | --- | --- | --- |
| 1 | nudge 当天去重窗口因 `DATETIME(0)` 舍入而失效 | **高** | 后端 | 待另立 `fix-*` 变更 |
| 2 | `check_in` 缺 `(goal_id, actual_date)` 唯一约束，打卡主路径可 500 | **中** | 后端 | 待另立变更（当前表 0 行，是加约束的最佳时机） |
| 3 | 时区往返导致"当天打卡判成补签" | — | — | **时区路径已排除**；但同一症状可经 `DATETIME(0)` 舍入在 `recorded_at` / `created_at` 上重现，**本变更未覆盖未排除**，与缺陷 1 同源同修法；另留下 2 条次生约束需备案 |
| 4 | （由缺陷 1 拆出）`goal.created_at` 跳日舍入可让当天打卡从热力图与 `checkedDays` 里消失 | **中高** | 后端 | 待与缺陷 1 合并评估（同一修法案 B 可一次覆盖） |

tasks T12 备注要求："T3 / T4 若暴露出真实缺陷，归档说明里必须列出'已回报、待后续变更处理'的条目清单，不得写成'已解决'。"——本文件即为该清单，**四项均未解决**：第 1、2、4 项是待修缺陷，第 3 项只排除了时区路径、舍入路径仍未覆盖。
