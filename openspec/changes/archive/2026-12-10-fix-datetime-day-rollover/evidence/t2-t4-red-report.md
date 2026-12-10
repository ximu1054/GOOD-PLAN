# T2 / T4 RED 留档报告（fix-datetime-day-rollover）

- 执行时间：2026-12-10 18:04:15 ~ 18:04:19（+08:00）
- 命令：`mvn -Dtest=NudgeRepositoryTest test`（工作目录 `backend`；JDK `21.0.13.10002-hotspot`，Maven `3.10.2`）
- 完整输出原文：`evidence/t2-t4-red.log`（UTF-8）
- 结论：两条新用例**都是断言失败**（`Failures: 2, Errors: 0, Skipped: 0`），既有 3 条用例仍全绿；本轮**未修任何生产代码、未执行任何 DDL**。

## 1. 失败断言原文

### 1.1 T2 `writeAtLastHalfSecondOfDay_readBackStaysOnSameDay`

失败类型：`org.opentest4j.AssertionFailedError`（AssertJ 断言不满足）——**不是**编译错误、**不是** Spring 上下文启动失败、**不是**环境问题。失败行 `NudgeRepositoryTest.java:279`。

```
[ERROR] com.kuajing.backend.nudge.NudgeRepositoryTest.writeAtLastHalfSecondOfDay_readBackStaysOnSameDay -- Time elapsed: 0.019 s <<< FAILURE!
org.opentest4j.AssertionFailedError: 
[当天最后半秒（今天 23:59:59.600）写入的记录读回后必须仍归属当天（今天 = 2026-12-10），实际读回的是 2026-12-11（明天）] 
expected: 2026-12-10 (java.time.LocalDate)
 but was: 2026-12-11 (java.time.LocalDate)
	at com.kuajing.backend.nudge.NudgeRepositoryTest.writeAtLastHalfSecondOfDay_readBackStaysOnSameDay(NudgeRepositoryTest.java:279)
```

### 1.2 T4 `todayServiceWindowCatchesNudgeAtLastSecondOfDay`

失败类型：`java.lang.AssertionError`（AssertJ `isPresent()` 不满足）——同样是断言失败，不是编译错误。失败行 `NudgeRepositoryTest.java:310`。

```
[ERROR] com.kuajing.backend.nudge.NudgeRepositoryTest.todayServiceWindowCatchesNudgeAtLastSecondOfDay -- Time elapsed: 0.015 s <<< FAILURE!
java.lang.AssertionError: 
[生产当天窗口必须覆盖当天最后一秒内的时刻（今天 23:59:59.600 触发的提醒必须查得到）] 
Expecting Optional to contain a value but it was empty.
	at com.kuajing.backend.nudge.NudgeRepositoryTest.todayServiceWindowCatchesNudgeAtLastSecondOfDay(NudgeRepositoryTest.java:310)
```

## 2. 观测到的读数

### 2.1 T2 用例（日志第 81–84 行）

| 读法 | 原值 |
| --- | --- |
| JPA 写入值 | `2026-12-10T23:59:59.600` |
| 库内字面值（`SELECT CAST(triggered_at AS CHAR)`） | `2026-12-10 16:00:00` |
| `JdbcTemplate` 读 `LocalDateTime` | `2026-12-10T16:00` |
| JPA 读回值（`flush()` + `clear()` 后 `findById`） | `2026-12-11T00:00` |

事实说明（不夸大、不含糊）：

- **库内字面值已进位**：写入的本地 `23:59:59.600` 按连接串 `serverTimezone=UTC` 以 UTC 存为 `15:59:59.600`，`DATETIME(0)` 对亚秒**四舍五入**（阈值 `.500`），把 `.600` 进位成整点 `16:00:00`——库里的秒位已不是写入的那一秒。
- **JPA 读回值跨日**：换算回本地后是 `2026-12-11T00:00`，日期是**明天**（断言期望 `2026-12-10`，实际 `2026-12-11`）。
- 需要注意的细节：库内字面值**自身的日期部分仍是 `2026-12-10`**（它是 UTC 字面值，比本地早 8 小时）；跨日发生在「JPA 读回换算回本地」这一侧。这与 `database.md §7`「同一个时间列两种读法相差 8 小时」一致——判定「这条记录算哪天」不能直接拿库内字面值的日期部分下结论。

### 2.2 T4 用例（日志第 91–92 行）

| 读法 | 原值 |
| --- | --- |
| JPA 写入值 | `2026-12-10T23:59:59.600` |
| 生产现行窗口 `[今天 00:00:00, 今天 23:59:59]` 查询结果 | `MISS`（`Optional.empty`） |

## 3. 汇总行与上下文次数

- 该类现在的用例条数：**5**（原有 3 条 + 本轮新增 2 条）
- 汇总行：`[ERROR] Tests run: 5, Failures: 2, Errors: 0, Skipped: 0`
- `Tomcat started on port` 出现次数：**1**（日志第 68 行：`Tomcat started on port 14633 (http) with context path '/'`）
  - 本轮按指令**只跑这一个类**，因此该计数只能证明「本类自身未拆出第二个上下文」；全量日志 7 次的判据属于 T8 全量回归范围，本轮未跑全量，不据此下「上下文未分裂」的结论。
  - 类级注解（`@NoVendorKeysSpringBootTest` / `@TestPropertySource(properties = RepoTestFixtures.DDL_VALIDATE)` / `@Transactional`）本轮零改动，见第 4 节 diff 自证。

## 4. 零改动自证

- `git diff --exit-code -- backend/src/main` → **退出码 0**（`src/main` 零改动，含 `schema.sql` / `application.yml` / Repository / Service）。
- 测试文件 diff：`1 file changed, 75 insertions(+)`，**0 处删除行**——未触碰既有 3 条用例（含 `observation2`）、未改类级注解、未新增字段/辅助方法/常量/导入。
- **未执行任何 DDL**：跑后只读复查 `information_schema.COLUMNS`，四个时间列 `DATETIME_PRECISION` 仍全为 `0`（`nudge.triggered_at` / `goal.created_at` / `goal.archived_at` / `check_in.recorded_at`）。
- 零残留（类级 `@Transactional` 回滚生效）：跑后只读复查 `goal` 中 `user_id LIKE 'repo-test-user%'` = 0 行、`nudge` = 0 行、`check_in` = 0 行、`user_settings` = 1 行（仅 `data.sql` 种子行）。

## 5. 备注

- Maven 日志中 `testCompile` 打印 `Nothing to compile - all classes are up to date.`：本次执行用到的 `target/test-classes/com/kuajing/backend/nudge/NudgeRepositoryTest.class`（生成时间 18:03:45，晚于源码 18:03:44）已含两条新方法——`javap -p` 列出 5 个 `void` 测试方法，栈轨迹行号 `279` / `310` 也只存在于新增代码中，可确认 RED 来自本轮新增用例。
- 两条用例均未使用 `@Disabled` / `@Ignore` / `assumeTrue`，未放宽任何断言；T4 只调用类里已有的 `findWithServiceWindow`，未引用尚不存在的半开区间方法名。
