# T8 测试代码纪律抽查（`backend/src/test/java`）

结论先行：**未发现任何 `UPDATE` / `DELETE` / `TRUNCATE` 真实 SQL，未发现写死主键的真库造数，真库造数仍只用 `repo-test-user` / `repo-test-user-other` 前缀，`RepoTestFixtures.DDL_VALIDATE` 在三个仓储测试类中的引用逐字一致。**

抽查方式：对 `backend/src/test/java` 下全部 47 个 `.java` 文件做 `Select-String` 全文检索（大小写不敏感），逐条给出行号与上下文，再按「注释 / Mockito 校验 / 真实 SQL / 真库写入」分类判定。

## 1. `UPDATE` / `DELETE` / `TRUNCATE` 命中清单

检索式：`\b(UPDATE|DELETE|TRUNCATE)\b`（`-CaseSensitive:$false`）。**共 11 处命中，0 处是真实 SQL，0 处触碰既有业务行。**

### 1.1 注释命中（3 处，全部在 `NudgeRepositoryTest` 的 javadoc 里）

| 位置 | 原文（去缩进） | 判定 |
| --- | --- | --- |
| `com\kuajing\backend\nudge\NudgeRepositoryTest.java:37` | `* <p><b>本类对 {@code user_settings} 只做 INSERT 与 SELECT，绝不 UPDATE 既有行</b>：` | javadoc 文本，非代码 |
| `com\kuajing\backend\nudge\NudgeRepositoryTest.java:40` | `* UPDATE，与 design 2.4 / 本次执行的硬性安全边界（禁止 UPDATE / DELETE 任何既有行）直接冲突。` | javadoc 文本，非代码 |
| `com\kuajing\backend\nudge\NudgeRepositoryTest.java:212` | `* <p>不 UPDATE 既有的 id=1（见类注释）：id=1 只读回验证映射；可写性用一条自己 INSERT 的新行验证，` | javadoc 文本，非代码 |

这三处正是该类**声明自己不做 UPDATE** 的说明，与实现一致（见 1.3）。

### 1.2 Mockito 校验命中（8 处，全是「断言没有发生删除」）

| 位置 | 原文（去缩进） | 判定 |
| --- | --- | --- |
| `com\kuajing\backend\assistant\AssistantApiTest.java:201` | `verify(goalRepository, never()).delete(any(Goal.class));` | 对 `@MockitoBean` 的 mock 做 `never()` 校验，不落库 |
| `com\kuajing\backend\assistant\AssistantApiTest.java:203` | `verify(checkInRepository, never()).delete(any(CheckIn.class));` | 同上 |
| `com\kuajing\backend\assistant\PlanProposalApiTest.java:125` | `verify(goalRepository, never()).delete(any(Goal.class));` | 同上 |
| `com\kuajing\backend\assistant\PlanRagDegradationApiTest.java:245` | `verify(goalRepository, never()).delete(any(Goal.class));` | 同上 |
| `com\kuajing\backend\assistant\PlanServiceTest.java:216` | `verify(goalRepository, never()).delete(any(Goal.class));` | 纯单测 mock，同上 |
| `com\kuajing\backend\review\ReviewApiTest.java:176` | `verify(goalRepository, never()).delete(any(Goal.class));` | 同上 |
| `com\kuajing\backend\review\ReviewApiTest.java:178` | `verify(checkInRepository, never()).delete(any(CheckIn.class));` | 同上 |
| `com\kuajing\backend\review\ReviewServiceTest.java:421` | `verify(checkInRepository, never()).delete(any(CheckIn.class));` | 纯单测 mock，同上 |

这 8 处是**反向断言**（证明被测路径没有删除），语义与「执行删除」相反，且目标全部是 mock 实例。

### 1.3 反向验证：测试里出现的全部 SQL 字面量

检索式：`"(SELECT|INSERT|UPDATE|DELETE|TRUNCATE)[^"]*"`。命中的 SQL 字面量**全部是 `SELECT`**，没有任何一条 `INSERT` / `UPDATE` / `DELETE` / `TRUNCATE` 语句：

| 位置 | SQL 字面量 |
| --- | --- |
| `checkin\CheckInRepositoryTest.java:250` | `SELECT CAST(recorded_at AS CHAR) FROM check_in WHERE id = ?` |
| `checkin\CheckInRepositoryTest.java:252` | `SELECT CAST(actual_date AS CHAR) FROM check_in WHERE id = ?` |
| `checkin\CheckInRepositoryTest.java:300` | `SELECT CAST(recorded_at AS CHAR) FROM check_in WHERE id = ?` |
| `checkin\CheckInRepositoryTest.java:302` | `SELECT CAST(actual_date AS CHAR) FROM check_in WHERE id = ?` |
| `checkin\CheckInRepositoryTest.java:367` | `SELECT COUNT(*) FROM check_in WHERE goal_id = ? AND actual_date = ?` |
| `nudge\NudgeRepositoryTest.java:166` | `SELECT CAST(triggered_at AS CHAR) FROM nudge WHERE id = ?` |
| `nudge\NudgeRepositoryTest.java:168` | `SELECT triggered_at FROM nudge WHERE id = ?` |
| `nudge\NudgeRepositoryTest.java:227` | `SELECT COALESCE(MAX(id), 0) + 1 FROM user_settings` |
| `nudge\NudgeRepositoryTest.java:234` | `SELECT CAST(nudge_enabled AS CHAR) FROM user_settings WHERE id = ?` |
| `nudge\NudgeRepositoryTest.java:248` | `SELECT CAST(nudge_enabled AS CHAR) FROM user_settings WHERE id = 1`（**只读既有行**） |
| `nudge\NudgeRepositoryTest.java:276` | `SELECT CAST(triggered_at AS CHAR) FROM nudge WHERE id = ?` |
| `nudge\NudgeRepositoryTest.java:278` | `SELECT triggered_at FROM nudge WHERE id = ?` |
| `assistant\AssistantApiTest.java:228` / `PlanDraftApiTest.java:137` / `PlanIntentOfferApiTest.java:128` / `PlanProposalApiTest.java:151` / `PlanRagDegradationApiTest.java:249` / `review\ReviewApiTest.java:206` / `weather\WeatherApiTest.java:76` | `SELECT COUNT(*) FROM ` + table（**只读行数核对**） |

（`AssistantApiTest:157`、`AssistantServiceTest:478/494`、`PlanDraftApiTest:103`、`PlanProposalApiTest:110`、`PlanRagDegradationApiTest:188`、`WeatherApiTest:60` 里的 `"SELECT"` 是 `doesNotContain("SELECT")` 断言用的字符串常量，不是 SQL。）

### 1.4 其它写入通道

- `createQuery` / `createNativeQuery` / `@Modifying` / `TRUNCATE`：**0 处命中**。
- `@Sql` / `spring.sql.init` 覆盖 / 其它 `ddl-auto` 取值：**0 处**（全仓唯一的 `ddl-auto` 属性是 `RepoTestFixtures.DDL_VALIDATE` 的 `validate`）。
- 真库写入只经 JPA 仓储 `save` / `saveAndFlush`，且全部落在类级 `@Transactional` 的三个仓储测试类里（跑完回滚）：
  - `goal\GoalRepositoryTest.java:60` `goalRepository.save(RepoTestFixtures.goal(...))`
  - `checkin\CheckInRepositoryTest.java:68` `goalRepository.save(RepoTestFixtures.goal(...))`
  - `checkin\CheckInRepositoryTest.java:83` `checkInRepository.save(record)`
  - `nudge\NudgeRepositoryTest.java:71` `goalRepository.save(RepoTestFixtures.goal(...))`
  - `nudge\NudgeRepositoryTest.java:84` `nudgeRepository.save(nudge)`
  - `nudge\NudgeRepositoryTest.java:231` `userSettingsRepository.saveAndFlush(created)`
- 其余所有 `.save(...)` / `.delete(...)` 命中都是 `verify(mock, ...)` 或 `when(mock.save(...))`，目标为 mock 实例，不落库。

## 2. 写死主键的造数

**结论：真库造数 0 处写死主键。** 唯一的例外是任务允许的那一条 `user_settings` 新行，其 id 由 `SELECT COALESCE(MAX(id), 0) + 1 FROM user_settings` 现算。

| 位置 | 原文 | 是否真库写入 | 判定 |
| --- | --- | --- | --- |
| `nudge\NudgeRepositoryTest.java:229` | `created.setId(newId);`（`newId` 来自 `:227` 的 `SELECT COALESCE(MAX(id), 0) + 1 FROM user_settings`） | 是（`saveAndFlush`，类级 `@Transactional` 回滚） | **允许的例外**：主键现算，不写死 |
| `nudge\NudgeRepositoryTest.java:218` | `userSettingsRepository.findById(1L)` | 否 | **只读**既有 `user_settings(id=1)`，符合允许项 |
| `nudge\NudgeRepositoryTest.java:248` | `SELECT CAST(nudge_enabled AS CHAR) FROM user_settings WHERE id = 1` | 否 | **只读**既有行，符合允许项 |
| `goal\GoalRepositoryTest.java` / `checkin\CheckInRepositoryTest.java` | （无任何 `.setId(` 调用） | 是 | 主键全部由库自增分配，**未写死** |
| `nudge\NudgeRepositoryTest.java:84` `nudgeRepository.save(nudge)` | `saveNudge` 内不调用 `setId` | 是 | 主键由库自增分配，**未写死** |

其余 19 处 `.setId(...)` 命中全部位于**不落库**的类里（纯单测或仓储被 `@MockitoBean` 替换），只是给内存对象一个 id 供 mock 打桩/断言用，不构成真库造数：

`assistant\AssistantApiTest.java:63`（`GOAL_ID`）、`assistant\AssistantServiceTest.java:71`（`GOAL_ID`）、`assistant\PlanIntentOfferRagApiTest.java:78`（`1L`）、`assistant\PlanProposalApiTest.java:53`（`1L`）、`assistant\PlanRagDegradationApiTest.java:82`（`1L`）、`assistant\PlanServiceTest.java:181`（`1L`）、`checkin\CheckInServiceTest.java:37/113/191`、`goal\GoalServiceTest.java:35/61`、`nudge\NudgeServiceTest.java:57/72/107`、`rejoin\RejoinServiceTest.java:36`、`review\ReviewApiTest.java:55`、`review\ReviewServiceTest.java:51`、`stats\ProgressServiceTest.java:37`、`stats\StatsServiceTest.java:34`、`today\TodayServiceTest.java:32`。

## 3. 造数用的 `user_id` 字面量

**真库造数（三个仓储测试类 + `RepoTestFixtures`）只出现两个 `user_id` 字面量，且都带 `repo-test-user` 前缀：**

| 位置 | 字面量 |
| --- | --- |
| `com\kuajing\backend\RepoTestFixtures.java:22` | `public static final String USER_ID = "repo-test-user";` |
| `com\kuajing\backend\RepoTestFixtures.java:25` | `public static final String OTHER_USER_ID = "repo-test-user-other";` |
| `goal\GoalRepositoryTest.java:48` | `private static final String USER = RepoTestFixtures.USER_ID;` |
| `checkin\CheckInRepositoryTest.java:51` | `private static final String USER = RepoTestFixtures.USER_ID;` |
| `nudge\NudgeRepositoryTest.java:52` | `private static final String USER = RepoTestFixtures.USER_ID;` |

三个仓储测试类**没有任何内联的 `user_id` 字符串**，一律经 `RepoTestFixtures.USER_ID` / `OTHER_USER_ID` 传入 `RepoTestFixtures.goal(...)`。

**不落库的类里出现的 `user_id` 字面量（仅 `"dev-user"`，全部用于 mock / 内存对象，不进库）：**

`assistant\AssistantApiTest.java:64`、`assistant\AssistantServiceTest.java:44,72`、`checkin\CheckInServiceTest.java:38`、`goal\GoalServiceTest.java:28,36`、`nudge\NudgeServiceTest.java:58`、`rejoin\RejoinServiceTest.java:37`、`review\ReviewApiTest.java:56`、`review\ReviewServiceTest.java:30,52`、`stats\ProgressServiceTest.java:38`、`stats\StatsServiceTest.java:35`、`today\TodayServiceTest.java:33`。

这些类里 `GoalRepository` / `CheckInRepository` 要么是 `@Mock`（纯单测），要么是 `@MockitoBean`（`AssistantApiTest`、`ReviewApiTest`、`PlanProposalApiTest`、`PlanIntentOfferRagApiTest`、`PlanRagDegradationApiTest`），因此 `"dev-user"` 只是一个内存对象的字段值，不会被写进库。跑后快照里 `goal` 表仍然只有 3 条 `dev-user` 既有行、无新增行，与此一致。

## 4. `RepoTestFixtures.DDL_VALIDATE` 在三个仓储测试类里的引用

**结论：逐字一致，且都是引用同一个常量（不存在内联字串漂移）。**

| 位置 | 原文 |
| --- | --- |
| `com\kuajing\backend\RepoTestFixtures.java:50` | `public static final String DDL_VALIDATE = "spring.jpa.hibernate.ddl-auto=validate";` |
| `com\kuajing\backend\goal\GoalRepositoryTest.java:41` | `@TestPropertySource(properties = RepoTestFixtures.DDL_VALIDATE)` |
| `com\kuajing\backend\checkin\CheckInRepositoryTest.java:44` | `@TestPropertySource(properties = RepoTestFixtures.DDL_VALIDATE)` |
| `com\kuajing\backend\nudge\NudgeRepositoryTest.java:48` | `@TestPropertySource(properties = RepoTestFixtures.DDL_VALIDATE)` |

三处的类级注解组合也完全一致：`@NoVendorKeysSpringBootTest` + `@TestPropertySource(properties = RepoTestFixtures.DDL_VALIDATE)` + `@Transactional`，且**三个类都没有 `@MockitoBean`**。

旁证：全量两跑的 `Tomcat started on port` 计数均为 **7**，与 `RepoTestFixtures` javadoc 里「当前应为 7」的判据一致，说明上下文缓存键没有因属性组合变化而分裂。

## 5. 结论

1. `UPDATE` / `DELETE` / `TRUNCATE`：11 处命中全部是 javadoc 注释（3 处）或 Mockito `never()` 反向校验（8 处）；测试中的 SQL 字面量 100% 是 `SELECT`；**无任何真实写库 DML，不触碰既有业务行**。
2. 写死主键的真库造数：**0 处**；唯一的 `user_settings` 新行主键由 `SELECT COALESCE(MAX(id),0)+1` 现算，`findById(1L)` 与 `WHERE id = 1` 均为只读。
3. 真库造数的 `user_id` 字面量只有 `repo-test-user` 与 `repo-test-user-other` 两个，均带 `repo-test-user` 前缀。
4. `RepoTestFixtures.DDL_VALIDATE` 在 `GoalRepositoryTest` / `CheckInRepositoryTest` / `NudgeRepositoryTest` 中的引用**逐字一致**（同一常量引用，无内联字串）。
