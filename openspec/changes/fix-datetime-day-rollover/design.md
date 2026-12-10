# Design: fix-datetime-day-rollover

## 1. 目标与非目标

**目标**：让"当天写入的记录归属于当天"这件事在真库上成立，覆盖 `goal.created_at` / `goal.archived_at` / `check_in.recorded_at` / `nudge.triggered_at` 四列，并让提醒的"当天"窗口在语义上完整（含当天最后一秒内的任意时刻）。

**非目标**：不改补签判定口径、不改任何接口字段与响应、不给 `check_in` 加约束（另一变更）、不改连接时区、不追求"理论上最后一微秒仍可能跨日"这个残余概率。

## 2. 方案对比与取舍

| 方案 | 做法 | 代价 | 判定 |
| --- | --- | --- | --- |
| A | 只放宽窗口终点（`23:59:59.999999999`），零 DDL | 改一处 Service | **否决（已实测证明无效）**：入库值本身已跨日（库内 `16:00:00`），读回是次日 `00:00:00`，落在今天窗口之外**一整天**，不是差半秒。另外把带 9 位纳秒的字面值交给 `DATETIME(0)` 列做比较时，MySQL 会对**字面值**再做一次舍入，终点可能翻到次日零点，引入新不确定性 |
| B | 四列改 `DATETIME(6)` + 窗口改半开区间 `[今天零点, 明天零点)` | 3 条 `ALTER TABLE` + 改一个查询方法名与调用点 | **采纳**。列有地方存小数秒 → 不再发生进位；窗口按"天"的语义取半开 → 最后一秒内的值也在内。两个修法各治链路的一半，缺一不可（只改 B 的一半时会剩最后一个整秒的漏洞，只改窗口时全漏） |
| C | 新增 `triggered_date DATE` 列，去重改按日期列 | DDL + Service + 口径变更 | **否决**：违反 `database.md §6`「不存冗余派生字段，一律查询层计算」；且只治 nudge 一个症状，`created_at` / `recorded_at` 的同形风险仍在 |
| D | 写入侧统一 `LocalDateTime.now().withNano(0)`，零 DDL | 改 4 个写入点 | **否决**：能治同样的症状，但依赖"每个写入点（含将来新增的）都记得截断"，漏一处静默复现，属于把不变量交给纪律而不是交给结构；另外永久丢弃亚秒，而 `findFirstByUserIdAndStatusOrderByCreatedAtAsc` 的并列打破需要这点精度 |

选 B 的核心理由：**修复落在数据结构上，不落在人的记性上**，且一次覆盖四列，不需要逐处审计写入点。

## 3. 表结构变更（`database.md §2` 强制列出）

### 3.1 `schema.sql`（新库来源）

```sql
created_at   DATETIME(6) NOT NULL,
archived_at  DATETIME(6),
recorded_at  DATETIME(6) NOT NULL,
triggered_at DATETIME(6) NOT NULL,
```

### 3.2 给已存在的本机 `kuajing` 库手工执行的语句（三条，逐表一条）

```sql
ALTER TABLE goal
    MODIFY COLUMN created_at  DATETIME(6) NOT NULL,
    MODIFY COLUMN archived_at DATETIME(6) NULL;

ALTER TABLE check_in
    MODIFY COLUMN recorded_at DATETIME(6) NOT NULL;

ALTER TABLE nudge
    MODIFY COLUMN triggered_at DATETIME(6) NOT NULL;
```

要点：
- `MODIFY COLUMN` 必须**重述约束**（`NOT NULL` / 可空），MySQL 不会从原定义继承；写漏会把列改成可空。
- 改小数位属表重建（非 INSTANT），但当前库实测规模是 `goal` 3 行、`check_in` 0 行、`nudge` 0 行，代价可忽略。
- **不删行、不改行、不动索引与主键**：存量时间值逐字保留，小数位补 `.000000`。
- 不引入迁移工具（2026-12-04 拍板），执行方式是在本机 mysql 客户端里手工跑。

### 3.3 执行与验证步骤

1. 执行前先做业务行快照（沿用变更二 `evidence/db-snapshot-*` 的做法，含 `information_schema.COLUMNS` 的 `DATETIME_PRECISION` 读数）。
2. 逐条执行上面三句。
3. 验证列精度已生效：
   ```sql
   SET SESSION information_schema_stats_expiry = 0;
   SELECT TABLE_NAME, COLUMN_NAME, DATA_TYPE, DATETIME_PRECISION
   FROM information_schema.COLUMNS
   WHERE TABLE_SCHEMA = 'kuajing'
     AND COLUMN_NAME IN ('created_at','archived_at','recorded_at','triggered_at');
   ```
   期望 4 行且 `DATETIME_PRECISION = 6`。
4. 重启后端，确认 `GET /api/health` 正常、`spring.jpa.hibernate.ddl-auto: none` 未动（生产不校验，列精度变化不会引起启动失败）。
5. 跑全量测试（含 `validate`），确认既有业务行快照逐字一致（时间字段读回应与执行前完全相同）。

## 4. 提醒"当天"窗口的改法

`NudgeRepository`：

```java
// 现：Between 双闭区间，终点被截在整秒
Optional<Nudge> findFirstByGoalIdAndTriggeredAtBetweenOrderByIdDesc(Long goalId, LocalDateTime start, LocalDateTime end);

// 改：半开区间 [start, end)，语义即"这一天"
Optional<Nudge> findFirstByGoalIdAndTriggeredAtGreaterThanEqualAndTriggeredAtLessThanOrderByIdDesc(
        Long goalId, LocalDateTime from, LocalDateTime to);
```

`NudgeService.findTodayNudge:122-125` 传参改为 `(goalId, today.atStartOfDay(), today.plusDays(1).atStartOfDay())`。`checkIn/backfill/Stats/Progress/Review` 的补签判定一律不动——它们的输入变干净了，判定本身是对的。

**连带调用点（改方法名必须一起改，否则编译失败）**：

| 位置 | 现状 | 处置 |
| --- | --- | --- |
| `NudgeService.java:123` | 生产唯一调用点 | 改名 + 改窗口参数 |
| `NudgeRepositoryTest.java:87`（`findWithServiceWindow`）、`:166`（次日窗口对照） | 逐字照抄生产窗口 | 同步改成半开区间并保留"照抄生产"的注释口径 |
| `NudgeServiceTest.java:78` | `when(...Between...(eq(1L), any(), any()))` | 只改方法名，`any()` 桩不变；另外补一条**参数捕获**断言（`ArgumentCaptor`）钉住"终点 = 明天零点"，否则窗口改错 mock 测不出来 |

## 5. 残余风险（写明，不追）

改完之后，唯一还能跨日的输入是**当天最后 0.5 微秒**（`23:59:59.9999995` 及以上，会被舍入到次日零点）。发生概率约每次写入 \(5.8\times10^{-12}\)，且需要 JVM 时钟真的吐出这种值。本变更**不**为此引入日期列或额外守卫（YAGNI），只在规格 Scenario 里把精度边界写成 `DATETIME(6)`，让将来的读者知道边界在哪。

## 6. 测试策略（TDD）

- **RED 先行，两条独立失败**：
  1. `writeAtLastHalfSecondStaysOnSameDay`：写入当天 `23:59:59.600` → `flush()` + `clear()` → 读回日期必须 = 当天。当前必然红（进位到次日）；只由 §3 的 DDL 变绿。
  2. `todayWindowCatchesLastSecondNudge`：造一条当天 `23:59:59.600` 的提醒 → 用**生产实际使用的窗口方法**查 → 必须命中。当前必然红；由 §3 + §4 共同变绿。
  - 顺序纪律：**RED 必须在改 DDL 之前跑出来**，并把原文进 `evidence/`。若 DDL 已先执行，则用 `git stash` / 临时回退列精度复现一次红，不得跳过。
- **两种读法不能混**（`database.md §7` 新增的硬规则）：断言"库内字面值"用 `JdbcTemplate`；断言"JPA 读回值"必须先 `flush()` + `clear()`，否则会命中一级缓存拿到与写入值连纳秒都相同的假绿。
- **`observation2` 的处置**：它 javadoc 里写明"刻画实测行为而非契约，修复时必须同步更新"。本变更把它从"断言 MISS + 打进日志"改为"断言 HIT（回归护栏）"，并在类注释里说明它曾是缺陷本体。禁止用删用例的方式让它变绿。
- **`observation5` 扩容**：原用例只钉了 01:30 这个**时区**日界；补上 23:59:59.6 这个**舍入**日界（可拆成同类的第二条用例），使"当天打卡不被判补签"两侧都有保护。
- **证伪**：每条新用例做一次"故意改坏"（改期望日期 / 把窗口终点退回整秒），必须变红，随后用 SHA256 举证还原。
- **回归**：后端全量（预期 359 条起，新增条数如实记）双环境跑（带真钥匙 / 子进程清钥匙，日志首行打 PROBE）；前端全量 + 构建；`gen:api` 以 `src/main` 未改接口字段举证无 diff。
- **零污染**：跑前跑后业务行快照比对，造数仍只用 `repo-test-user` 前缀 + 事务回滚。**注意**：本变更动了 DDL，快照要比对的不只是行数据，还要包含列精度。

## 7. 规格增量（归档时合入，原文照此）

- `homepage-nudge-card` / Requirement「干预端点与当天去重」新增：
  **Scenario: 当天最后一秒的提醒仍属当天** — WHEN 提醒产生时刻落在当天 `23:59:59` 之后但不足一秒 THEN 当天的去重查询与"知道了"关闭都必须命中它 AND 库里读回该记录的日期仍是当天（时间列带微秒精度）。
- `backend-repository-semantics` / Requirement「实体与库表映射在测试期受校验」下新增：
  **Scenario: 日界时刻的归属由列精度钉住** — WHEN 取数用例在当天最后半秒写入一条记录 THEN 读回后的日期归属必须仍是当天，且以"当天"为单位的窗口查询必须命中它 AND 该用例必须用真库执行（`DATETIME(0)` 的四舍五入行为 mock 永远测不到）。

## 8. 回滚

DDL 是精度**放宽**，向后兼容：若需回滚，把四列 `MODIFY` 回 `DATETIME` 即可，但会把已存的微秒重新舍入（可能造成本变更要修的那类跨日）。因此回滚只允许在"新代码已停用"的前提下做，且必须同时回退 `schema.sql` 与窗口方法。`NudgeRepository` 的方法改名若要回退，需同步回退三处调用点（见 §4 表）。

## 9. 待用户拍板的点

1. 本变更与 `fix-checkin-same-day-uniqueness` 拆成两个、串行执行（先本变更），是否认可。
2. §3.2 的三条 `ALTER TABLE` 将**在本机 `kuajing` 业务库上手工执行**（不是测试库、不自动执行），是否授权。
3. §4 把提醒窗口改成半开区间属于**行为口径的收紧**（语义不变、实现变），需要写进 `homepage-nudge-card` 规格，是否认可。
