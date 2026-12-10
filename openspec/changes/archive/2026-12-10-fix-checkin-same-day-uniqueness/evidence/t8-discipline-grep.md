# T8 纪律抽查（测试代码是否守住安全边界）

抽查范围：`backend/src/test` 全量；重点是本变更新增 / 改写的三处（`CheckInRepositoryTest` 的 T2 新用例与 T6 改写用例、`CheckInServiceTest` 的 T4 新用例）。

## 1. `UPDATE` / `DELETE` / `TRUNCATE` —— 11 处命中，0 处是真实 SQL

| 位置 | 性质 |
| --- | --- |
| `NudgeRepositoryTest:37` / `:40` / `:217` | javadoc 说明（正是声明「绝不 UPDATE 既有行」的那几句） |
| `ReviewServiceTest:421` | `verify(checkInRepository, never()).delete(...)` Mockito 反向断言 |
| `ReviewApiTest:176` / `:178` | 同上 |
| `AssistantApiTest:201` / `:203` | 同上 |
| `PlanProposalApiTest:125` | 同上 |
| `PlanServiceTest:216` | 同上 |
| `PlanRagDegradationApiTest:245` | 同上 |

**0 处是真实 SQL 语句**；与变更三 T8 的抽查结论一致（3 处 javadoc + 8 处 Mockito 反向断言）。

## 2. 写库通道全为 0

| 模式 | 命中数 |
| --- | --- |
| `createQuery` / `createNativeQuery` | **0** |
| `@Modifying` | **0** |
| `@Sql(` | **0** |
| `jdbcTemplate.update(` / `jdbcTemplate.execute(` | **0** |
| 以 `"INSERT` / `"UPDATE` / `"DELETE` / `"TRUNCATE` / `"ALTER` 开头的 SQL 字面量 | **0** |

即：真库造数**只走 JPA `save`**（事务回滚），测试里出现的 SQL 字面量 **100% 是 `SELECT`**。

## 3. 本变更 `checkin` 包的 6 处 SQL 字面量 —— 全为 `SELECT`

| 行 | 语句 |
| --- | --- |
| `CheckInRepositoryTest:252` / `:254` | `SELECT CAST(recorded_at / actual_date AS CHAR) FROM check_in WHERE id = ?` |
| `CheckInRepositoryTest:302` / `:304` | 同上（另一条用例） |
| `CheckInRepositoryTest:381` | `SELECT COUNT(*) FROM check_in WHERE goal_id = ? AND actual_date = ?`（**T6 改写用例**的冲突后只读校验） |
| `CheckInRepositoryTest:422` | 同上（**T2 新用例**的冲突后只读校验） |

两处 `COUNT(*)` 均在唯一约束冲突**之后**执行，只读、不写库，符合 design §5「已被标记 rollback-only 的事务里不再跑 JPA 查询、不再做写库断言」。

## 4. 固定主键造数 —— 真库造数 0 处

`\.setId\(` 全仓测试共 **22 处**，逐条核过：

- **21 处**全部在 `*ServiceTest` / `*ApiTest` 里给 **mock / stub 对象**赋 id（不写库），含本变更 T4 新增的 `CheckInServiceTest:157 raced.setId(9L)`——它是 Mockito stub，**不是真库造数**。
- **1 处**是 `NudgeRepositoryTest:234 created.setId(newId)`，用的是 `SELECT COALESCE(MAX(id),0)+1` **现算**的新 id（允许项，变更三已同口径认定）。

**三个真库测试类里写死主键的为 0**：`CheckInRepositoryTest`（含本变更 T2 新用例与 T6 改写用例）**0 处** `setId(`、`GoalRepositoryTest` **0 处**、`NudgeRepositoryTest` 仅上述 1 处现算 id；goalId 一律取自己插入拿到的自增 id。

## 5. 造数前缀 —— 只用 `repo-test-user`

`repo-test-user` 全仓测试共 **7 处**命中，全部是 javadoc 说明或常量定义；真库造数的 `user_id` 一律经 `RepoTestFixtures.USER_ID` / `OTHER_USER_ID` 引用：

```
RepoTestFixtures.java:22  public static final String USER_ID = "repo-test-user";
RepoTestFixtures.java:25  public static final String OTHER_USER_ID = "repo-test-user-other";
```

本变更新增 / 改写的用例**未引入任何新的 `user_id` 字面量**（沿用 `newGoalId(...)`）。

## 6. `DDL_VALIDATE` 三处引用逐字一致

```
CheckInRepositoryTest:46   @TestPropertySource(properties = RepoTestFixtures.DDL_VALIDATE)
NudgeRepositoryTest:48     @TestPropertySource(properties = RepoTestFixtures.DDL_VALIDATE)
GoalRepositoryTest:41      @TestPropertySource(properties = RepoTestFixtures.DDL_VALIDATE)
RepoTestFixtures.java:50   public static final String DDL_VALIDATE = "spring.jpa.hibernate.ddl-auto=validate";
```

即：三个真库测试类都强制「实体 ↔ 库表结构校验」，本变更把 `schema.sql` 的索引换成唯一索引后，这条校验仍然生效（`CheckInRepositoryTest` 8 条全绿即为证）。

## 7. 日志里的 `sk-` / `Bearer` 命中 —— 全是脱敏后的掩码，无真实凭据、无出网

两跑日志的命中（Run A 4 处 `sk-` / 3 处 `Bearer`；Run B 5 处 / 3 处，多出的一处是首行 PROBE 自己打印的掩码）逐条核过来源：

| 日志行（Run A） | 掩码后文本 | 来源（测试桩写死的字符串） |
| --- | --- | --- |
| L207 | `博查出网失败 Authorization: Bearer ***` | `AssistantServiceTest:795` `thenThrow(new IllegalStateException("博查出网失败 Authorization: Bearer fake-bocha-key"))` |
| L208 | `博查 401 Authorization: Bearer *** end` | `AssistantServiceTest:814-815` `thenThrow(... "博查 401 Authorization: Bearer dXNlrMT+rIzNA==segRET end")` |
| L210 | `意图模型出网失败 sk-***` | `AssistantServiceTest:643` `thenThrow(... "意图模型出网失败 sk-FAKEINTENT999")` |
| L211 | `embedding 出网失败 Authorization: Bearer ***` | `AssistantServiceTest:524` `doThrow(... "embedding 出网失败 Authorization: Bearer sk-FAKEKEY12345")` |
| L215 | `经验意图模型出网失败 sk-***` | `AssistantServiceTest:743` `thenThrow(... "经验意图模型出网失败 sk-FAKEEXP999")` |
| L367 | `计划提案降级 … Authorization=sk-***` | `PlanRagDegradationApiTest:174` `thenThrow(... "模型出网失败 Authorization=sk-fake12345")` |

三条独立判据共同证明**无 HTTP 请求、无 401 响应、无出网、无配额消耗**：

1. 这些行全部出现在 `[INFO] Running com.kuajing.backend.assistant.AssistantServiceTest` 之后、同一 `main` 线程、毫秒级连续——是 mock 抛出的写死字符串被降级日志打印出来的。
2. **Run A（清空三个钥匙）打印出与 Run B 完全相同的行**。若真是出网，清钥匙时应走「无钥匙降级」而不是「出网失败」。
3. 日志里显示 `sk-***` / `Bearer ***` 恰恰是**脱敏生效**的证据（原始 `sk-FAKEKEY12345` / `dXNlrMT+rIzNA==segRET end` 被完整打码），正是 `degradationOnExceptionLogsWarnWithoutStackTrace` / `bearerTokenWithBase64CharsIsFullyRedacted` 这类用例要验证的东西。

旁证：`backend/data/*.json` 四个向量文件的 mtime 在两跑前后均为 2026-12-09，未被重建。
