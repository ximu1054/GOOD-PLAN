# T1 证据：库表校验 + 直连本机库 + 事务回滚 走通

**结论：走通。** `@NoVendorKeysSpringBootTest` + `@TestPropertySource(properties = "spring.jpa.hibernate.ddl-auto=validate")` + 类级 `@Transactional` 可以直连现有 `kuajing` 库；`validate` 未报出任何既有实体↔库表不一致；自增主键可用；回滚经**事务外**连接复查为 0 行。

探针类 `backend/src/test/java/com/kuajing/backend/RepoLayerProbeTest.java` 共跑 3 次（run1/run2/run3），**已删除**，不留在仓库。

## 为什么跑了 3 次

- **run1**（`t1-probe-run1.log`）：`Tests run: 2, Failures: 0`。但读数暴露探针自身有缺陷——`readBack` 打印为 `2026-12-10T14:46:51.130451400`，**纳秒与写入值一模一样**（`nanosWritten=130451400 nanosReadBack=130451400`）。而库里 `created_at` 是 `DATETIME(0)`（`dbLiteral=2026-12-10 06:46:51`，无小数秒），不可能读回纳秒。判定：`findById` 命中了 JPA 一级缓存，返回的是同一个受管实例，**根本没查库**——这条 run1 的"时间往返"读数是假的。
- **run2**（`t1-probe-run2.log`）：加 `entityManager.flush(); entityManager.clear();` 后再 `findById`，并补一条 `JdbcTemplate` 直读做对照。拿到真读数。
- **run3**（`t1-probe-run3.log`）：再把生效的 `hibernate.hbm2ddl.auto` 与连接串打出来，使"validate 通过"是可核对的输出而非口头声称。**本文件引用 run3 为准。**

## 四件事的实测输出（run3 原文）

```
PROBE|① validate=PASS context=STARTED sqlMode=ONLY_FULL_GROUP_BY,STRICT_TRANS_TABLES,NO_ZERO_IN_DATE,NO_ZERO_DATE,ERROR_FOR_DIVISION_BY_ZERO,NO_ENGINE_SUBSTITUTION
PROBE|① effective hibernate.hbm2ddl.auto=validate / spring.jpa.hibernate.ddl-auto=validate / datasource.url=jdbc:mysql://localhost:3306/kuajing?useSSL=false&serverTimezone=UTC&allowPublicKeyRetrieval=true
PROBE|② autoIncrementId=9009
PROBE|④ writtenJPA(now)        = 2026-12-10T14:49:35.572828200
PROBE|④ dbLiteral(created_at)  = 2026-12-10 06:49:36
PROBE|④ jdbcRead(LocalDateTime)= 2026-12-10T06:49:36
PROBE|④ readBackJPA(afterClear)= 2026-12-10T14:49:36
PROBE|④ nanosWritten=572828200 nanosJdbcRead=0 nanosReadBack=0
PROBE|④ delta written vs readBack = PT0.4271718S
PROBE|④ dbLiteralHourOffset(local-utc) = PT7H59M59S
PROBE|ref CAST('2026-12-10 23:59:59.600000' AS DATETIME) = 2026-12-11 00:00:00
PROBE|ref dbNow=2026-12-10 14:49:35 dbUtc=2026-12-10 06:49:35 jvmNow=2026-12-10T14:49:35.671576900
PROBE|③ outsideTxCount(user_id=repo-test-user) = 0
PROBE|③ outsideTxCount(id=9009) = 0
PROBE|③ insideTxCount(user_id=repo-test-user) = 0
[INFO] Tests run: 2, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: ... -- in com.kuajing.backend.RepoLayerProbeTest
```

上下文启动行（随机端口，不占 8080）：

```
o.s.b.w.embedded.tomcat.TomcatWebServer  : Tomcat started on port 10284 (http) with context path '/'
com.kuajing.backend.RepoLayerProbeTest   : Started RepoLayerProbeTest in 2.89 seconds (process running for 3.43)
```

### ① 上下文能起且 validate 通过

`hibernate.hbm2ddl.auto` 实际生效值为 `validate`（不是继承 `application.yml` 的 `none`），启动未抛 `SchemaManagementException`，四张表与 4 个实体（`Goal` / `CheckIn` / `Nudge` / `UserSettings`，`src/main` 下仅此 4 个 `@Entity`）全部对得上。连接串逐字为 `application.yml:8` 原值，`serverTimezone=UTC` 未被改动。

### ② 自增主键可用，未写死 id

三次跑分别拿到 `9007` / `9008` / `9009`——由库分配且逐次前进，探针代码里没有任何 `setId(...)`。基线快照（`db-snapshot-00-baseline.txt`）记录 `goal.AUTO_INCREMENT = 9007`，与首次分配值吻合。

### ③ 回滚确实发生（用事务外连接复查，避免自证）

复查**不用**测试自身的 `JdbcTemplate`（它参与同一事务，看不见"提交后"的世界），而是从连接池另取一条 `autoCommit=true` 的原生 JDBC 连接：按 `user_id='repo-test-user'` 与按刚拿到的 `id=9009` 两个维度查，均为 `0` 行；随后新事务内的 `JdbcTemplate` 复查也是 `0` 行。

### ④ 时间往返读数（T3 用例 5 / T4 用例 2 的参照基准）

| 环节 | 值 | 说明 |
| --- | --- | --- |
| JPA 写入（`LocalDateTime.now()`，JVM 时区 UTC+8） | `2026-12-10T14:49:35.572828200` | 带纳秒 |
| 库内字面值（`CAST(created_at AS CHAR)`） | `2026-12-10 06:49:36` | **UTC**，比本地早 8 小时；且 `.5728` **进位**到下一秒 |
| `JdbcTemplate` 读为 `LocalDateTime` | `2026-12-10T06:49:36` | **不换算**，等于库内字面值 |
| JPA 读回（`em.clear()` 后 `findById`） | `2026-12-10T14:49:36` | **换算回本地**，与写入值同一天同一时刻 |

由此三条硬事实，直接决定 T3/T4 观测用例怎么写：

1. **JPA 写 / JPA 读是对称的**：`written` 与 `readBack` 相差 `PT0.4271718S`，且这 0.43 秒**全部来自 `DATETIME(0)` 对小数秒的四舍五入**（`.5728 → +1s`），没有时区偏移残留。日期部分（`toLocalDate()`）在往返后不变。
2. **`DATETIME(0)` 是四舍五入，不是截断**：`CAST('2026-12-10 23:59:59.600000' AS DATETIME)` 实测 `2026-12-11 00:00:00`（跨日）；本次 `.572828200 → 06:49:36` 同向印证（`.5728 ≥ .5` 进位）。这与 proposal 第 29 行、design 第 4 节第 1 条的判断一致。
3. **`JdbcTemplate` 与 JPA 的读法不对称，差 8 小时**：`JdbcTemplate.queryForObject(..., LocalDateTime.class)` 走 `ResultSet.getObject`，拿到的是库内 UTC 字面值；Hibernate 走 `getTimestamp`，拿到的是换算后的本地值。**观测用例里"库内字面值"必须用 `JdbcTemplate`（或 `CAST(... AS CHAR)`）取，"JPA 读回值"必须先 `em.clear()` 再用仓储取**，两者不能混用，否则会重演 run1 那个假读数。

## 快照与哈希

- 跑前库快照：`db-snapshot-00-baseline.txt`（goal 3 行 / check_in 0 行 / nudge 0 行 / user_settings 1 行）
- 跑前 `src/main` + `pom.xml` SHA256 清单：`src-main-sha256-00-baseline.txt`，`TREE_SHA256=f9550ea1b03bbf5dd3784512ea408e1509b50d63b064f8c36bc643bdd460d0a7`（68 个文件）
