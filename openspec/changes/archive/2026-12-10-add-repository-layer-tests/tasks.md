# Tasks: add-repository-layer-tests

**前置**：`fix-backend-test-env-coupling` 已实现并验证（本变更的测试类要用它建立的 `@NoVendorKeysSpringBootTest`，否则新测试会继续继承环境耦合）。

排序原则：先证明测试数据源这条路走得通（T1），再逐仓储补语义用例（T2–T4），再做证伪验证——**用例不能红就不算覆盖**（T5–T6），然后核对零污染（T7），最后才是规则、文档、回归、把关、归档。

## T1 打开库表校验并验证这条路走得通

- [x] 写一个临时探针类（跑通后删除，不留在仓库）：`@NoVendorKeysSpringBootTest` + `@TestPropertySource(properties = "spring.jpa.hibernate.ddl-auto=validate")` + `@Transactional`，注入 `GoalRepository` 并做一次 `save` + `findById`（用 `repo-test-user`）。
- [x] 确认四件事：① 上下文能起来且 `validate` 通过（实体与现有四张表对得上）；② 自增主键可用（不写固定 id）；③ `@Transactional` 确实回滚——探针结束后查不到自己插的那行；④ 时间往返一致（写入时间与读回时间差多少，记录下来，供 T3 用例 5 与 T4 用例 2 当参照）。
- 验收：探针 1 条用例绿且②③④均有输出作证；探针文件已删除（`git status` 干净）。若 `validate` 一开就报出库表不一致，**停手如实回报**，不得自行改 `schema.sql`、改实体字段或退回 `none` 绕过。
- 证据栏（已执行）：`evidence/t1-probe-report.md` 与 `t1-probe-run1/2/3.log`。① `validate` 在现有四张表上直接通过（零不一致）；② 自增主键可用；③ 回滚已验（探针行事后查不到）；④ **首轮读数曾错**：`findById` 命中 JPA 一级缓存、根本没查库，所以"纳秒完全相同"是假读数（`DATETIME(0)` 不可能存纳秒）；加 `em.flush(); em.clear()` 并用 JdbcTemplate 取库内字面值对照后才拿到真读数，并因此测出 MySQL 8.4.9 是**四舍五入而非截断**（`.5728` 会进位）。探针文件已删除，`git status` 只剩 4 个正式测试文件与证据目录。

## T2 `goal/GoalRepositoryTest`：主目标与归档列表口径

- [x] 用例 1：同 `user_id` 下三条 `active`（创建时间不同）+ 一条 `archived`，断言 `findFirstByUserIdAndStatusOrderByCreatedAtAsc` 取到创建**最早**那条 active。
- [x] 用例 2：另一个 `user_id` 有一条更早的 active，断言不串味。**裁定**：原文"另一 `user_id`"与"造数一律 `repo-test-user`"字面冲突，执行时改用同前缀的 `repo-test-user-other`，使 T7 能用 `LIKE 'repo-test-user%'` 一网打尽（实测该前缀残留 0 行）。
- [x] 用例 3：两条 `archived`（`archived_at` 不同）+ 一条 `active`，断言 `findByUserIdAndStatusOrderByArchivedAtDesc` 按 `archived_at` 倒序返回两条且不含 active。
- [x] 造数一律 `user_id = "repo-test-user"`、不写固定主键、类级 `@Transactional`。
- 验收：三条绿；用例只断言"取哪条 / 什么顺序"，不重复断言 Service 层已验过的业务规则。
- 证据栏（已执行）：`GoalRepositoryTest` 3 条全绿（`evidence/t2-t4-first-run.log`）；三次变异全红（`t5-red-goal.log`：`Tests run: 3, Failures: 3`）。造数工厂因第三次重复而提炼为 `RepoTestFixtures`（DRY，design §8）。

## T3 `checkin/CheckInRepositoryTest`：完成率与热力图取数地基

- [x] 用例 1：目标下三天各一条 `done` + 一天 `skipped`，断言 `findByGoalIdAndActualDateBetweenAndStatus` 的结果**含起点日也含终点日**、且不含 `skipped`。
- [x] 用例 2：两个目标同一天各一条，断言按 `goalId` 隔离。
- [x] 用例 3：`findByGoalIdAndActualDateAndStatus` 只认指定日期的指定状态，相邻日不误命中。
- [x] 用例 4：`findFirstByGoalIdAndStatusOrderByActualDateDesc` 在"id 大但日期早"与"id 小但日期晚"并存时，取**日期最近**那条（把排序键钉死）。
- [x] 观测用例 5（不预设结论）：真实写入一条"今天"的打卡，读回后按基线 1.4 口径（`recorded_at` 的日期晚于 `actual_date` 才算补签）判定必须为**非补签**；把 `recorded_at` 入库值与读回值一并记录。
- [x] 观测用例 6（**提案漏列、执行时补上**，对应 design 第 4 节第 2 条与 Scenario 7 要求的 7/7 方法全覆盖）：同一 `goal_id + actual_date` 插两行不同状态，调 `findByGoalIdAndActualDate`，只断言"这个形状确实被造出来了"，把实际行为（取到哪行 / 抛什么异常）打进日志留档，**不把任何一种结果固化成契约**。
- 验收：四条语义用例绿；观测用例 5 的判定结果与实际行为一致，若暴露出"当天打卡被判成补签"则**如实回报并另立变更**，不在本变更改判定逻辑。
- 证据栏（已执行，共 6 条用例）：
  - **观测 5 结论：时区往返对称，不是缺陷**。写入 `recorded_at = 今天 01:30`（本地凌晨，跨 UTC 日界）→ 库内字面值 `2026-12-09 17:30:00`（确实跨了日界）→ JPA 读回 `2026-12-10T01:30`（逐字还原）→ `actual_date` 库内 `2026-12-10`（DATE 无时区）→ 基线 1.4 判定 `backfill = false` ✓。该用例不是恒绿桩：变异 MUT-C5 把 `actual_date` 改成"今天−1"后立刻红且观测行翻成 `backfill = true`。
  - **观测 6 结论：确认为缺陷（中优先级）**。同日两行（skipped + done）时 `findByGoalIdAndActualDate` 抛 `IncorrectResultSizeDataAccessException: Query did not return a unique result: 2 results were returned`。`CheckInService.java:34` 走的正是这个方法，而 `schema.sql` 无 `(goal_id, actual_date)` 唯一约束 → 一旦出现同日两行，**打卡接口 500 且无法自愈**。已写入 `evidence/findings-for-followup.md`，本变更不改表、不改查询。
  - 六次变异全红（`t5-red-checkin.log`：`Tests run: 6, Failures: 6`）。

## T4 `nudge/NudgeRepositoryTest`：提醒去重窗口

- [x] 用例 1：同日三条 `nudge`（id 递增）+ 次日一条，断言 `findFirstByGoalIdAndTriggeredAtBetweenOrderByIdDesc` 返回**同日 id 最大**那条，且不取到次日的行。
- [x] 观测用例 2（不预设结论）：写入 `triggered_at = 今天 23:59:59.600`，按 `NudgeService` 现有窗口 `[今天 00:00:00, 今天 23:59:59]` 查询，记录能否命中。已知 MySQL 8.4.9 会把该值舍入为次日 `00:00:00`（本机实测）。
- [x] 顺带断言 `user_settings` 的 `nudge_enabled` 列映射能读能写。**裁定**：原文要求"写入 `id=1` 并读回"与硬边界"禁止 UPDATE 既有行"直接冲突（`id=1` 是 `data.sql` 种的单行业务行，`INSERT IGNORE` 无法恢复被改的值），改为：**`id=1` 只读**验映射 + 另 INSERT 一行（id 用 `SELECT COALESCE(MAX(id),0)+1` 现算）验可写性（写 `false` → 库内 `0` → 读回 `false`）；用例末尾还反向断言 `id=1` 未被改动，把纪律变成红绿条件。
- 验收：用例 1 绿；用例 2 有明确记录（命中/不命中都算完成，关键是留证据）；若为"不命中"，写入本变更目录的观测记录并在 T12 前回报，**不在本变更改窗口或改表结构**。
- 证据栏（已执行，共 3 条用例）：
  - **观测 2 结论：确认为缺陷（高优先级）**。写入 `2026-12-10T23:59:59.600` → 库内字面值 `2026-12-10 16:00:00`（本地值 −8h 入库后 `.6` 进位，**不是截断**）→ JPA 读回 `2026-12-11T00:00`（+8h 还原后已跨到次日）→ 现有当天窗口 **MISS**，次日窗口 HIT。用户可见后果：跨零点前不足一秒产生的提醒逃出"今天"，当天去重失效 → **重复推送且"知道了"关不掉**。
  - 该用例的断言性质已在类内 javadoc 显式声明：它刻画的是**本次实测行为而非规格契约**，故意留在那里就是为了让修窗口/改列类型的那次变更**无法悄悄发生**（必须同步改这条断言）。
  - ⚠️ 已记录的关键提醒：design §4.1 提的候选修法 A（把窗口终点放宽到 `23:59:59.999999999`）**对本例可能无效**——入库值已跨日一整天（库内 `16:00:00` vs 窗口上限库内 `15:59:59`），不是"差 0.4 秒"。另立变更时必须先用真库用例验证修法确实能命中，再改生产代码。
  - 变异：`t5-red-nudge-a.log`（`Tests run: 3, Failures: 3`）与 `t5-red-nudge-b.log`（只外移终点 → `Failures: 1`，`expected: 24L but was: 25L`，25 正是次日那行）。

## T5 证伪：每条用例必须能红（对应 Scenario 9）

- [x] 逐条做"故意改坏 → 必须变红 → 还原"。**改坏只允许发生在测试侧**（改期望值、改传入的日期边界、调换造数顺序），**禁止改 `src/main` 下的仓储方法名或实体**。① 把 `Between` 的起点/终点移一天，断言行集必须变（**裁定**：方向以"能改变结果集"为准——CheckIn 用例 1 的窗口外一行都没有，外移改不红，故改用**内移**；终点含端则由 Nudge 用例 1 的**只外移终点**单独证）；② 把期望的"最早创建"换成"最晚创建"；③ 把期望状态从 `done` 换成 `skipped`；④ 把期望的归档倒序换成正序。
- [x] 每次改坏都跑对应用例并留 RED 原文，还原后重跑为绿，并用 SHA256 证明测试文件已逐字节还原。
- 验收：T2–T4 全部用例都有对应 RED 证据；**任何一条改不红，视为无效覆盖，必须加强断言后重做**（不许删用例来"通过"）；`src/main` 在本条全程零改动（以哈希快照为证）。
- 证据栏（已执行）：`evidence/t5-falsification-report.md`。**12 条用例、13 次变异，无一条改不红**：Goal 3/3、CheckIn 6/6、Nudge 3/3 + 补做 1 次（只外移终点）。每次还原后 SHA256 与备份逐字一致，还原后 12 条全绿（`t5-green-after-restore.log`）。`@Disabled` / `@Ignore` / `assumeTrue` 抽查 0 处；`src/main` 零改动（`src-main-sha256-00-baseline.txt` 与 `-99-final.txt` 相同，68 文件 TREE_SHA256 一致）。最有价值的两次：MUT-N2 证明观测 2 的 MISS 是真测出来的（不是断言方向写反的假绿），MUT-C5 让 `backfill` 从 false 翻成 true。

## T6 映射校验生效性（对应 Scenario 10）

- [x] 本条是**全变更唯一允许瞬时触碰 `src/main` 的一步**，且必须满足三个条件：① 只加一个临时注解（已用 `@Column(name = "no_such_column")`）；② 跑完立即从备份整文件还原，并用 SHA256 逐字节证明与改前相同；③ 还原后重跑一次确认绿。
- [x] 预期结果：测试上下文启动失败并给出可读原因（缺列 / 表对不上）；把失败原文留档。
- [x] 确认生产 `application.yml` 的 `ddl-auto: none` 未被改动（`git diff` 为空）。
- 验收：一次红 + 一次还原绿 + 还原后哈希与改前逐字节相同 + 生产配置零改动证据。
- 证据栏（已执行）：`evidence/t6-validate-report.md`、`t6-red-validate.log`、`t6-green-after-restore.log`。注入后报 `SchemaManagementException: Schema-validation: missing column [no_such_column] in table [nudge]`、`Errors: 3`（在 `entityManagerFactory` bean 创建阶段就拦住，跑任何断言之前）→ 证明 `validate` 真的在起作用。还原后哈希 `E14824FC…FCD605C` 与改前逐字节相同，重跑 12 条绿；`application.yml:14` 仍为 `none`，`git diff --exit-code` = 0。

## T7 与既有业务数据共存的安全核对（对应 Scenario 8）

- [x] 跑取数测试**前**，对库里已有业务行做快照（四张表全字段导出存本变更目录），跑完再导一次。连接信息从 `backend/src/main/resources/application.yml` 的默认值取，本机 mysql 客户端在 `C:\Program Files\MySQL\MySQL Server 8.4\bin\mysql.exe`；**只读查询**，不得对业务库做任何写操作。
- [x] 两次比对必须逐字一致；并核对用例自己造的行已全部消失（按 `repo-test-user` 与自己插入拿到的 goalId 查，应为 0 行）。
- [x] 抽查 diff：确认测试代码里没有 `UPDATE` / `DELETE` 语句、没有写死的主键 id。
- 验收：快照逐字一致 + 造数零残留 + 上述 diff 抽查为空。
- 证据栏（已执行）：`evidence/t7-no-pollution-report.md` 与 `db-snapshot-00/01/02/03`。前后快照各 3335 字节，去墙上时钟行后 SHA256 均为 `19B5D270…C0C18`；终态显式计数全 0（`goal_repo_test_user=0`、`repo-test-user%` 前缀=0、`check_in_total=0`、`nudge_total=0`、`check_in_orphans=0`、`nudge_orphans=0`），`goal_max_id=9006` / `check_in_max_id=0` / `nudge_max_id=0` / `user_settings_max_id=1` 与跑前一致。测试代码里 8 处 `jdbcTemplate` SQL 字面量**全是 SELECT**；`UPDATE/DELETE/INSERT` 关键字 5 处命中全在注释里；`setId(` 仅 1 处且 id 来自 `SELECT COALESCE(MAX(id),0)+1`。**控制方已独立复核**：直接查库确认 goal 仍为 3 行（id 1 / 9005 / 9006，字段逐字未变）、`check_in` 0 行、`nudge` 0 行、`user_settings` 仅 id=1、`repo-test-user%` 0 行。
- 已知副作用（非污染，如实记）：反复跑取数测试会**持续推进业务库自增计数器**（回滚的 INSERT 也消耗自增值，InnoDB 不退回），goal 已从 9007 走到 9126。**没有任何行被增/改/删，Scenario 8 完全满足**；id 是不透明主键，API 与前端都不假设连续性，故无功能影响。另：MySQL 8.0+ 的 `information_schema.AUTO_INCREMENT` 默认返回 86400s 缓存值，**不能当证据用**（需 `SET SESSION information_schema_stats_expiry=0` 才取到实时值）。

## T8 规则修订（已按用户 2026-12-10 定调执行）

- [x] 按 design 第 7 节的草案改 `.qoder/rules/backend.md §6`，把"不依赖真实数据库"改成分层表述并写明唯一例外与边界（事务回滚、不改动既有行、不依赖既有行内容、独立 `user_id`、前后快照比对）。用户原话：「普通检查不连数据库。取数检查可以例外，允许碰业务库。」
- 验收：规则文本与用户口径一致；已执行（控制方于 2026-12-10 完成，diff 已在会话中展示）。

## T9 文档同步

- [x] `AGENTS.md`「本地运行」的数据库段加一行：取数语义测试直连本机 `kuajing` 库，只在自己的事务内造数并回滚，不改动已有业务记录；其余测试仍不依赖数据库。
- 验收：文档与实际行为一致，不留下需要手工准备数据库的隐含要求（新口径下本就无需建库）。
- 证据栏（已执行，控制方完成）：`AGENTS.md`「本地运行」新增一条专讲取数测试（直连业务库、四条硬边界、测试侧 `validate`）；同时把既有那条的“347 条 / 9 个全上下文类”更新为“359 条 / 12 个全上下文类共起 7 个上下文”，并区分了 9 个无钥匙类（6 业务端点 + 3 取数）与 3 个故意内联的类。本变更未动 `database.md`（其中 §7 建议补两条时区次生约束，属规则层变更，已列为待用户拍板项）。

## T10 全量回归（双环境 + 前端）

- [x] `mvn test` 全绿，用例总数 = 347 + 12 = **359**；新增 Spring 上下文数 = **1**（三个取数类注解与属性逐字相同、无 `@MockitoBean`，共享同一上下文），全上下文启动数 6 → 7。
- [x] 按已归档能力 `backend-test-hermeticity` 的口径跑**两次**全量：带真钥匙一次、子进程临时清钥匙一次，两份日志**首行各带一行 `PROBE` 环境探针**（只记密钥有无与长度，**绝不记密钥值**），存本变更目录。
- [x] 前端 `npm test` + `npm run build` 全绿。`npm run gen:api` 本轮未跑：后端 `src/main` 零改动已用哈希快照举证（68 文件 TREE_SHA256 前后相同 + `git diff --exit-code` = 0），接口与 DTO 不可能变。
- 验收：四次输出留档（两次 mvn + npm test + build）；上下文新增 ≤ 1。
- 证据栏（已执行）：`evidence/t10-regression-report.md`。两份 mvn 日志首行分别为 `PROBE DASHSCOPE=True(len=35) BOCHA=False AMAP=False` 与 `PROBE DASHSCOPE=False BOCHA=False AMAP=False`，汇总行均 `[INFO] Tests run: 359, Failures: 0, Errors: 0, Skipped: 0` + `[INFO] BUILD SUCCESS`，`Tomcat started on port` 均 7 次；前端 `npm test` 24 文件 / 285 tests 全绿，`npm run build`（`tsc && vite build`）exit 0。**控制方已独立复核**：两份日志首行 PROBE、359/0/0、Tomcat=7、证据目录内真钥匙出现 0 次。
- 读数陷阱备案（已结案）：surefire 报告目录曾出现 43 类 / 逐类累加 361，比全量 359 多 2——根因是已删除的 T1 探针类在 `target/surefire-reports/` 留下陈旧报告；剔除后 42 类 / 359 条（= 基线 39 + 新增 3），**359 是唯一权威数字**。日志安全审计也做过阳性对照：11 份日志实为 UTF-16LE，改用双解码取最大值并验证解码路径后，"真钥匙 0 次"才是可信阴性。

## T11 代码审查

- [x] 交 code-reviewer 审查，重点四条：① 有没有为了变绿而放宽断言；② 观测类用例是否被偷偷写成了"固化现状"；③ 造数是否真的与既有业务行隔离（独立 `user_id` + 回滚，没碰别人数据）；④ 连接串与 `serverTimezone=UTC` 有没有被"顺手改规范"。
- 验收：阻塞项清零；发现阻塞项回对应 T 条重做并重跑 T5 / T10。
- 证据栏（已执行，2026-12-10）：审查结论**"修完再看"：2 个阻塞项 + 6 条建议项，两个阻塞项均在文档/规格层，不要求改测试代码也不需重跑 T5/T10**。四条重点逐条判定：① **无放宽**（审查方自选复核 3 次变异均成立，并逐条核了 fixture 是否真钉住声称语义：端点含端由两个单日窗口直接钉死、排序键由"id 与日期反序"的造数钉死）；② `observation2` 的断言性质声明位置与醒目度合格、不会阻止修复；`observation6` 未把"抛异常"写成断言（只断前置事实）；③ 隔离成立且审查方**独立复跑全量 + 前后查库**确认逐字段一致；④ `backend/src/test/resources/` 根本不存在，四个新文件里 `datasource|serverTimezone|sql.init|jdbc:mysql` 唯一命中是一处 javadoc 文字。
  - **阻塞 1（已处理）**：本变更没有 `specs/` 增量文件，且原拟合入的 `backend-test-hermeticity` 其 Purpose 声称"结果只由代码决定"，与"故意依赖真实 MySQL"自相矛盾 → 采纳审查建议方案 1：**新建能力 `backend-repository-semantics`**（2 Requirement / 10 具名 Scenario）+ 给 `backend-test-hermeticity` 只增一条交叉引用 Scenario；两份增量文件已落盘到本变更目录 `specs/` 下；废弃 Scenario 7–10 的数字编号，改为具名并在 design §6 留映射表。
  - **阻塞 2（已处理）**：`findings-for-followup.md` 把"时区往返已排除"**过度推广**，掩盖了同源的舍入缺陷 → 已改写：可疑点 3 降为"时区路径已排除、舍入路径未覆盖未排除"，拆出**第 4 项**（`goal.created_at` 跳日舍入可让当天打卡从热力图与 `checkedDays` 里消失），并把缺陷 1 从"nudge 专属"提升为"四个 `DATETIME` 列的 schema 级问题"（附 `StatsService:72-74`、`ReviewService:81,101-103`、`ProgressService:58-60`、`GoalService:69` 等调用点）；同步订正 proposal/design 里错误的"0.4 秒"为实测阈值 **0.5 秒（`.500`）**；本条与 design §4.1/§4.3 均已加 ⚠️ 说明。
  - 建议项处置：建议 2（`observation6` 缺断言性质声明，而它注定会在加唯一约束时炸）与建议 3（三处 `@TestPropertySource` 字串重复，按 DRY 第三次应提炼）已交 test-agent 执行并重跑验证；建议 1/4/5（证据文档里三处陈述不准）已订正；建议 6（`RepoTestFixtures` 里 4 个单使用方常量）**不做**——纯风格挑整，改动价值低于引入差异的风险，已在审查记录里留由。
  - 审查方额外实测：`DATETIME(0)` 舍入阈值为 `.500`（`.499999` 不进位、`.500000` 进位）；`CONVERT_TZ` 全链路与 `OBS-T4-2` 逐字吻合；`validate` 在本地库有 10 张表、实体只 4 个的情况下仍通过（印证它"库里多出来的一律放过"）；实时 `AUTO_INCREMENT` = goal 9126 / check_in 9104 / nudge 52，与 T7 报告完全相同。
  - 未闭环（已如实登记）：三个待修缺陷 + 一项未覆盖形状（舍入对 `recorded_at`/`created_at` 的影响）均待另立变更；`database.md §7` 建议补的两条时区次生约束属规则层变更，待用户拍板。
  - **审查后的加固轮（已执行并重跑，控制方已独立复核）**：① 建议 2 落地——`observation6` 补上同款"断言性质声明"（写明加唯一约束后同日插两行不再合法、会在 try/catch 之外抛 `DataIntegrityViolationException` 而以 error 收场，故修约束的那次变更必须同步下线或改写本用例）；② 建议 3 落地——三处 `@TestPropertySource` 字面量收为 `RepoTestFixtures.DDL_VALIDATE` 单一来源（用 String 常量而非二层组合注解：注解值须编译期常量，单 String 合法、String[] 不合法，且叠层会改变上下文缓存键构造路径）；③ 建议 1/4/5 落地——`deviations-and-gaps.md` 中"对字面值做了精确断言"的不实陈述已订正（实际只打印未断言，且 DATETIME 字面值本就不应硬断言——隐含 JVM 时区），`t5-falsification-report.md` 补了 Nudge 行号偏移说明与 MUT-C5 证据链为**间接**的说明。
  - 加固后回归：三类单跑 12/0/0 且 `Tomcat started on port` = **1**（三类仍共享同一上下文，未被拆分）；双环境全量重跑两份日志首行均带 `PROBE`、均 `Tests run: 359, Failures: 0` + `BUILD SUCCESS`、`Tomcat` 均 **7**。**控制方独立复核**：两份日志首行/汇总行/Tomcat=7、全仓脚本 `Remove-Item Env|del Env:` 零命中、`git diff --exit-code -- backend/src/main backend/pom.xml` = 0、`DDL_VALIDATE` 字面量仅存于定义处而引用 3 处、业务库 goal 仍 3 行且字段逐字未变 / `check_in` 0 / `nudge` 0 / `user_settings` 仅 id=1 / `repo-test-user%` 残留 0。
  - 执行方自述的两件事已核实并记入：① 它中途为跑双环境写过一个含 `Remove-Item Env:` 的脚本，**违反已归档规格的"不得写进任何脚本"**，已删除并终态扫描零命中；② 控制方给它的指令里"Goal/CheckIn 9 处行号全对"有误，实测为 8 处对 + 1 处因加固 A 补的 javadoc 而偏移，它没照抄而是逐条核后改写。两项均属应记录的流程偏差，不影响结论。

## T12 归档（✅ 用户 2026-12-10 明确验收后执行）

- [x] 用户明确验收通过后，把两份增量合入 `openspec/specs/`：新建 `specs/backend-repository-semantics/spec.md`（2 Requirement / 10 具名 Scenario）；将 `specs/backend-test-hermeticity/spec.md` **只增**一条交叉引用 Scenario（既有正文一字不改，合入前核 diff 为只增不改）。两份权威正文已在本变更目录 `specs/` 下。
- [x] 基线 `shared-contract-baseline.md` 第 6 节记一行修订（1.5 / 1.7 / 1.8 不动，理由：零新端点、零新 schema、零口径变化；但需记下用例总数 347→359、新增能力名 `backend-repository-semantics`、以及四项待修缺陷）。
- [x] 整目录（含 `evidence/` 32+ 份证据与 `specs/` 两份增量）移入 `openspec/changes/archive/<YYYY-MM-DD>-add-repository-layer-tests/`。
- 验收：T8 规则修订与 T12 都必须先拿到用户肯定答复；未确认前保持未勾选。
- 归档执行记录（2026-12-10，用户在会话中明确答复「验收，归档并提交」）：① 新建 `openspec/specs/backend-repository-semantics/spec.md`（与本目录 `specs/` 下权威正文逐字相同）；② 向 `openspec/specs/backend-test-hermeticity/spec.md` 只增一条 Scenario「取数语义测试是受边界约束的例外」，既有 2 条 Requirement / 9 个 Scenario 正文一字未改；③ `shared-contract-baseline.md §6` 加 v17 行；④ 本目录整体移入 `openspec/changes/archive/2026-12-10-add-repository-layer-tests/`；⑤ 提交入库（提交前扫描未跟踪文件里的真钥匙与长令牌）。
- 用户验收时的原始表述（保留原话，供日后回溯）：第一轮反馈为「这次做的东西我不知道是做了什么东西，所以我没办法确定认不认」——即未验收；控制方改用不带文件名/函数名/术语的生活场景重讲「本次新增了 12 条真去问数据库的自动检查、它们日后替用户拦住什么、与原有 347 条的分工」之后，用户答复「验收，归档并提交」。
- 备注：T3 / T4 若暴露出真实缺陷，归档说明里必须列出"已回报、待后续变更处理"的条目清单，不得写成"已解决"。**当前待处理清单（四项，以 `evidence/findings-for-followup.md` 为准）**：① 提醒当天去重窗口因 `DATETIME(0)` 舍入失效（高）；② `check_in` 缺 `(goal_id, actual_date)` 唯一约束、打卡主路径可 500（中，建议趁表 0 行时加）；③ 时区往返**仅时区路径已排除**，舍入路径对 `recorded_at` 的同形影响未覆盖（T11 审查纠正，不得写成"已排除"）；④ `goal.created_at` 跳日舍入可让当天打卡从热力图与 `checkedDays` 里消失（中高，与①同源，首选修法相同：四列一并改 `DATETIME(6)`）。另有两条次生约束（绕过 JPA 直读 `recorded_at` 必须显式 `CONVERT_TZ`；同一列 JdbcTemplate 与 Hibernate 读法相差 8 小时）建议写进 `.qoder/rules/database.md`（属规则层变更，待用户拍板）。

## 修订记录

- 2026-12-10（执行中，控制方裁定）：① T2 用例 2 的"另一 `user_id`"改为同前缀 `repo-test-user-other`，消除与"造数一律 `repo-test-user`"的字面冲突；② T3 补列观测用例 6（`findByGoalIdAndActualDate`），原文漏列会使 Scenario 7 的 7/7 方法覆盖缺一个（而正是它测出了缺陷②）；③ T4 第三条改为"`id=1` 只读 + 另插新行验可写"，因为原文的"写入 `id=1`"与硬边界"禁止 UPDATE 既有行"直接冲突；④ T5 变异方向改为"以能改变结果集为准"（CheckIn 用例 1 外移改不红，改内移）；⑤ T1 的 `properties` 写法改为 `@TestPropertySource` 叠加（类上不能同时写 `@SpringBootTest` 与组合注解）。
- 2026-12-10（执行中，范围收缩）：proposal What Changes 第 2 条列的"`archived_at` 为空时排序落点"**未做也决定不做**：`GoalService.archive()` 总是同时设 `status` 与 `archived_at`，该形状在生产不可达，按 YAGNI 不造数。已同步从 proposal 删去该措辞，避免留下"声称覆盖实际没有"的隐患；若将来出现 `archived_at` 为 NULL 的归档行，再先在规格里定契约、再补用例。
