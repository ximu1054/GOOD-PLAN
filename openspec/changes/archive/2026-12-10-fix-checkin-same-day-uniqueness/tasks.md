# Tasks: fix-checkin-same-day-uniqueness

排序原则：先查重确认零成本时机（T1），再让真库用例把"能插第二行"跑成红色（T2），然后才加约束（T3）；是否做 Service 幂等兜底取决于用户对 design §4 的拍板（T4/T5）。**RED 必须先于修复**（`coding-conventions.md §3`）。

**分支声明**：T4 与 T5 仅在用户采纳 design §4 **方案②** 时执行；若选方案①，删除这两条并在修订记录注明原因（不留空条目）。

## T1 前置核对与改前快照

- [x] 确认 `fix-datetime-day-rollover` 已完成（两者同改 `schema.sql` 与 `CheckInRepositoryTest.java`，必须串行），且变更二已验收归档、`openspec/specs/backend-repository-semantics/spec.md` 已存在。
- [x] 执行 design §3.2 第一步的查重 SELECT，原文留 `evidence/`，确认为 0 行。**若非 0 行：停手回报，不动库、不改代码**，把重复清单交用户定夺。
- [x] 对四张表做改前快照（全字段导出 + `information_schema.STATISTICS` 索引清单）。
- [x] 确认用户已确认本三件套，并已授权 design §3.2 的 `ALTER TABLE` 在业务库上手工执行。
- 验收：查重结果、索引快照、两项确认记录齐备；缺任一项停手。
- 证据栏（已执行，2026-12-10）：
  - **前置**：`fix-datetime-day-rollover` 已归档（`openspec/changes/archive/2026-12-10-fix-datetime-day-rollover/`，提交 `8c71f92`）；变更二已归档；`openspec/specs/backend-repository-semantics/spec.md` 存在且本变更 T9 会再追加一条 Scenario。两项确认（用户确认三件套、授权手工 `ALTER`）均已在会话中给出。
  - **查重结果**：`evidence/db-snapshot-00-before.txt` 的 `T1-1 dup-check` 段**无任何数据行**（`GROUP BY goal_id, actual_date HAVING COUNT(*) > 1` 返回空）→ 符合「必须 0 行才允许继续」。
  - **行数**：`goal` 3 / `check_in` **0** / `nudge` 0 / `user_settings` 1，与变更三终态逐字一致。
  - **列精度**：四个时间列 `DATETIME_PRECISION` 全为 **6**（变更三已生效）；`goal.archived_at` `IS_NULLABLE=YES`、其余时间列 `NO`，与 `schema.sql` 一致。
  - **索引清单（实时读数）**：`check_in` 当前为 `idx_check_in_goal_date (goal_id, actual_date)` **`NON_UNIQUE = 1`** + `PRIMARY (id)`；`nudge` 为 `idx_nudge_goal_triggered` + `PRIMARY`；`goal` / `user_settings` 仅有 `PRIMARY`。即 T3 要替换的就是 `idx_check_in_goal_date` 这一个。
  - **执行方式**：用 `MYSQL_PWD` 环境变量传密码而非命令行参数，且 `stderr` 丢弃，因此本快照**不含任何命令行回显**（上一变更的快照文件因 PowerShell 回显而带入明文密码，已在归档前打码）。

## T2 RED-1：真库用例证明"同日第二行现在插得进去"

- [x] 在 `CheckInRepositoryTest` 新增用例：同一 `goal_id + actual_date` 先 `saveAndFlush` 一行，再 `saveAndFlush` 第二行，断言第二次必须抛 `DataIntegrityViolationException`；随后用 `JdbcTemplate` 断言该 `(goal_id, actual_date)` 在库里只有 1 行。
- [x] 沿用家规：`@NoVendorKeysSpringBootTest` + `@TestPropertySource(DDL_VALIDATE)` + 类级 `@Transactional`，造数只用 `repo-test-user` 前缀，不写固定主键、不写 `UPDATE` / `DELETE`；**冲突之后该用例内不再做需要写库的断言**（事务已被标记 rollback-only）。
- [x] 跑并留 RED 原文（当前无约束 → 第二行插入成功 → 断言失败；**不能是编译错误或环境错误**）。
- 验收：RED 日志原文。若第一次跑就是绿的，说明库里已有人手工加过约束，**如实回报索引快照**再继续，不得跳过 RED 直接宣布完成。
- 证据栏（已执行，2026-12-10）：新增用例 `secondRowOnSameGoalAndDate_isRejectedByUniqueConstraint`（`CheckInRepositoryTest.java`，javadoc 写明「必须用 `saveAndFlush` 否则假绿」与「冲突后只用 `JdbcTemplate` 做只读校验」）。RED 日志 `evidence/t2-red.log`：`Tests run: 1, Failures: 1, Errors: 0, Skipped: 0` + `BUILD FAILURE`，失败原文 `java.lang.AssertionError: Expecting code to raise a throwable.`（`CheckInRepositoryTest.java:415`）——即「第二行插入成功、库里确实没有唯一约束」，**不是编译错误也不是环境错误**。首次跑即为红，与 T1 快照里 `idx_check_in_goal_date NON_UNIQUE = 1` 的读数互相印证。

## T3 GREEN-1：把不变量写进表结构

- [x] 按 design §3.1 改 `schema.sql`：`check_in` 的 `INDEX idx_check_in_goal_date` 替换为 `UNIQUE KEY uk_check_in_goal_date`。
- [x] 按 design §3.2 第二步手工执行那条 `ALTER TABLE`（用户授权后执行，**不写进任何自动脚本**），第三步查 `information_schema.STATISTICS` 确认只有 `PRIMARY` 与 `uk_check_in_goal_date`（`NON_UNIQUE = 0`），旧索引已不存在。
- [x] 确认 `application.yml` 未动（`ddl-auto: none`、连接串）、`data.sql` 未动、四张表没有任何行被增删改（快照 diff 为空，`check_in` 仍为 0 行）。
- [x] 重跑 T2 用例转绿；重跑 `CheckInRepositoryTest` 全类（`observation6` 的改写在 T6，本条先如实记录它此刻的状态）。
- 验收：GREEN 日志 + 索引读数 + 快照 diff 为空。
- 证据栏（已执行，2026-12-10）：
  - `schema.sql:21`：`INDEX idx_check_in_goal_date (goal_id, actual_date)` → `UNIQUE KEY uk_check_in_goal_date (goal_id, actual_date)`（同一行替换，不叠加冗余索引）。
  - **ALTER 执行**：`evidence/t3-alter-exec.log`，命令 `EXIT=0`；实时索引读数（`information_schema_stats_expiry = 0`）只剩 `PRIMARY (id) NON_UNIQUE=0` 与 `uk_check_in_goal_date (goal_id, actual_date) NON_UNIQUE=0`，旧 `idx_check_in_goal_date` 已不存在。
  - **快照 diff**（`db-snapshot-00-before.txt` vs `db-snapshot-01-after-ddl.txt`，`Compare-Object`）：**唯一差异是 4 行索引**——新增 `uk_check_in_goal_date` 两行、删除 `idx_check_in_goal_date` 两行；四张表的行数据、列定义、行数（`goal` 3 / `check_in` 0 / `nudge` 0 / `user_settings` 1）**逐字一致**，列精度仍为 `DATETIME(6)`。这就是本变更唯一预期的结构差异。
  - **未动确认**：`git status --porcelain` 只有 `schema.sql` / `CheckInRepositoryTest.java` / `tasks.md` 三个 M 加 `evidence/` 未跟踪——`application.yml` 与 `data.sql` 均未出现在列表里，证实未动。
  - **重跑全类**：`evidence/t3-green.log` = `Tests run: 8, Failures: 0, Errors: 1` + `BUILD FAILURE`。**T2 用例已转绿**，其余 6 条全绿；唯一 error 是 `observation6`（`DataIntegrityViolationException: Duplicate entry '9453-2026-03-10' for key 'check_in.uk_check_in_goal_date'`）——正是它 javadoc 预告的「加约束那次变更必须同步下线或改写本用例」，本条**如实记录不修**，交 T6 收口。这不是回归，而是「修复无法悄悄发生」的设计在起作用。

## T4 RED-2：打卡在冲突时必须自愈（仅方案②）

- [x] 在 `CheckInServiceTest` 写用例：mock `findByGoalIdAndActualDate` 首次返回 empty、`save` 首次抛 `DataIntegrityViolationException`、再次 `findByGoalIdAndActualDate` 返回已存在的那行、第二次 `save` 正常 → 断言 `checkIn()` **不抛异常**且返回视图 `checked = true`、`downgraded` 与本次入参一致。
- [x] 跑并确认 RED 原因是"当前实现直接把异常抛出"，不是打桩形状写错。留原文。
- 验收：RED 日志原文（方案① 时本条删除并记修订）。
- 证据栏（已执行，2026-12-10）：新增用例 `concurrentCheckInHittingUniqueConstraint_recoversByOverwritingExistingRow`。RED 日志 `evidence/t4-red.log`：`Tests run: 1, Failures: 0, Errors: 1` + `BUILD FAILURE`，错误原文 `org.springframework.dao.DataIntegrityViolationException: could not execute statement [Duplicate entry for key 'check_in.uk_check_in_goal_date']`，栈顶 `at com.kuajing.backend.checkin.CheckInService.checkIn(CheckInService.java:41)`——即**当前实现直接把异常抛出**，不是打桩形状写错。

## T5 GREEN-2：`checkIn()` 的冲突兜底（仅方案②）

- [x] 按 design §4 的最小形状实现（`try/catch` + 重取该行 + `orElseThrow(() -> raced)` + 覆盖后 `save`），**只动 `checkIn()`**，不动 `backfill()`、不加方法、不加字段。
- [x] 重跑 T4 用例转绿；跑 `checkin` 包全部测试绿（含 `CheckInApiTest` 既有期望，确认没有任何用例因此需要放宽）。
- 验收：RED→GREEN 两份日志 + `checkin` 包全绿原文。
- 证据栏（已执行，2026-12-10）：
  - 实现：`CheckInService.checkIn()` 内 `try { save(record); } catch (DataIntegrityViolationException raced) { 重取该行 → orElseThrow(() -> raced) → 同样五项字段赋值 → save(existing); }`。`backfill()` 一字未动，未加方法、未加字段；只多一个 import。
  - GREEN 日志 `evidence/t5-green.log`：`CheckInServiceTest` **11 条**（含 T4 新用例）+ `CheckInControllerTest` **3 条** = `Tests run: 14, Failures: 0, Errors: 0, Skipped: 0` + `BUILD SUCCESS`。**没有任何既有用例因此需要放宽**。
  - **文档不一致（如实记录）**：T5 原文写的 `CheckInApiTest` 在本仓库**不存在**——`checkin` 包下只有 `CheckInControllerTest` / `CheckInRepositoryTest` / `CheckInServiceTest` 三个测试类（已 Glob 核实）。打卡端点的端点级期望由 `CheckInControllerTest` 承担，已在上面跑绿。
  - **`checkin` 包全绿的口径**：`CheckInServiceTest` + `CheckInControllerTest` 全绿；`CheckInRepositoryTest` 全类此时**仍有 1 个 error**（`observation6`），按 T3 证据栏已声明的口径交 T6 收口，本条不掩盖。

## T6 改写"只记录现状"的观测用例（不得删、不得跳过）

- [x] `CheckInRepositoryTest.observation6`：造同日两行的做法已不再可能，改写为——先插一行，再尝试 `saveAndFlush` 第二行并断言被唯一约束拒绝；保留原有的日志留档风格；javadoc 说明"本用例对应缺陷 2，原为刻画『同日两行时取单条查询抛异常』，现由唯一约束从源头排除该形状"。
- [x] 顺带断言 `findByGoalIdAndActualDate` 在约束下稳定返回那唯一一行（把"`Optional` 返回类型现在是安全的"钉住）。
- [x] 更新 `add-repository-layer-tests/evidence/findings-for-followup.md` 中缺陷 2 的状态为"由 `fix-checkin-same-day-uniqueness` 处理"（验收前不写"已解决"）。
- 验收：改写后的用例绿 + javadoc 已更新 + 缺陷状态已标注。
- 证据栏（已执行，2026-12-10）：
  - **改写**：`observation6_sameGoalAndDateTwoRows_behaviourOfFindByGoalIdAndActualDateIsRecorded` → `observation6_sameGoalAndDateSecondRow_isRejectedAndSingleRowQueryStaysSafe`（**未删、未跳过**，仅改写语义）。javadoc 重写为「本用例对应缺陷 2，原为刻画『同日两行时取单条查询抛异常』，现由唯一约束从源头排除该形状」。
  - **两条断言都在**：冲突<b>之前</b>先 `flush + clear` 并断言 `findByGoalIdAndActualDate` 稳定返回那唯一一行（把 `Optional` 返回类型的安全性钉住）；冲突<b>之后</b>只用 `JdbcTemplate` 数行数（design §5：已被标记 rollback-only 的事务里不再跑 JPA 查询、不再做写库断言）。
  - **日志留档风格保留**：`OBS-T6-6` 两行——冲突原文 `could not execute statement [Duplicate entry '9464-2026-03-10' for key 'check_in.uk_check_in_goal_date']` 与 `rowCount after rejected insert = 1`。
  - GREEN 日志 `evidence/t6-green.log`：`Tests run: 8, Failures: 0, Errors: 0, Skipped: 0` + `BUILD SUCCESS`（T3 时那个 error 已消除）。
  - **裁定（T6 第 3 条偏离原文）**：原文要求改 `add-repository-layer-tests/evidence/findings-for-followup.md`，但该文件位于**已归档目录**内，`archive/README.md` 第 5 条明写只读约束。硬规则优先，故**未改那份归档文件**，改为新建本变更的 `evidence/followup-status.md`：给出缺陷 2 的处置、证据位置、修复前后两组读数对照，并写明「已实现，待用户验收」（**验收前不写「已解决」**）。与变更三的同名文件处置口径一致。

## T7 证伪：新用例必须能红

- [x] 逐条"故意改坏 → 必须红 → 还原"，**改坏只发生在测试侧**：
  1. 把第二行的 `actualDate` 改成"次日" → 必须**不再**抛唯一冲突（证明异常确实来自约束而不是别的错）；
  2. 把断言的异常类型从 `DataIntegrityViolationException` 换成别的 → 必须红；
  3. 方案② 的服务用例把 mock 的 `save` 改成不抛异常 → 必须红。
- [x] 每次 RED 留原文，还原后重跑为绿，并用 SHA256 证明测试文件逐字节还原。
- 验收：T2/T4/T6 新用例全部有对应 RED 证据，无一条"改不红"；`src/main` 除 T5 声明的改动外零改动。
- 证据栏（已执行，2026-12-10；执行方 test-agent，**控制方已独立复核**）：四条变异**全部改红**，无一条恒绿桩。
  - **M1**（T2 用例第二行 `actualDate` → 次日）：`t7-m1-red.log` = `Tests run: 1, Failures: 1` + `Expecting code to raise a throwable.`——第二行落到次日不再撞约束，**期望异常未出现**。
  - **M2**（T6 用例第二行 `actualDate` → 次日）：`t7-m2-red.log` = `Tests run: 1, Failures: 1` + `OBS-T6-6| ... -> NOT REJECTED`——**断言不成立**。
  - **M3**（T2 用例断言类型 → `IllegalStateException`）：`t7-m3-red.log` = `Tests run: 1, Failures: 1` + `Expecting actual throwable to be an instance of:`——**实际异常类型不符**。
  - **M4**（T4 用例 mock `save` 去掉首次抛异常）：`t7-m4-red.log` = `Tests run: 1, Failures: 1` + `Wanted 2 times:`——首次 save 即成功、不进 catch，`verify(times(2))` **断言不成立**。
  - **逐字节还原**：控制方**独立复算** SHA256——`CheckInRepositoryTest.java` = `5F843566D84A91788D8FF2FF925A90A474BE519FE3E11D580B8BD9034FF7A797`、`CheckInServiceTest.java` = `BDD77AB37E0D33916A7072BC32CFF73CE742669036462684B2A78B2F9630783E`，与开工前基准**逐字相同**。
  - **`src/main` 零新增改动**：控制方复核 `git status --porcelain -- backend/src/main` 仍只有 `CheckInService.java`（T5）与 `schema.sql`（T3）两行；全程未执行任何 SQL / DDL、未用任何 git 写操作、未删用例、未加 `@Disabled`。
  - **终态全绿**：`t7-final-green.log` = `CheckInControllerTest` 3 + `CheckInRepositoryTest` 8 + `CheckInServiceTest` 11 = `Tests run: 22, Failures: 0, Errors: 0` + `BUILD SUCCESS`。
  - **读数陷阱备案**：`.gitignore` 的 `*.log` 会让代码搜索工具**跳过**证据日志，直接搜关键字会得「0 命中」的假阴性；控制方改用 PowerShell `Select-String` 直读才拿到上列原文。引用日志证据时不能用搜索工具的 0 命中当阴性结论。

## T8 全量回归与零污染

- [x] 后端全量：带真钥匙跑一次、子进程清钥匙跑一次，两次日志首行打印 PROBE，两次均 0 失败 0 错误；日志留 `evidence/`。（**实际执行口径见证据栏裁定**：真钥匙那一跑以「格式合法的占位假钥匙」替代）
- [x] 记录 `Tomcat started on port` 次数，确认没有因新属性组合拆出多余测试上下文。
- [x] 前端全量测试 + `tsc && vite build`；`npm run gen:api` 后确认 `api-schema.d.ts` 无 diff（零接口变化）。
- [x] 跑后再做一次业务行快照并与 T1 比对：行数据逐字一致，`check_in` 仍 0 行；索引清单为 T3 后的形态（本变更唯一预期的结构差异，须显式写明）。
- [x] 核对测试代码仍无 `UPDATE` / `DELETE` / 固定主键造数，造数仍只用 `repo-test-user` 前缀。
- 验收：两份全量日志 + 前端日志 + 快照 diff + grep 抽查，全部进 `evidence/`。
- 证据栏（已执行，2026-12-10；**全部由控制方亲自执行，无子 Agent 代跑**）：
  - **后端两跑**（`evidence/t8-runA-nokey.log` / `t8-runB-placeholder-key.log`）：两跑均 `Tests run: 366, Failures: 0, Errors: 0, Skipped: 0` + `BUILD SUCCESS`，耗时 22.041s / 19.036s，无挂起。**条数与 42 个测试类的逐类条数完全一致**（剔除 `Time elapsed` 字段后 `Compare-Object` 无差异）；其中 `checkin` 三类为 `CheckInControllerTest` 3 + `CheckInRepositoryTest` 8 + `CheckInServiceTest` 11。**366 = 变更三的 364 + 本变更新增的 2 条**（T2 与 T4 各一条，`observation6` 是改写不计新增）。
  - **PROBE 首行**：Run A = `DASHSCOPE_API_KEY=empty(len=0) BOCHA_API_KEY=empty(len=0) AMAP_API_KEY=empty(len=0)`；Run B = `set(len=49,mask=sk-p***)` / `set(len=51,mask=boch***)` / `set(len=51,mask=amap***)`（只打印长度与前 4 字符掩码）。
  - **`Tomcat started on port` 次数**：两跑均为 **7**，与 `RepoTestFixtures` javadoc 里「当前应为 7」的判据一致——**没有因新属性组合拆出多余测试上下文**。
  - **裁定（T8 第 1 条的「带真钥匙」口径）**：控制方拿不到用户真钥匙，也不得编造。该条改为两跑：**Run A 清钥匙** + **Run B 设格式合法的占位假钥匙**（`sk-placeholder-…` / `bocha-placeholder-…` / `amap-placeholder-…`，绝不入库入 git）。该条的验证目的是「测试自身钉死空钥匙、不受环境钥匙污染」，占位钥匙已足以证伪（两跑条数、逐类条数均无差异）。**真钥匙那一跑未执行**，如需补，请用户在自己终端隐藏输入钥匙后跑一次（与变更三同一口径）。
  - **前端**（`evidence/t8-frontend-test.log` / `t8-frontend-build.log` / `t8-gen-api.log`）：`Test Files 24 passed (24)` / `Tests 285 passed (285)`（与变更三一致，本变更零前端改动）；`tsc && vite build` 成功（`✓ built in 1.15s`，exit 0）。`npm run gen:api` 重新生成后 `api-schema.d.ts` 的 SHA256 与生成前**逐字相同**（`D9285422AAFA7EFFEAD875B294CEEA6528C42A1C2E5F6403BA849C8B8B3702AC`）、`git diff --stat` 为空——**本变更零接口字段变化**，与 design 预期一致。起后端用的临时日志与进程已清理（`8080` 已释放，仅剩 IDE 自带 Java 语言服务器）。
  - **快照**（`evidence/db-snapshot-02-pre-fulltest.txt` / `db-snapshot-03-after-fulltest.txt` / `db-snapshot-04-after-genapi.txt` / `t8-snapshot-diff.md`）：五张快照由同一脚本读同一份 SQL 生成。`01-after-ddl` / `02-pre-fulltest` / `03-after-fulltest` / `04-after-genapi` **四张 SHA256 完全相同**（`43935F4B…2D6EB`，7672 B / 100 行）→ 两跑共 **732 条**用例 + 起后端 + `gen:api` 对业务库**零可观测变化**。与 T1 基线（`00-before`）比对：**diff 恰 4 行，全部是 `check_in` 索引**（新增 `uk_check_in_goal_date` 两行、删除 `idx_check_in_goal_date` 两行），即**本变更唯一预期的结构差异**；行数仍为 `goal` 3 / `check_in` **0** / `nudge` 0 / `user_settings` 1，查重段仍为空。零残留：`goal` 里 `repo-test-user%` **0 行**、`check_in` **0 行**、`nudge` **0 行**。`backend/data/*.json` 四个向量文件 mtime 仍为 2026-12-09，未被重建。
  - **纪律抽查**（`evidence/t8-discipline-grep.md`）：`UPDATE` / `DELETE` / `TRUNCATE` 共 11 处命中，**0 处是真实 SQL**（3 处 javadoc + 8 处 `verify(..., never()).delete(...)` 反向断言）；`createQuery` / `createNativeQuery` / `@Modifying` / `@Sql` / `jdbcTemplate.update|execute` 命中数**全为 0**；SQL 字面量 100% 是 `SELECT`（`checkin` 包 6 处，含 T2 / T6 两处冲突后只读 `COUNT(*)`）。`setId(` 全仓测试 22 处：21 处给 mock/stub 赋 id（含 T4 新增的 `raced.setId(9L)`）、1 处是 `NudgeRepositoryTest:234` 用 `SELECT COALESCE(MAX(id),0)+1` 现算；**三个真库测试类写死主键为 0**。造数 `user_id` 一律经 `RepoTestFixtures.USER_ID` / `OTHER_USER_ID`；`DDL_VALIDATE` 三处引用逐字一致。
  - **日志凭据复核（控制方逐条核过来源，不采信执行方式误判）**：两跑日志里 `sk-` / `Bearer` 命中全是**脱敏后的掩码**（`sk-***` / `Bearer ***`），来源均为测试桩写死的字符串——`AssistantServiceTest:524 / :643 / :743 / :795 / :814-815` 与 `PlanRagDegradationApiTest:174` 的 `thenThrow` / `doThrow`。三条独立判据证明**无 HTTP 请求、无 401 响应、无出网、无配额消耗**：① 全部出现在 `Running …AssistantServiceTest` 之后、同一 `main` 线程、毫秒级连续；② **Run A（清钥匙）打印出与 Run B 完全相同的行**（真出网的话清钥匙应走「无钥匙降级」）；③ 显示 `***` 恰恰是脱敏生效的证据，正是 `degradationOnExceptionLogsWarnWithoutStackTrace` / `bearerTokenWithBase64CharsIsFullyRedacted` 要验证的东西。
  - **读数口径更正**：残留检查首次写的 SQL 假设 `user_settings` 有 `user_id` 列，实测该表只有 `id` + `nudge_enabled`（单用户定位），报 `Unknown column 'user_id'`（exit=1）；已改为全表计数后重跑（exit=0）。不影响结论：该表始终 1 行且两跑前后逐字相同。
  - **读数陷阱备案（与 T7 同一条）**：`.gitignore` 的 `*.log` 会让代码搜索工具**跳过**证据日志；本次所有日志引用均用 PowerShell `Select-String` 直读取得，未用搜索工具的 0 命中当阴性结论。

## T9 文档与规格同步

- [x] 把 design §6 的 Scenario 落成 `specs/homepage-checkin-action/spec.md` 与 `specs/backend-repository-semantics/spec.md` 的增量文件（本变更目录内）；方案① 时不写"幂等"那条。
- [x] 更新 `.qoder/rules/database.md`：`§4` 表结构说明、`§5` 补唯一索引命名约定（`uk_<表>_<列组合>`）。
- [x] 更新 `AGENTS.md` 后端描述与测试条数（359 → 实际条数）。
- [x] 若涉及口径记录，更新 `openspec/shared-contract-baseline.md §6`；本变更预期**零口径变化**，若无必要则不加行并写明理由。
- 验收：文档 diff 与规格增量文件齐备；基线不动时有明确一句"本变更零口径变化"。
- 证据栏（已执行，2026-12-10）：
  - **规格增量**（本变更目录内，与变更三同格式）：新建 `specs/homepage-checkin-action/spec.md`（含 design §6 第一条的 **2 条** Scenario：「并发重复打卡不产生第二行」「重复提交对调用方表现为幂等」；后者仅方案② 时写入，本变更已采纳方案② 故两条都写）与 `specs/backend-repository-semantics/spec.md`（含 design §6 第二条的 **1 条** Scenario：「同日单行由唯一约束保证且只能由真库用例证明」）。两份均按 design §6 原文照录，并写明归档时的合入步骤与现有 Scenario 清单（前者现有 1 条、后者现有 7 条）。**归档时只增不改**：不重复 Requirement 正文，不动其它 Requirement。
  - **`.qoder/rules/database.md`**：`§4` 表格下新增一条——`check_in` 的 `(goal_id, actual_date)` 由唯一索引 `uk_check_in_goal_date` 约束，同一目标同一天最多一条是数据库不变量、任何写入路径都受保护、不得为「一天多行」留口子；`§5` 由「命名 `idx_<表>_<列组合>`」改为区分**普通索引 `idx_` 与唯一索引 `uk_`**，现有索引清单改为 `uk_check_in_goal_date`（由原 `idx_check_in_goal_date` 替换而来）+ `idx_nudge_goal_triggered`，并补一条「列组合完全相同的普通索引与唯一索引不得并存、替换须用一条 `ALTER` 原子完成」。**`§7`（变更三落地的时间列精度三条）与 `§6`（数据不变量）一字未动**。
  - **`AGENTS.md`**：第 61 行「后端自动化测试（**364** 条）」→ **366 条**；实测句由 `fix-datetime-day-rollover` T8 改为本变更 T8（两跑均 `Tests run: 366, Failures: 0, Errors: 0`、42 个测试类分项计数逐类一致、共起 7 个上下文、`PROBE` 首行），证据路径指向当前有效路径 `openspec/changes/fix-checkin-same-day-uniqueness/evidence/` 并注明归档后移入 `archive/<YYYY-MM-DD>-fix-checkin-same-day-uniqueness/`（按变更三 S3 的建议避免死链）；变更三的 364 条实测与 `fix-backend-test-env-coupling` 的带真钥匙实测作为历史引用保留。第 33 行 `backend/` 接口描述**未改**（本变更零接口变化，`gen:api` 无 diff 已证）。
  - **裁定（T9 第 4 条：基线不动）**：**本变更零口径变化**——`openspec/shared-contract-baseline.md` 第 1 节逐项核过：1.1 目标数据模型未动、1.2 主目标选取未动、1.3 统计口径未动（`StatsService` / `ProgressService` / `ReviewService` 一行未改，完成率与应打卡日起点、按日去重全部不变）、1.4 打卡记录**字段清单与 `CheckInRepository` 四个方法均未增未改**（唯一变化在索引层，不属基线记录的字段 / 方法 / 口径）、1.5 schema 名零新增、1.6 可空写法未动、1.7 端点零新增、1.8 运行环境未动、1.9 日期与时区未动、1.10 展示禁令无新例外（本变更未新增任何文案）。因此**不给 `§6` 加修订行**（当前最新为 v17）。并发重复打卡从「可能 500」变为「幂等覆盖」属于把 `homepage-checkin-action` 既有的「同日重复覆盖」口径落到数据层并补上并发场景，不是新口径。
  - **不碰变更三的挂起项**：基线 5 处 `DATETIME` 字面应改 `DATETIME(6)`（变更三 S2）仍未处理——基线第 6 条要求自身变更经用户确认，本变更不代为修改。

## T10 代码审查

- [x] 派 CodeReview 对本次全部改动做一轮（完整性 / 正确性 / 影响面一起看），重点：约束是否漏在 `schema.sql`、旧索引是否被误留、冲突兜底是否吞掉了不该吞的异常、`backfill()` 是否被顺手改动、观测用例是否被偷偷放宽、快照纪律是否被破坏。
- [x] 阻塞项全部修完并复跑相关测试后才进入 T11。
- 验收：审查结论原文 + 每条阻塞项的处置记录（采纳 / 不采纳及理由）。
- 证据栏（已执行，2026-12-10；审查方 CodeReview 子 Agent，**处置与复核由控制方执行**）：
  - **审查结论**：**无阻塞项**。审查方独立复核了生产代码、`schema.sql`、两个测试类、五张 DB 快照（自行重算 SHA256 与 `Compare-Object`）、全部 RED / GREEN 日志原文（用 `Select-String` 直读，未用搜索工具的 0 命中当阴性结论），未发现违反三条硬规则、吞异常、漏约束、误留旧索引、放宽断言或破坏快照纪律的问题。
  - **12 条审查重点逐条通过**（tasks.md 的 6 条 + 控制方补充的 6 条）：① 约束未漏（`schema.sql:21` 已是 `UNIQUE KEY`，新库由 `schema.sql` 建表即带、已有库由授权 `ALTER` 补齐）；② 旧索引未误留（库内实时读数只剩 `PRIMARY` + `uk`，全仓 `git grep idx_check_in_goal_date` 仅命中已归档证据与 tasks 历史叙述）；③ 兜底未吞不该吞的异常（`try` 只包 `save(record)` 一行；兜底成功必须先「重取到当天那一行」，取不到则 `orElseThrow(() -> raced)` 原样抛回；第二次写同样五项字段值，字段值型完整性错误必然复现并向上传播；`check_in` 无 FK、无其它唯一键）；④ `backfill()` 一字未动；⑤ `observation6` 未被放宽（改写后断言强度**高于**原来，未删、未 `@Disabled`，方法名与 javadoc 同步改写）；⑥ 快照纪律完好（审查独立复算四张快照 SHA256 逐字相同、与 T1 基线 diff 恰 4 行索引）；⑦ 并发语义正确（唯一冲突只让后提交方进 catch，重取的是并发方已提交的那行；`existing` 带 id → `save` 走 `merge` 成 UPDATE，不会二次撞约束；三方并发为 last-write-wins、行数恒为 1）；⑧ 事务边界正确（全仓 `src/main` **零处** `@Transactional`，调用链只有 controller 一层直通，不存在 rollback-only 污染）；⑨ `backfill()` 与约束等价（`src/main` 三处写 `check_in` 的地方全是 `"done"`，无 `skipped` 写入者）；⑩ YAGNI / DRY 通过（`src/main` 仅 2 个文件、无新方法 / 字段 / 预留接口；catch 内重复的五项赋值是**第 2 次**出现，按「第三次重复才抽象」不违规）；⑪ TDD 证据链通过（两条 RED 均为「功能未实现」而非环境错误，T7 四条变异全红，逐字节还原哈希由审查方独立复算一致，无 `@Disabled` / `skip` / 删用例）；⑫ 规格增量与实现一致（3 条 Scenario 分别由 T2 / T4 / 改写后的 `observation6` 覆盖；增量所述「现有 1 条 / 7 条 Scenario」与权威 spec 完全对得上）。
  - **建议项处置**：
    - **S1 采纳并已修**：在 `checkIn()` 的 `try` 上方加两行注释，写明「兜底依赖本方法与调用链上没有外层 `@Transactional`：唯一冲突会把它所在的事务标记为 rollback-only，那样 catch 之后的重取与覆盖就无法提交；全仓当前零处 `@Transactional`，加外层事务前须回到提案」。**未加 `@Transactional`、未改任何行为**。复跑 `CheckInControllerTest` 3 + `CheckInRepositoryTest` 8 + `CheckInServiceTest` 11 = `Tests run: 22, Failures: 0, Errors: 0` + `BUILD SUCCESS`、`Tomcat started on port` = 1（只跑三类共享一个上下文）（`evidence/t10-after-fixes.log`）。
    - **S2 采纳并已修**：审查指出快照里 `T1-7`（列定义）的 `COLUMN_KEY` 读的是**缓存**（`SET SESSION information_schema_stats_expiry = 0` 位于 `T1-7` 之后、`T1-8` 之前），因此 ALTER 后四张快照的 `T1-7` 段 `check_in.goal_id` 仍显示 `MUL`，而同一张快照的 `T1-8` 段已是 `uk … NON_UNIQUE=0`，**同一张快照内两段看起来自相矛盾**。控制方已独立核实该事实成立。**处置**：按变更三 S6 的口径**不改写原始快照**，改为在 `evidence/t8-snapshot-diff.md` 新增一节说明读数口径，并写明结论不受影响的三条独立证据（`T1-8` 实时读数 / `t3-alter-exec.log` / 三次运行时唯一冲突日志）。
    - **S3 采纳并已修**：`design.md §7` 新增一行「并发补签的行为变化」——加约束前并发补签会写出同日两行（之后打卡主路径永久坏掉），加约束后失败方拿到一次数据库冲突 500、重试即得 409；写明**这是改善不是回归**，且按 YAGNI 不为它加兜底。`backfill()` 仍未改动。
    - **S4 不采纳**：建议把 catch 的异常类型收窄为 `DuplicateKeyException`。理由：`DataIntegrityViolationException` 是 design §4 原文与 T4 打桩类型；当前宽类型**不会真正吞掉非唯一冲突**（兜底成功必须先重取到当天那一行，且第二次写同样五项字段值，任何字段值型完整性错误都会再次抛出并向上传播）；`check_in` 无外键、无其它唯一键。收窄会偏离 design 原文且需重跑 T7 证伪，收益为零。**审查方自己亦判不采纳**。
  - **`src/main` 改动范围复核**：`git diff --stat -- backend/src/main` 仍只有 `CheckInService.java`（+17/-1：1 行 import + 12 行兜底 + 2 行 S1 注释 + 1 行上下文）与 `schema.sql`（1 行索引替换）两个文件。
  - **流程纪律**：T11 仍未勾选，未自行归档、未提交、未执行任何 SQL / DDL / git 写操作。

## T11 归档（**待用户验收后才可执行**）

- [x] 向用户汇报实测结果（约束是否生效、并发重复打卡表现、证据在哪），取得明确验收确认。
- [x] 通过后：把规格增量合入 `openspec/specs/` 对应 spec.md，再将本目录移入 `openspec/changes/archive/2026-12-XX-fix-checkin-same-day-uniqueness/`。
- [x] 提交本次变更（含 `schema.sql`、可能的 `CheckInService` 改动、测试、证据、文档），提交前扫描密钥与大文件。
- 验收：用户对"是否验收、可否归档"给出肯定答复。**在拿到答复前本条保持未勾选，不得自行归档或宣布完成。**
- 归档执行记录（2026-12-10，用户在会话中明确答复「验收，可以归档」）：
  - ① **验收汇报**：控制方先用生活场景讲清现状（同一个目标同一天存了两条打卡记录时打卡功能会彻底罢工、连点两下以前可能报错），再报实测（后端 366 项两跑全绿、前端 285 项全绿、对外接口一字未变、业务数据一字未动、审查无阻塞项），并如实说明「带真钥匙那一跑未执行」「并发补签现在会报一次错（属改善）」与变更三遗留的两件待拍板事项；用户答复「验收，可以归档」。
  - ② **规格合入**（先合后移，顺序不可颠倒）：`openspec/specs/homepage-checkin-action/spec.md` 的 Requirement「同日重复覆盖」在既有 1 条 Scenario 之后**追加** 2 条（「并发重复打卡不产生第二行」「重复提交对调用方表现为幂等」），该 Requirement 正文与其余 Requirement 一字未改；`openspec/specs/backend-repository-semantics/spec.md` 的 Requirement「数据访问语义有真库用例保护」在既有 7 条 Scenario 之后**追加** 1 条（「同日单行由唯一约束保证且只能由真库用例证明」），并附一条与「校验的能力边界不得被夸大」的互补说明。两处均为**只增不改**（+12 / +8 行）。
  - ③ **整目录移动**：本目录（proposal / design / tasks / `evidence/` / `specs/`）整体移入 `openspec/changes/archive/2026-12-10-fix-checkin-same-day-uniqueness/`，不删除、不拆分任何文件。
  - ④ **提交前扫描**：待入库的 13 份 `.md` / `.txt` 里**无真实厂商钥匙、无明文库口令**——命中的 7 处全是占位或测试桩字符串（`tasks.md` 的 `sk-placeholder-…` 占位假钥匙；`t8-discipline-grep.md` 引用的 `sk-FAKEKEY12345` / `dXNlrMT+rIzNA==segRET end` / `sk-FAKEINTENT999` / `sk-fake12345` 是测试源码里写死的桩字面量）。`‑proot` / `MYSQL_PWD=` / `password=` 命中数为 **0**（本次快照用 `MYSQL_PWD` 环境变量传密码并丢弃 `stderr`，从源头避免口令写入；上一变更归档前需打码的同类问题本次未出现）。最大文件 `tasks.md` 31.7 KB，无大文件。
  - ⑤ **原始日志不入 git（与变更三同口径）**：`.gitignore` 的 `*.log` 使 `evidence/` 下的 `t2-red.log` / `t3-green.log` / `t4-red.log` / `t5-green.log` / `t6-green.log` / `t7-*.log` / `t8-runA-nokey.log` / `t8-runB-placeholder-key.log` / `t8-frontend-*.log` / `t8-gen-api.log` / `t10-after-fixes.log` 不入库、留在本机磁盘；入库的是 `.md` / `.txt` 报告与快照。
  - ⑥ **变更三遗留的两项挂起仍未拍板（随本变更归档，均未执行）**：S2——`openspec/shared-contract-baseline.md` 5 处 `DATETIME` 字面应改 `DATETIME(6)` 并加修订行；S4——`homepage-nudge-card` 规格正文是否补一句「当天 = 半开区间」。按 `archive/README.md` 第 5 条，日后若要改须另立变更。
  - ⑦ **提交**：本次提交含 `schema.sql`（索引替换）、`CheckInService.java`（冲突兜底 + S1 注释）、两个测试文件、`.qoder/rules/database.md`、`AGENTS.md`、两份权威规格与本归档目录。

## 修订记录

- 2026-12-10 初稿：范围取自 `add-repository-layer-tests/evidence/findings-for-followup.md` 缺陷 2；与 `fix-datetime-day-rollover` 串行。
