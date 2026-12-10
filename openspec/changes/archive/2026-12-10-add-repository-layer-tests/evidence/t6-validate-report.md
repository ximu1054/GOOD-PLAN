# T6 映射校验生效性（Scenario 10：漂移即暴露）

结论先行：`spring.jpa.hibernate.ddl-auto=validate` **确实生效**——故意写错一个列映射后，测试上下文启动即失败并给出可读原因；随后整文件还原，SHA256 逐字节相同，重跑 12 条全绿；生产 `application.yml` 的 `ddl-auto: none` 零改动。

日志：`evidence/t6-red-validate.log`（423 KB，含完整堆栈）、`evidence/t6-green-after-restore.log`

---

## 1. 执行的三个条件（tasks T6 明令）

### ① 只加一个临时注解

目标文件：`backend/src/main/java/com/kuajing/backend/nudge/Nudge.java`
改动内容：给 `ruleHit` 字段加一个不存在的列映射，并补 `import jakarta.persistence.Column;`

```java
@Column(name = "no_such_column")   // ← T6 瞬时注入，验证 validate 会报错；已立即整文件还原
private Boolean ruleHit;
```

未改字段名、未改 `@Table`、未改任何其它实体、未改 `schema.sql`。

### ② 跑完立即从备份整文件还原，SHA256 逐字节证明

改动**前**先把 `Nudge.java` 整文件复制到 `tmp-repo-tests/backup/Nudge.java` 并记录哈希；RED 跑完后用备份**整文件覆盖**（不是手工撤销编辑，避免遗漏 import 等副作用），再算一次哈希：

```
current Nudge.java = E14824FC8DA39A5BA7C7C1E2655B5EFA76DF6A256060151FD81CF1648FCD605C
backup  Nudge.java = E14824FC8DA39A5BA7C7C1E2655B5EFA76DF6A256060151FD81CF1648FCD605C
IDENTICAL = True
```

**逐字节相同。** 另用 git 交叉验证：

```
$ git diff --stat -- backend/src/main backend/pom.xml backend/src/main/resources
（输出为空）
git-diff-exit=0
```

`backend/src/main` 全树 + `pom.xml` 的 68 文件 SHA256 清单与基线一致：

```
files=68 TREE_SHA256=f9550ea1b03bbf5dd3784512ea408e1509b50d63b064f8c36bc643bdd460d0a7
```
（基线 `evidence/src-main-sha256-00-baseline.txt`，终态 `evidence/src-main-sha256-99-final.txt`，两者 TREE_SHA256 相同。）

### ③ 还原后重跑确认绿

`evidence/t6-green-after-restore.log`：

```
[INFO] Tests run: 6, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 4.136 s -- in com.kuajing.backend.checkin.CheckInRepositoryTest
[INFO] Tests run: 3, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 0.083 s -- in com.kuajing.backend.goal.GoalRepositoryTest
[INFO] Tests run: 3, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 0.079 s -- in com.kuajing.backend.nudge.NudgeRepositoryTest
[INFO] Tests run: 12, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS
```

---

## 2. RED 失败原文（可读原因）

`evidence/t6-red-validate.log`：

```
2026-12-10T15:13:05.960+08:00 ERROR 27940 --- [kuajing-backend] [           main] j.LocalContainerEntityManagerFactoryBean : Failed to initialize JPA EntityManagerFactory: [PersistenceUnit: default] Unable to build Hibernate SessionFactory; nested exception is org.hibernate.tool.schema.spi.SchemaManagementException: Schema-validation: missing column [no_such_column] in table [nudge]

Caused by: org.hibernate.tool.schema.spi.SchemaManagementException: Schema-validation: missing column [no_such_column] in table [nudge]

[ERROR] Tests run: 3, Failures: 0, Errors: 3, Skipped: 0, Time elapsed: 2.567 s <<< FAILURE! -- in com.kuajing.backend.nudge.NudgeRepositoryTest
[ERROR] Tests run: 3, Failures: 0, Errors: 3, Skipped: 0
[ERROR] BUILD FAILURE
```

**可读性达标**：错误信息直接点名"哪张表缺哪个列"（`missing column [no_such_column] in table [nudge]`），不需要翻堆栈就能定位。

**失败形态说明**：是 `Errors: 3` 而不是 `Failures: 3`——校验在 **`entityManagerFactory` bean 创建阶段**就抛异常（`BeanCreationException` → `PersistenceException` → `SchemaManagementException`），Spring 上下文根本起不来，因此该类 3 条用例全部以 **Error**（初始化失败）而非断言失败告终。这正是"列名漂移在测试阶段即暴露"的期望形态：**在跑任何断言之前就拦住**，而不是等到某条查询恰好命中才炸。

---

## 3. 生产配置零改动

```
$ git diff --exit-code -- backend/src/main/resources/application.yml backend/src/main/resources/schema.sql backend/src/main/resources/data.sql backend/pom.xml
exit=0 (0 = 零改动)
```

关键行现值：

```
application.yml line 14: ddl-auto: none
application.yml line  8: url: ${DB_URL:jdbc:mysql://localhost:3306/kuajing?useSSL=false&serverTimezone=UTC&allowPublicKeyRetrieval=true}
```

- `ddl-auto: none` 未被改成 `validate`——校验**只在测试侧**通过 `@TestPropertySource` 叠加，生产语义一字不动（design §2.2 / §5）。
- 连接串与 `serverTimezone=UTC` 逐字未改（tasks T11 审查重点 ④）。

---

## 4. `validate` 的能力边界（design §5，必须一并说明避免过度声称）

本次验证证明 `validate` **能抓**：列名漂移（以及按 Hibernate 文档，表缺失、实体新增字段未进 `schema.sql`）。

但它**抓不到**：索引、列长度、可空性、类型精度差异。因此：

- `check_in` 是否**真的**有 `(goal_id, actual_date)` 唯一约束，`validate` 给不出答案——这件事只能靠 T3 观测用例 6，二者不互相替代。用例 6 实测结论是**约束不存在**（同日两行可共存并导致查询抛异常），详见 `t2-t4-scenario-coverage.md` §4 与 `findings-for-followup.md`。
- T1 探针在**未注入任何错误**时开启 `validate` 并成功启动，说明现有 4 张表（`goal` / `check_in` / `nudge` / `user_settings`）与 4 个实体在"表存在 + 列存在 + 基本类型兼容"这一层**没有既有不一致**（若有，T1 就会红，而 tasks T1 要求那种情况停手回报）。

**Scenario 10 成立**，且未以"降级或删除场景"的方式绕过（tasks T6 验收给了这个退路，本次未使用）。
