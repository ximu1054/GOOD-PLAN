# T7 证伪报告：新用例必须能红（fix-datetime-day-rollover）

- 执行时间：2026-12-10 18:14–18:20（+08:00）
- 执行方式：`mvn -o test -Dtest=<类名>`（Maven 3.10.2 wrapper 绝对路径，`JAVA_HOME` = JDK 21）
- 变异范围：**只改测试文件**，每次只改一处，改完立刻跑、留红、还原、重跑绿、核 SHA256
- 数据库：**未执行任何 SQL / DDL**；所有仓储用例靠类级 `@Transactional` 回滚
- `git`：只跑了 `git status --porcelain` / `git diff --stat`（只读），未 commit / checkout / stash / restore

## 0. 结论先行

| 项 | 结果 |
| --- | --- |
| 8 条变异实际结果与预期是否一致 | **全部一致**（M1–M7 均红；M8 对照组如预期仍绿） |
| 有无「改不红」的变异 | **无**（M8 是刻意设计的对照组，不计入 RED） |
| 四个测试文件 SHA256 改前 / 改后 | **四个全部逐字相同** |
| `backend/src/main/**` | **本轮零改动**（diff stat 与开工前逐字一致） |
| `Tomcat started on port` 次数 | 仓储类单跑恒为 **1**；`NudgeServiceTest` 纯 Mockito 单跑为 **0**（不启上下文，属预期） |

## 1. 场景覆盖映射（tasks.md T7 第 53–55 行）

| 能力 | 用例（文件 / 方法） | 对应变异 | 状态 |
| --- | --- | --- | --- |
| backend-repository-semantics | `NudgeRepositoryTest.writeAtLastHalfSecondOfDay_readBackStaysOnSameDay`（T2） | M1（RED）、M8（对照绿） | 覆盖 |
| backend-repository-semantics | `NudgeRepositoryTest.todayServiceWindowCatchesNudgeAtLastSecondOfDay`（T4） | M2（RED） | 覆盖 |
| backend-repository-semantics | `NudgeRepositoryTest.observation2_nudgeAtLastSecondOfDay_isRecordedAgainstServiceWindow`（T6 改写） | M2（断言二 RED）、M3（断言一 RED）、M4（断言三 RED） | 覆盖 |
| backend-repository-semantics | `CheckInRepositoryTest.todayCheckInAtLastHalfSecondOfDay_isNotJudgedAsBackfill`（T6） | M5（RED） | 覆盖 |
| backend-repository-semantics | `GoalRepositoryTest.createdAtAtLastHalfSecondOfDay_readBackStaysOnSameDay`（T6） | M6（RED） | 覆盖 |
| homepage-nudge-card | `NudgeServiceTest.findTodayNudgeUsesHalfOpenWindowFromTodayMidnightToTomorrowMidnight`（T5） | M7（RED） | 覆盖 |

> **文档不一致（回报，不自行改 tasks.md）**：tasks.md 第 55 行写「新用例（T2、T4、T6 共 5 条）」，但本变更实际新增/改写的用例是 **6 条**——T5 还在 `NudgeServiceTest` 补了一条窗口参数捕获断言。控制方指令按 6 条执行，本报告也按 6 条举证；tasks.md 该行措辞是否修订由控制方裁定。

## 2. 基线（变异前）

`evidence/t7-baseline-green.log`：

```
[INFO] Tests run: 7, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 3.791 s -- in com.kuajing.backend.checkin.CheckInRepositoryTest
[INFO] Tests run: 4, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 0.091 s -- in com.kuajing.backend.goal.GoalRepositoryTest
[INFO] Tests run: 5, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 0.104 s -- in com.kuajing.backend.nudge.NudgeRepositoryTest
[INFO] Tests run: 14, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 0.431 s -- in com.kuajing.backend.nudge.NudgeServiceTest
[INFO] Tests run: 30, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS
```

`Tomcat started on port` 出现 **1** 次。

开工前 SHA256（`Get-FileHash -Algorithm SHA256`）：

```
9A4341DF3E5FF290C37AA8AB504F38B02A964F58059C775DE356F27A19BDDCE9  NudgeRepositoryTest.java
75D692274DAEE11B9082614C65CE261C68752B986DDEF300F349FB7647189AD5  NudgeServiceTest.java
81D23488649E85D3073F5AB04C53476BBE031B1338CB84972395B4B41A349F82  CheckInRepositoryTest.java
F6C95612B4B6E45113F574064842EFBC3DB608097DA02C3460B289AE78F665DC  GoalRepositoryTest.java
```

## 3. 逐条变异

### M1 — `NudgeRepositoryTest.writeAtLastHalfSecondOfDay_readBackStaysOnSameDay` 断言期望日期改成明天

- **改哪一行**：`NudgeRepositoryTest.java:292`，`.isEqualTo(today)` → `.isEqualTo(today.plusDays(1))`
- **红日志**：`evidence/t7-m1-red.log`

```
[ERROR] Tests run: 5, Failures: 1, Errors: 0, Skipped: 0, Time elapsed: 3.738 s <<< FAILURE! -- in com.kuajing.backend.nudge.NudgeRepositoryTest
[ERROR] Tests run: 5, Failures: 1, Errors: 0, Skipped: 0
[ERROR] BUILD FAILURE
```

失败原文（逐字）：

```
[ERROR] com.kuajing.backend.nudge.NudgeRepositoryTest.writeAtLastHalfSecondOfDay_readBackStaysOnSameDay -- Time elapsed: 0.018 s <<< FAILURE!
org.opentest4j.AssertionFailedError:
[当天最后半秒（今天 23:59:59.600）写入的记录读回后必须仍归属当天（今天 = 2026-12-10），实际读回的是 2026-12-10（明天）]
expected: 2026-12-11 (java.time.LocalDate)
 but was: 2026-12-10 (java.time.LocalDate)
        at com.kuajing.backend.nudge.NudgeRepositoryTest.writeAtLastHalfSecondOfDay_readBackStaysOnSameDay(NudgeRepositoryTest.java:292)
```

- `Tomcat started on port`：**1**（port 6174）
- **还原后绿**：`evidence/t7-m1-restored-green.log`

```
[INFO] Tests run: 5, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 3.794 s -- in com.kuajing.backend.nudge.NudgeRepositoryTest
[INFO] Tests run: 5, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS
```

`Tomcat started on port`：**1**（port 1915）
- SHA256 改前 `9A4341DF3E5FF290C37AA8AB504F38B02A964F58059C775DE356F27A19BDDCE9` / 还原后 `9A4341DF3E5FF290C37AA8AB504F38B02A964F58059C775DE356F27A19BDDCE9` —— **一致**

### M2 — `NudgeRepositoryTest.findWithServiceWindow` 窗口终点改回双闭区间 `今天 23:59:59`

- **改哪一行**：`NudgeRepositoryTest.java:93`，`today.plusDays(1).atStartOfDay()` → `today.atTime(23, 59, 59)`
- **红日志**：`evidence/t7-m2-red.log`

```
[ERROR] Tests run: 5, Failures: 2, Errors: 0, Skipped: 0, Time elapsed: 3.880 s <<< FAILURE! -- in com.kuajing.backend.nudge.NudgeRepositoryTest
[ERROR] Tests run: 5, Failures: 2, Errors: 0, Skipped: 0
[ERROR] BUILD FAILURE
```

**逐条用例的绿/红**（取自 `target/surefire-reports/TEST-com.kuajing.backend.nudge.NudgeRepositoryTest.xml`，不是只看总数）：

| 用例 | 结果 |
| --- | --- |
| `halfOpenWindow_picksLargestIdInsideWindow`（T7 执行时名为 `findFirstByTriggeredAtBetweenOrderByIdDesc_picksLargestIdInsideWindow`，T10 审查后改名，见文末 §9） | **PASSED**（预期仍绿，如实记录） |
| `userSettingsNudgeEnabled_columnMappingReadsAndWrites` | PASSED |
| `writeAtLastHalfSecondOfDay_readBackStaysOnSameDay` | PASSED |
| `observation2_nudgeAtLastSecondOfDay_isRecordedAgainstServiceWindow` | **FAILED** |
| `todayServiceWindowCatchesNudgeAtLastSecondOfDay` | **FAILED** |

失败原文（逐字，两条）：

```
[ERROR] com.kuajing.backend.nudge.NudgeRepositoryTest.observation2_nudgeAtLastSecondOfDay_isRecordedAgainstServiceWindow -- Time elapsed: 0.024 s <<< FAILURE!
java.lang.AssertionError:
[当天窗口 [今天零点, 明天零点) 必须命中这条提醒]
Expecting Optional to contain a value but it was empty.
        at com.kuajing.backend.nudge.NudgeRepositoryTest.observation2_nudgeAtLastSecondOfDay_isRecordedAgainstServiceWindow(NudgeRepositoryTest.java:200)
```

```
[ERROR] com.kuajing.backend.nudge.NudgeRepositoryTest.todayServiceWindowCatchesNudgeAtLastSecondOfDay -- Time elapsed: 0.019 s <<< FAILURE!
java.lang.AssertionError:
[生产当天窗口必须覆盖当天最后一秒内的时刻（今天 23:59:59.600 触发的提醒必须查得到）]
Expecting Optional to contain a value but it was empty.
        at com.kuajing.backend.nudge.NudgeRepositoryTest.todayServiceWindowCatchesNudgeAtLastSecondOfDay(NudgeRepositoryTest.java:322)
```

- `Tomcat started on port`：**1**（port 6230）
- **还原后绿**：`evidence/t7-m2-restored-green.log`

```
[INFO] Tests run: 5, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 3.676 s -- in com.kuajing.backend.nudge.NudgeRepositoryTest
[INFO] Tests run: 5, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS
```

`Tomcat started on port`：**1**（port 5199）
- SHA256 改前 / 还原后：`9A4341DF3E5FF290C37AA8AB504F38B02A964F58059C775DE356F27A19BDDCE9` —— **一致**

### M3 — `observation2_...` 断言一期望日期改成明天

- **改哪一行**：`NudgeRepositoryTest.java:196`，`.isEqualTo(today)` → `.isEqualTo(today.plusDays(1))`
- **红日志**：`evidence/t7-m3-red.log`

```
[ERROR] Tests run: 5, Failures: 1, Errors: 0, Skipped: 0, Time elapsed: 3.880 s <<< FAILURE! -- in com.kuajing.backend.nudge.NudgeRepositoryTest
[ERROR] Tests run: 5, Failures: 1, Errors: 0, Skipped: 0
[ERROR] BUILD FAILURE
```

```
[ERROR] com.kuajing.backend.nudge.NudgeRepositoryTest.observation2_nudgeAtLastSecondOfDay_isRecordedAgainstServiceWindow -- Time elapsed: 0.019 s <<< FAILURE!
org.opentest4j.AssertionFailedError:
[当天最后半秒（今天 23:59:59.600）写入的提醒读回后仍归属当天（今天 = 2026-12-10），实际读回的是 2026-12-10]
expected: 2026-12-11 (java.time.LocalDate)
 but was: 2026-12-10 (java.time.LocalDate)
        at com.kuajing.backend.nudge.NudgeRepositoryTest.observation2_nudgeAtLastSecondOfDay_isRecordedAgainstServiceWindow(NudgeRepositoryTest.java:196)
```

- `Tomcat started on port`：**1**（port 2977）
- **还原后绿**：`evidence/t7-m3-restored-green.log`

```
[INFO] Tests run: 5, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 3.747 s -- in com.kuajing.backend.nudge.NudgeRepositoryTest
[INFO] Tests run: 5, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS
```

`Tomcat started on port`：**1**（port 2274）
- SHA256 改前 / 还原后：`9A4341DF3E5FF290C37AA8AB504F38B02A964F58059C775DE356F27A19BDDCE9` —— **一致**

### M4 — `observation2_...` 断言三 `.isEmpty()` → `.isNotEmpty()`

- **改哪一行**：`NudgeRepositoryTest.java:205`，`.isEmpty()` → `.isNotEmpty()`
- **红日志**：`evidence/t7-m4-red.log`

```
[ERROR] Tests run: 5, Failures: 1, Errors: 0, Skipped: 0, Time elapsed: 3.973 s <<< FAILURE! -- in com.kuajing.backend.nudge.NudgeRepositoryTest
[ERROR] Tests run: 5, Failures: 1, Errors: 0, Skipped: 0
[ERROR] BUILD FAILURE
```

```
[ERROR] com.kuajing.backend.nudge.NudgeRepositoryTest.observation2_nudgeAtLastSecondOfDay_isRecordedAgainstServiceWindow -- Time elapsed: 0.019 s <<< FAILURE!
java.lang.AssertionError:
[次日窗口 [明天零点, 后天零点) 查不到它：记录确实没有跨到次日]
Expecting Optional to contain a value but it was empty.
        at com.kuajing.backend.nudge.NudgeRepositoryTest.observation2_nudgeAtLastSecondOfDay_isRecordedAgainstServiceWindow(NudgeRepositoryTest.java:205)
```

- `Tomcat started on port`：**1**（port 7956）
- **还原后绿**：`evidence/t7-m4-restored-green.log`

```
[INFO] Tests run: 5, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 4.493 s -- in com.kuajing.backend.nudge.NudgeRepositoryTest
[INFO] Tests run: 5, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS
```

`Tomcat started on port`：**1**（port 9163）
- SHA256 改前 / 还原后：`9A4341DF3E5FF290C37AA8AB504F38B02A964F58059C775DE356F27A19BDDCE9` —— **一致**

### M5 — `CheckInRepositoryTest.todayCheckInAtLastHalfSecondOfDay_isNotJudgedAsBackfill` 期望日期改成明天

- **改哪一行**：`CheckInRepositoryTest.java:324`，`.isEqualTo(today)` → `.isEqualTo(today.plusDays(1))`
- **红日志**：`evidence/t7-m5-red.log`

```
[ERROR] Tests run: 7, Failures: 1, Errors: 0, Skipped: 0, Time elapsed: 3.726 s <<< FAILURE! -- in com.kuajing.backend.checkin.CheckInRepositoryTest
[ERROR] Tests run: 7, Failures: 1, Errors: 0, Skipped: 0
[ERROR] BUILD FAILURE
```

```
[ERROR] com.kuajing.backend.checkin.CheckInRepositoryTest.todayCheckInAtLastHalfSecondOfDay_isNotJudgedAsBackfill -- Time elapsed: 0.015 s <<< FAILURE!
org.opentest4j.AssertionFailedError:
[当天最后一秒（今天 23:59:59.600）写入的 recorded_at 读回后仍归属当天（今天 = 2026-12-10），实际读回的是 2026-12-10]
expected: 2026-12-11 (java.time.LocalDate)
 but was: 2026-12-10 (java.time.LocalDate)
        at com.kuajing.backend.checkin.CheckInRepositoryTest.todayCheckInAtLastHalfSecondOfDay_isNotJudgedAsBackfill(CheckInRepositoryTest.java:324)
```

- `Tomcat started on port`：**1**（port 2041）
- **还原后绿**：`evidence/t7-m5-restored-green.log`

```
[INFO] Tests run: 7, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 4.117 s -- in com.kuajing.backend.checkin.CheckInRepositoryTest
[INFO] Tests run: 7, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS
```

`Tomcat started on port`：**1**（port 3316）
- SHA256 改前 / 还原后：`81D23488649E85D3073F5AB04C53476BBE031B1338CB84972395B4B41A349F82` —— **一致**

### M6 — `GoalRepositoryTest.createdAtAtLastHalfSecondOfDay_readBackStaysOnSameDay` 期望日期改成明天

- **改哪一行**：`GoalRepositoryTest.java:172`，`.isEqualTo(today)` → `.isEqualTo(today.plusDays(1))`
- **红日志**：`evidence/t7-m6-red.log`

```
[ERROR] Tests run: 4, Failures: 1, Errors: 0, Skipped: 0, Time elapsed: 4.046 s <<< FAILURE! -- in com.kuajing.backend.goal.GoalRepositoryTest
[ERROR] Tests run: 4, Failures: 1, Errors: 0, Skipped: 0
[ERROR] BUILD FAILURE
```

```
[ERROR] com.kuajing.backend.goal.GoalRepositoryTest.createdAtAtLastHalfSecondOfDay_readBackStaysOnSameDay -- Time elapsed: 0.029 s <<< FAILURE!
org.opentest4j.AssertionFailedError:
[当天最后半秒（今天 23:59:59.600）创建的目标读回后起始日仍是当天（今天 = 2026-12-10），实际读回的是 2026-12-10]
expected: 2026-12-11 (java.time.LocalDate)
 but was: 2026-12-10 (java.time.LocalDate)
        at com.kuajing.backend.goal.GoalRepositoryTest.createdAtAtLastHalfSecondOfDay_readBackStaysOnSameDay(GoalRepositoryTest.java:172)
```

- `Tomcat started on port`：**1**（port 12773）
- **还原后绿**：`evidence/t7-m6-restored-green.log`

```
[INFO] Tests run: 4, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 3.684 s -- in com.kuajing.backend.goal.GoalRepositoryTest
[INFO] Tests run: 4, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS
```

`Tomcat started on port`：**1**（port 1473）
- SHA256 改前 / 还原后：`F6C95612B4B6E45113F574064842EFBC3DB608097DA02C3460B289AE78F665DC` —— **一致**

### M7 — `NudgeServiceTest.findTodayNudgeUsesHalfOpenWindowFromTodayMidnightToTomorrowMidnight` 窗口终点期望改回 `今天 23:59:59`

- **改哪一行**：`NudgeServiceTest.java:317`，`.isEqualTo(TODAY.plusDays(1).atStartOfDay())` → `.isEqualTo(TODAY.atTime(23, 59, 59))`
- **红日志**：`evidence/t7-m7-red.log`

```
[ERROR] Tests run: 14, Failures: 1, Errors: 0, Skipped: 0, Time elapsed: 0.751 s <<< FAILURE! -- in com.kuajing.backend.nudge.NudgeServiceTest
[ERROR] Tests run: 14, Failures: 1, Errors: 0, Skipped: 0
[ERROR] BUILD FAILURE
```

```
[ERROR] com.kuajing.backend.nudge.NudgeServiceTest.findTodayNudgeUsesHalfOpenWindowFromTodayMidnightToTomorrowMidnight -- Time elapsed: 0.009 s <<< FAILURE!
org.opentest4j.AssertionFailedError:
[窗口终点 = 明天零点（半开，不含）]
expected: 2026-12-15T23:59:59 (java.time.LocalDateTime)
 but was: 2026-12-16T00:00 (java.time.LocalDateTime)
when comparing values using 'ChronoLocalDateTime.timeLineOrder()'
        at com.kuajing.backend.nudge.NudgeServiceTest.findTodayNudgeUsesHalfOpenWindowFromTodayMidnightToTomorrowMidnight(NudgeServiceTest.java:317)
```

- `Tomcat started on port`：**0**（`NudgeServiceTest` 是纯 Mockito 单测，不启 Spring 上下文，无 Tomcat；如实记录，不是异常）
- **还原后绿**：`evidence/t7-m7-restored-green.log`

```
[INFO] Tests run: 14, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 0.733 s -- in com.kuajing.backend.nudge.NudgeServiceTest
[INFO] Tests run: 14, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS
```

`Tomcat started on port`：**0**
- SHA256 改前 / 还原后：`75D692274DAEE11B9082614C65CE261C68752B986DDEF300F349FB7647189AD5` —— **一致**

### M8 — 对照实验（**不算 RED 证据**）：`writeAtLastHalfSecondOfDay_readBackStaysOnSameDay` 只改造数，断言不动

- **改哪一行**：`NudgeRepositoryTest.java:270`，造数 `today.atTime(23, 59, 59, 600_000_000)` → `today.atTime(23, 59, 58, 0)`
- **实际结果：改后仍绿**（与预期一致，如实记录，**不计入 RED 证据**）
- **日志**：`evidence/t7-m8-control-green.log`

```
[INFO] Tests run: 5, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 4.159 s -- in com.kuajing.backend.nudge.NudgeRepositoryTest
[INFO] Tests run: 5, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS
```

改后用例打印的读数（证明值确实换成了 23:59:58）：

```
RED-T2| triggered_at (JPA written)   = 2026-12-10T23:59:58
RED-T2| triggered_at (DB literal)    = 2026-12-10 15:59:58.000000
RED-T2| triggered_at (JdbcTemplate)  = 2026-12-10T15:59:58
RED-T2| triggered_at (JPA readBack)  = 2026-12-10T23:59:58
```

- `Tomcat started on port`：**1**（port 6261）
- **还原后绿**：`evidence/t7-m8-restored-green.log`

```
[INFO] Tests run: 5, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 4.046 s -- in com.kuajing.backend.nudge.NudgeRepositoryTest
[INFO] Tests run: 5, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS
```

还原后读数回到 `.600`（证明文件确实被还原、且列精度确实保留了小数秒）：

```
RED-T2| triggered_at (JPA written)   = 2026-12-10T23:59:59.600
RED-T2| triggered_at (DB literal)    = 2026-12-10 15:59:59.600000
RED-T2| triggered_at (JdbcTemplate)  = 2026-12-10T15:59:59.600
RED-T2| triggered_at (JPA readBack)  = 2026-12-10T23:59:59.600
```

`Tomcat started on port`：**1**（port 12873）
- SHA256 改前 / 还原后：`9A4341DF3E5FF290C37AA8AB504F38B02A964F58059C775DE356F27A19BDDCE9` —— **一致**

**M8 的意义**：M1 改期望日期 → 红；M8 改造数时刻（离开日界 1 秒）→ 仍绿。两条合起来证明该用例既不是恒红也不是恒绿，而是**恰好卡在日界上**，其红条件归属于「读回日期跨日」这一件事，而不是断言写错。

## 4. 全部变异结束后的四类合跑（最终绿）

`evidence/t7-final-green.log`：

```
[INFO] Tests run: 7, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 4.260 s -- in com.kuajing.backend.checkin.CheckInRepositoryTest
[INFO] Tests run: 4, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 0.067 s -- in com.kuajing.backend.goal.GoalRepositoryTest
[INFO] Tests run: 5, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 0.074 s -- in com.kuajing.backend.nudge.NudgeRepositoryTest
[INFO] Tests run: 14, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 0.450 s -- in com.kuajing.backend.nudge.NudgeServiceTest
[INFO] Tests run: 30, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS
```

`Tomcat started on port` 出现 **1** 次（port 10900）——上下文数未因本轮任何改动发生拆分。

## 5. `Tomcat started on port` 逐次计数

| 日志 | 次数 |
| --- | --- |
| `t7-baseline-green.log` | 1 |
| `t7-m1-red.log` / `t7-m1-restored-green.log` | 1 / 1 |
| `t7-m2-red.log` / `t7-m2-restored-green.log` | 1 / 1 |
| `t7-m3-red.log` / `t7-m3-restored-green.log` | 1 / 1 |
| `t7-m4-red.log` / `t7-m4-restored-green.log` | 1 / 1 |
| `t7-m5-red.log` / `t7-m5-restored-green.log` | 1 / 1 |
| `t7-m6-red.log` / `t7-m6-restored-green.log` | 1 / 1 |
| `t7-m7-red.log` / `t7-m7-restored-green.log` | 0 / 0（纯 Mockito，不启上下文） |
| `t7-m8-control-green.log` / `t7-m8-restored-green.log` | 1 / 1 |
| `t7-final-green.log`（四类合跑） | 1 |

## 6. SHA256 终态核对（全部变异结束后）

```
9A4341DF3E5FF290C37AA8AB504F38B02A964F58059C775DE356F27A19BDDCE9  NudgeRepositoryTest.java
75D692274DAEE11B9082614C65CE261C68752B986DDEF300F349FB7647189AD5  NudgeServiceTest.java
81D23488649E85D3073F5AB04C53476BBE031B1338CB84972395B4B41A349F82  CheckInRepositoryTest.java
F6C95612B4B6E45113F574064842EFBC3DB608097DA02C3460B289AE78F665DC  GoalRepositoryTest.java
```

与开工前四个哈希**逐字相同**：测试文件已逐字节还原。

## 7. `backend/src/main/**` 零改动举证（只读 git）

开工前（18:14:58）与全部变异结束后各取一次，**两次输出逐字相同**：

`git status --porcelain`：

```
 M backend/src/main/java/com/kuajing/backend/nudge/NudgeRepository.java
 M backend/src/main/java/com/kuajing/backend/nudge/NudgeService.java
 M backend/src/main/resources/schema.sql
 M backend/src/test/java/com/kuajing/backend/checkin/CheckInRepositoryTest.java
 M backend/src/test/java/com/kuajing/backend/goal/GoalRepositoryTest.java
 M backend/src/test/java/com/kuajing/backend/nudge/NudgeRepositoryTest.java
 M backend/src/test/java/com/kuajing/backend/nudge/NudgeServiceTest.java
 M openspec/changes/fix-datetime-day-rollover/tasks.md
?? openspec/changes/fix-datetime-day-rollover/evidence/
```

`git diff --stat -- backend/src/main`：

```
 .../src/main/java/com/kuajing/backend/nudge/NudgeRepository.java  | 8 ++++++--
 .../src/main/java/com/kuajing/backend/nudge/NudgeService.java     | 4 ++--
 .../src/main/resources/schema.sql                                | 8 ++++----
 3 files changed, 12 insertions(+), 8 deletions(-)
```

说明：`src/main` 下这 3 个文件的改动是本变更 **T3 / T5 已经留下的**（`schema.sql` 的 `DATETIME(6)`、`NudgeRepository` 方法改半开、`NudgeService` 传参改半开），在 T7 开工前就已存在于工作区；**T7 本轮对 `backend/src/main/**` 的改动为零**——diff stat 与开工前逐字一致，未新增任何行、未执行任何 SQL / DDL。

## 8. 证据文件清单

| 文件 | 内容 |
| --- | --- |
| `t7-baseline-green.log` | 变异前四类合跑基线（30 绿） |
| `t7-m1-red.log` / `t7-m1-restored-green.log` | M1 红 / 还原后绿 |
| `t7-m2-red.log` / `t7-m2-restored-green.log` | M2 红（2 条失败）/ 还原后绿 |
| `t7-m3-red.log` / `t7-m3-restored-green.log` | M3 红 / 还原后绿 |
| `t7-m4-red.log` / `t7-m4-restored-green.log` | M4 红 / 还原后绿 |
| `t7-m5-red.log` / `t7-m5-restored-green.log` | M5 红 / 还原后绿 |
| `t7-m6-red.log` / `t7-m6-restored-green.log` | M6 红 / 还原后绿 |
| `t7-m7-red.log` / `t7-m7-restored-green.log` | M7 红 / 还原后绿 |
| `t7-m8-control-green.log` / `t7-m8-restored-green.log` | M8 对照组（改后仍绿）/ 还原后绿 |
| `t7-final-green.log` | 全部变异结束后四类合跑（30 绿） |
| `t7-report.md` | 本报告 |

备份目录 `.canvas-tmp/t7-backup/` 在任务结束时删除（还原全部经 SHA256 核对后才删）。

---

## 9. T10 审查后的修正（发生在本报告之后）

**背景**：T10 代码审查指出 `NudgeRepositoryTest` 的用例 `findFirstByTriggeredAtBetweenOrderByIdDesc_picksLargestIdInsideWindow` 的**方法名**声称测的是一个已不存在的方法（生产方法已由 T5 改成半开区间），构成命名漂移，且使 T5 验收条款「全仓已无旧方法名残留（grep 为 0）」字面未满足。

**处置**：用例方法改名为 `halfOpenWindow_picksLargestIdInsideWindow`，并在它的 javadoc 里写明改名缘由。**用例体、造数、断言一字未改**，因此 M1–M8 的变异结论继续成立。

**改名后的证据**（`evidence/t10-after-rename.log`）：

```
[INFO] Tests run: 7, Failures: 0, Errors: 0, Skipped: 0 -- in com.kuajing.backend.checkin.CheckInRepositoryTest
[INFO] Tests run: 4, Failures: 0, Errors: 0, Skipped: 0 -- in com.kuajing.backend.goal.GoalRepositoryTest
[INFO] Tests run: 5, Failures: 0, Errors: 0, Skipped: 0 -- in com.kuajing.backend.nudge.NudgeRepositoryTest
[INFO] Tests run: 14, Failures: 0, Errors: 0, Skipped: 0 -- in com.kuajing.backend.nudge.NudgeServiceTest
[INFO] Tests run: 30, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS
```

`Tomcat started on port` 出现 **1** 次（上下文数未变）。

**`NudgeRepositoryTest.java` 的 SHA256 因此变化**：

| 时点 | SHA256 |
| --- | --- |
| T7 开工前 / T7 全部变异结束后（两者相同，即本报告 §2、§6 记录的） | `9A4341DF3E5FF290C37AA8AB504F38B02A964F58059C775DE356F27A19BDDCE9` |
| T10 改名后（当前工作树） | `342A36B44E598EA203CA2F94855E9F8E35BC9327747444503C31E922DD3C075C` |

其余三个测试文件未动，SHA256 仍为 §6 记录的值。

**改名后旧方法名残留**（`backend/src` 全量 grep `TriggeredAtBetween`）只剩 2 处，**均为 javadoc 里的历史说明，无任何方法名或调用点**：

```
NudgeRepositoryTest.java:31  * 该方法原先是 `...TriggeredAtBetween...` 双闭区间、终点截在 {@code 今天 23:59:59}，由变更
NudgeRepositoryTest.java:102 * {@code ...TriggeredAtBetween...}，由变更 {@code fix-datetime-day-rollover} T5 改成半开区间，
```

**已归档的 `add-repository-layer-tests/evidence/` 里仍有两份历史报告引用旧用例名**（`t5-falsification-report.md:113/125`、`t2-t4-scenario-coverage.md:38`）。按 `archive/README.md` 第 5 条只读约束**不修改**——它们记录的是当时的事实，改名发生在其后。
