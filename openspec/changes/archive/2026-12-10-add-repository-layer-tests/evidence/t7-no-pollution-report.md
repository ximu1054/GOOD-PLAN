# T7 与既有业务数据共存的安全核对（Scenario 8：不改动既有业务数据）

结论先行：**业务数据零污染**——四张表既有行逐字不变、造数零残留、测试代码零 `UPDATE`/`DELETE`、零写死主键。
但快照里的 `AUTO_INCREMENT` 一列是**缓存旧值，不能作为证据**（详见 §5，这是本次核对中一个必须自我纠正的读数陷阱）。

快照文件：
- `evidence/db-snapshot-01-t7-before.txt`（跑取数测试**前**，3335 字节）
- `evidence/db-snapshot-02-t7-after.txt`（跑取数测试**后**，3335 字节）
- `evidence/db-snapshot-03-final-residue-check.txt`（**全部工作结束后的终态复核**，显式 `COUNT(*)` + 实时 `AUTO_INCREMENT`）
- `evidence/db-snapshot-00-baseline.txt`（T1 之前的库现状基线）

连接信息取自 `backend/src/main/resources/application.yml` 默认值；mysql 客户端 `C:\Program Files\MySQL\MySQL Server 8.4\bin\mysql.exe`；**全程只读 `SELECT`（外加一条 `SET SESSION information_schema_stats_expiry=0`，仅影响本会话的统计缓存，不写任何数据）**。

---

## 1. 前后快照逐字比对

两次快照各 3335 字节。`Compare-Object` 逐行比对结果：**只有 1 行不同**，即墙上时钟行（这是必然的，两次导出相隔 7 秒）：

```
before: | SYSTEM | SYSTEM | 2026-12-10 15:13:59 | 2026-12-10 07:13:59 |
after : | SYSTEM | SYSTEM | 2026-12-10 15:14:06 | 2026-12-10 07:14:06 |
```

过滤掉该行后，两份快照的 SHA256 **完全相同**：

```
19B5D270868481FABE4E6922454D9847116BE72778D11D8D43B23EF7086C0C18   (before，去时钟行)
19B5D270868481FABE4E6922454D9847116BE72778D11D8D43B23EF7086C0C18   (after ，去时钟行)
```

### 快照覆盖的既有业务行（全字段，前后逐字一致）

```
| id   | user_id  | title              | status   | created_at          | archived_at         |
|    1 | dev-user | 每天背单词         | archived | 2026-12-08 17:58:31 | 2026-12-08 10:49:48 |
| 9005 | dev-user | 早上复盘           | archived | 2026-12-08 10:49:48 | 2026-12-09 04:58:58 |
| 9006 | dev-user | 每天喝一口水       | active   | 2026-12-09 04:58:58 | NULL                |

| id   | nudge_enabled |
|  1   |             1 |

| goal_rows | check_in_rows | nudge_rows | user_settings_rows |
|         3 |             0 |          0 |                  1 |
```

`goal` 全字段导出包含 `description` / `mini_action` / `anchor` 等长文本列，均逐字一致（见快照文件第 6–12 行）。

> **快照读法说明（重要）**：快照脚本用 `--table` 模式执行，**返回 0 行的查询不产生任何输出**。因此快照中"看不到 `check_in` 全表导出 / `nudge` 全表导出 / `repo-test-user` 残留 / `check_in` 孤儿行 / `nudge` 孤儿行"这几段，**恰恰意味着它们都是 0 行**。
> 但"没有输出"属消极证据（理论上也可能查询报错）。为消除这层歧义，§2 用显式 `COUNT(*)` 把每个 0 打成**正数读数**。

---

## 2. 终态残留复核：显式 `COUNT(*)`（`db-snapshot-03-final-residue-check.txt`）

在 T1–T10 全部工作结束后（即两个环境的两次全量回归都跑完之后）做的终态复核：

```
| goal_repo_test_user | goal_repo_test_user_prefix | check_in_total | nudge_total | user_settings_beyond_id1 |
|                   0 |                          0 |              0 |           0 |                        0 |

| check_in_orphans | nudge_orphans |
|                0 |             0 |
```

逐项含义：

| 读数 | 值 | 说明 |
| --- | --- | --- |
| `goal_repo_test_user` | **0** | 造数用的 `user_id = 'repo-test-user'` 在 `goal` 表中查不到任何行 → 已全部回滚 |
| `goal_repo_test_user_prefix` | **0** | 用 `LIKE 'repo-test-user%'` 连 T2 用例 2 的另一个 user（`repo-test-user-other`）一并核，也是 0 行 |
| `check_in_total` | **0** | 全表 0 行，与跑前基线一致（跑前也是 0） |
| `nudge_total` | **0** | 全表 0 行，与跑前基线一致（跑前也是 0） |
| `user_settings_beyond_id1` | **0** | T4 用例 3 自己 INSERT 的那条新行（当时 `id=2`）已回滚，表里只剩既有的 `id=1` |
| `check_in_orphans` / `nudge_orphans` | **0** / **0** | 没有任何"父目标已消失但子行还在"的孤儿数据 |

既有业务行终态仍为 3 条，全字段与基线一致；`user_settings(id=1).nudge_enabled` 仍为 `1`（**未被 UPDATE**）：

```
| id   | user_id  | title              | status   | created_at          | archived_at         |
|    1 | dev-user | 每天背单词         | archived | 2026-12-08 17:58:31 | 2026-12-08 10:49:48 |
| 9005 | dev-user | 早上复盘           | archived | 2026-12-08 10:49:48 | 2026-12-09 04:58:58 |
| 9006 | dev-user | 每天喝一口水       | active   | 2026-12-09 04:58:58 | NULL                |

| id   | nudge_enabled |
|  1   |             1 |
```

### 关于"自己插入拿到的 goalId"（tasks T7 第 2 条要求）

测试运行期分配过的 id（从 RED/GREEN 日志可见）包括 `goal` 9015/9016/9024/9025/9030/9031/9036/9037、`nudge` 15/18/20/24/25 等。终态 `MAX(id)` 读数证明这些 id 上**没有任何行**：

```
| goal_max_id | check_in_max_id | nudge_max_id | user_settings_max_id |
|        9006 |               0 |            0 |                    1 |
```

`goal_max_id = 9006` 就是既有业务行的最大 id，说明所有 >9006 的测试插入行都已消失；`check_in_max_id` / `nudge_max_id` 为 0（空表）；`user_settings_max_id = 1`（只剩既有行）。

---

## 3. 测试代码 diff 抽查（tasks T7 第 3 条）

抽查范围：`RepoTestFixtures.java`、`GoalRepositoryTest.java`、`CheckInRepositoryTest.java`、`NudgeRepositoryTest.java`。

### 3.1 无 `UPDATE` / `DELETE` 语句

关键字 `\b(UPDATE|DELETE|INSERT)\b` 共 5 处命中，**全部位于 `NudgeRepositoryTest.java` 的类 javadoc 与行内注释**，无一处是可执行语句：

```
NudgeRepositoryTest.java:35: * <p><b>本类对 {@code user_settings} 只做 INSERT 与 SELECT，绝不 UPDATE 既有行</b>：
NudgeRepositoryTest.java:38: * UPDATE，与 design 2.4 / 本次执行的硬性安全边界（禁止 UPDATE / DELETE 任何既有行）直接冲突。
NudgeRepositoryTest.java:39: * 故本类改为：id=1 只读回验证映射，可写性用一条<b>自己 INSERT 的新行</b>验证（id 由
NudgeRepositoryTest.java:199: * <p>不 UPDATE 既有的 id=1（见类注释）：id=1 只读回验证映射；可写性用一条自己 INSERT 的新行验证，
NudgeRepositoryTest.java:212: // 可写性：INSERT 一条自己的新行（id 现算，不写死），写入 false 再读回
```

### 3.2 全部 8 处 `jdbcTemplate` SQL 字面量均为只读 `SELECT`

```
CheckInRepositoryTest.java:250: "SELECT CAST(recorded_at AS CHAR) FROM check_in WHERE id = ?"
CheckInRepositoryTest.java:252: "SELECT CAST(actual_date AS CHAR) FROM check_in WHERE id = ?"
CheckInRepositoryTest.java:305: "SELECT COUNT(*) FROM check_in WHERE goal_id = ? AND actual_date = ?"
NudgeRepositoryTest.java:157:   "SELECT CAST(triggered_at AS CHAR) FROM nudge WHERE id = ?"
NudgeRepositoryTest.java:159:   "SELECT triggered_at FROM nudge WHERE id = ?"
NudgeRepositoryTest.java:214:   "SELECT COALESCE(MAX(id), 0) + 1 FROM user_settings"
NudgeRepositoryTest.java:221:   "SELECT CAST(nudge_enabled AS CHAR) FROM user_settings WHERE id = ?"
NudgeRepositoryTest.java:235:   "SELECT CAST(nudge_enabled AS CHAR) FROM user_settings WHERE id = 1"
```

无任何 `jdbcTemplate.update(...)` 调用；写操作全部经仓储 `save()`（JPA `INSERT`），且都在类级 `@Transactional` 内回滚。

### 3.3 无写死主键 id

`setId(` 在四个文件中只出现 **1 次**：

```
NudgeRepositoryTest.java:213: Long newId = jdbcTemplate.queryForObject("SELECT COALESCE(MAX(id), 0) + 1 FROM user_settings", Long.class);
NudgeRepositoryTest.java:216: created.setId(newId);
```

id 由 `MAX(id)+1` **现算**，不是字面量。其余所有造数（`goal` / `check_in` / `nudge`）都不设 id，交给数据库自增。

### 3.4 内建自检：用例结束时反查既有行未被改动

`NudgeRepositoryTest.java:234-235` 在断言自己新行的同时，**反过来断言既有 `id=1` 的值没变**：

```java
assertThat(jdbcTemplate.queryForObject(
        "SELECT CAST(nudge_enabled AS CHAR) FROM user_settings WHERE id = 1", String.class))
    .as("既有行 id=1 未被本用例改动").isEqualTo(existing.get().getNudgeEnabled() ? "1" : "0");
```

这条断言把"禁止 UPDATE 既有行"从**人工纪律**变成了**用例自身的红绿条件**——将来谁改成 UPDATE id=1，这条用例会红。

### 3.5 无跳过/放宽

`@Disabled` / `@Ignore` / `assumeTrue` / `@EnabledIf` 抽查结果：**0 处命中**。

---

## 4. 隔离手段复核（design §2.4 四条边界）

| 边界 | 实现 | 证据 |
| --- | --- | --- |
| 造数一律用独立 `user_id` | `RepoTestFixtures.USER_ID = "repo-test-user"`；带 `goalId` 的查询用自己插入拿到的 id | §2 `goal_repo_test_user = 0` |
| 类级 `@Transactional` 回滚 | 三类均有 `@Transactional`（`org.springframework.transaction.annotation.Transactional`） | §2 全部残留读数为 0；T1 探针另用**事务外**原生连接复查过回滚（见 `t1-probe-report.md`） |
| 只 INSERT，禁止 UPDATE/DELETE 既有行 | 见 §3.1–3.2、§3.4 | 快照逐字一致 + 内建自检断言 |
| 禁止写死主键、禁止断言全表行数 | 见 §3.3；三类用例**没有任何**对 `goal`/`check_in`/`nudge` 全表 `COUNT(*)` 的断言 | `CheckInRepositoryTest.java:305` 的 `COUNT(*)` 带 `WHERE goal_id = ? AND actual_date = ?`，只数自己造的行 |
| 不依赖既有业务行内容 | 所有断言只涉及自己造的行；既有 3 条 `dev-user` 目标既不进入断言视野，也不被任何查询命中（`user_id` 不同） | 用例断言的 id 全部来自 `save()` 返回值 |

---

## 5. 必须自我纠正的一处读数陷阱：`AUTO_INCREMENT` 不是证据

两次快照的 `AUTO_INCREMENT` 段**前后完全相同**：

```
| check_in | 9008 |   | goal | 9007 |   | nudge | 10 |
```

但终态用 `SET SESSION information_schema_stats_expiry = 0` 取**实时**值，结果完全不同：

```
| check_in | 9104 |   | goal | 9126 |   | nudge | 52 |
```

**原因**：MySQL 8.0+ 的 `information_schema_stats_expiry` 默认 86400 秒，`information_schema.TABLES.AUTO_INCREMENT` 返回的是**缓存统计值**，不是实时计数器。快照前后相同纯粹因为读的是同一份缓存，**它既不能证明"没插入过"，也不能证明"插入过"**。

**实时值说明的事实**：自增计数器确实前进了（`goal` 9007 → 9126，`check_in` 9008 → 9104，`nudge` 10 → 52）。这是 InnoDB 的既定行为——**回滚掉的 INSERT 也会消耗自增值，不会退回**。

### 这算不算"碰脏业务数据"？

**不算数据污染，但属应当如实披露的副作用**：

- 计数器不是行数据。`MAX(id)` 与全字段快照证明**没有任何行被增/改/删**，Scenario 8 的要求（"执行前已存在的业务行行数与字段内容逐字不变；用例自己造的行已全部回滚消失"）**完全满足**。
- 副作用的实际影响：将来用户新建目标时，拿到的 id 会比"没跑过测试"的情形更大（例如从 9126 起而不是 9007 起）。id 在本项目中是不透明主键，前端与 API 契约都不对其连续性做任何假设，故无功能影响。
- 但这意味着**反复跑取数测试会持续推进业务库的自增计数器**。若将来在意 id 的观感（例如演示数据希望 id 紧凑），需要另立方案（如改用独立测试库），属 design §9 第 1 条已挂起的议题。

**教训（已写进 §1 快照读法说明）**：任何以 `information_schema` 统计列为依据的断言都必须先 `SET SESSION information_schema_stats_expiry = 0`，否则读到的是缓存。这与 T1 探针踩过的"JPA 一级缓存导致假读数"是同一类陷阱——**读数之前先确认读的是不是真值**。

---

## 6. T7 验收对照

| tasks T7 验收项 | 结果 |
| --- | --- |
| 两次快照逐字一致 | ✅ 去墙上时钟行后 SHA256 相同（`19B5D270…C0C18`） |
| 用例自己造的行已全部消失（按 `repo-test-user` 与自己插入的 goalId 查，应为 0 行） | ✅ 显式 `COUNT(*)` 全为 0；`MAX(id)` 证明测试期 id 上无行 |
| diff 抽查：无 `UPDATE`/`DELETE` 语句 | ✅ 关键字命中全在注释；8 处 SQL 字面量全为 `SELECT` |
| diff 抽查：无写死的主键 id | ✅ `setId(` 仅 1 处，id 由 `MAX(id)+1` 现算 |
| 只读查询，不得对业务库做任何写操作（指快照脚本本身） | ✅ 快照与复核脚本只含 `SELECT` 与一条会话级 `SET`（不写数据） |
| 不一致就必须回 T2–T4 修到干净 | — 未触发（无不一致） |

**Scenario 8 成立。**

---

## 7. 加固后复跑（T11 代码审查建议项 2 / 3 执行后，2026-12-10）

> 本节是 **T11 两项代码加固之后的独立复跑**，不是 §1–§6 那次原始核对的重复叙述。
> §1–§6 的结论与数据保持原样不动（包括其中的行号，它们是 T7 当时的事实）。

### 7.1 本轮改了什么（只改测试侧，且不改任何断言）

| 加固 | 内容 | 对行为的影响 |
| --- | --- | --- |
| A | 给 `CheckInRepositoryTest.observation6_sameGoalAndDateTwoRows_…` 的方法 javadoc 补一段「断言性质声明」（11 行，现 `:290-300`） | **零**。只改注释，断言 / 方法名 / 逻辑 全未动 |
| B | 三处 `@TestPropertySource(properties = "spring.jpa.hibernate.ddl-auto=validate")` 改为引用新常量 `RepoTestFixtures.DDL_VALIDATE` | **应零**。注解值仍是同一编译期常量字串，上下文缓存键不变 |

加固 B 的判据不是「测试是否全绿」（上下文被拆分时测试也会全绿），而是
**`Tomcat started on port` 的出现次数**。实测：

- 单跑三个取数类（`mvn -o test "-Dtest=GoalRepositoryTest,CheckInRepositoryTest,NudgeRepositoryTest"`）：
  `Tests run: 12, Failures: 0, Errors: 0, Skipped: 0` + `BUILD SUCCESS`，`Tomcat started on port` = **1 次**
  → 三类仍共享同一个上下文（日志：`t11-hardening-3classes.log`）。
- 双环境全量重跑（日志已覆盖写入 `t10-mvn-full-with-keys.log` / `t10-mvn-full-no-keys.log`）：
  两份均为 `[INFO] Tests run: 359, Failures: 0, Errors: 0, Skipped: 0` + `[INFO] BUILD SUCCESS`，
  `Tomcat started on port` 均为 **7 次**（与加固前相同，未拆分），测试类数均 42，`[ERROR]` 行 0 条。
  首行分别为 `PROBE DASHSCOPE=True(len=35) BOCHA=False AMAP=False` 与 `PROBE DASHSCOPE=False BOCHA=False AMAP=False`。

### 7.2 业务库复核（只读查询，快照：`db-snapshot-04-post-hardening.txt`）

跑完上述全量后直连库复核，`mysql` 客户端退出码 0，stderr 只有密码告警：

| 核对项 | 期望 | 实测 |
| --- | --- | --- |
| `goal` 行数 | 3 | **3**（id `1` / `9005` / `9006`） |
| `goal` 全字段与基线逐字一致 | 一致 | **一致**（见下方字节比对） |
| `check_in` 行数 | 0 | **0** |
| `nudge` 行数 | 0 | **0** |
| `user_settings` | 仅 id=1 | **仅 id=1**（`nudge_enabled = 1`） |
| `goal WHERE user_id LIKE 'repo-test-user%'` | 0 | **0** |
| `check_in` / `nudge` 中挂在 `repo-test-user%` 目标下的行 | 0 / 0 | **0 / 0** |
| `check_in` / `nudge` 孤儿行 | 0 / 0 | **0 / 0** |
| `MAX(id)`：goal / check_in / nudge / user_settings | 9006 / 0 / 0 / 1 | **9006 / 0 / 0 / 1** |

**逐字节比对**（取代肉眼判断）：两份快照的第 6–22 行（= `goal` 全字段表 +
`user_settings` + 四表行数；第 1–5 行是墙上时钟，必然不同，故排除）各 2376 字节，
内容 **byte-identical = true**，SHA256 均为：

```
22e648341048399f6c6b7941c23c9493d696c7058ed7fe4c87d723d7e54c1b52
```

### 7.3 自增计数器（§5 已备案的副作用，本轮再次前进）

用 `SET SESSION information_schema_stats_expiry = 0` 取实时值：

| 表 | T7 当时 | 加固后复跑 | |
| --- | --- | --- | --- |
| `goal` | 9126 | **9202** | +76 |
| `check_in` | 9104 | **9168** | +64 |
| `nudge` | 52 | **76** | +24 |

这是本轮又跑了三次取数测试（1 次三类 + 2 次全量）的必然结果，属 §5 已说明的
「回滚掉的 INSERT 也消耗自增值」——**不是数据污染**：上表的行数、`MAX(id)` 与全字段字节比对
已证明没有任何行被增 / 改 / 删。Scenario 8 仍完全满足。

### 7.4 代码抽查复跑（§3 同一口径，行号已更新）

| 抽查 | 结果 |
| --- | --- |
| `\b(UPDATE\|DELETE\|INSERT)\b` | **5 处**，仍全在 `NudgeRepositoryTest.java` 的注释里（`:35 / :38 / :39 / :199 / :212`），无一条可执行语句 |
| `"SELECT` 字面量 | **8 处**，全为只读 SELECT：`CheckInRepositoryTest.java:250 / :252 / :316`、`NudgeRepositoryTest.java:157 / :159 / :214 / :221 / :235` |
| `jdbcTemplate.update` / `.execute` / `.batchUpdate` | **0 处** |
| `setId(` | **1 处**（`NudgeRepositoryTest.java:216`，id 由 `MAX(id)+1` 现算） |
| `@Disabled` / `@Ignore` / `assumeTrue` / `@EnabledIf` | **0 处** |

⚠️ **一处行号已偏移（如实记）**：§3.2 与 §4 里引的 `CheckInRepositoryTest.java:305`
（`SELECT COUNT(*) FROM check_in WHERE goal_id = ? AND actual_date = ?`）现在在 **`:316`**。
原因是加固 A 给 `observation6` 的方法 javadoc 补了 11 行，把方法体整体下推。
§3.2 / §4 的引文是 T7 当时的真实输出，**不回改历史证据**；当前行号以本节为准。
同理，`t5-falsification-report.md` §2 的 MUT-C6 `:303` 现为 `:314`（已在该文件里就地订正）。
NudgeRepositoryTest 的行号未变（加固 B 是原地替换，未增减行数）。

### 7.5 本节结论

加固 A / B 后：12 条取数用例全绿、全上下文启动数仍为 **7**（未拆分）、双环境全量各 **359/0/0** +
`BUILD SUCCESS`、业务库 **零污染**（全字段字节级一致、造数零残留）、代码抽查全部复现。
**Scenario 8 在加固后仍然成立。**

