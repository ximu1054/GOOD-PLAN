# Tasks: fix-datetime-day-rollover

排序原则：先用真库用例把"跨日"这件事跑成红色（T2），再用列精度修好它（T3）；然后用现行窗口跑第二个红（T4），再改窗口语义（T5）；之后才动那些刻意刻画缺陷的旧用例。**两个 RED 都必须发生在对应修复之前**（`coding-conventions.md §3`）。

## T1 前置核对与快照基线

- [x] 确认变更 `add-repository-layer-tests` 已验收归档，`openspec/specs/backend-repository-semantics/spec.md` 已存在（本变更的规格增量要合进它）。
- [x] 对本机 `kuajing` 库做改前快照：四张表全字段导出 + `information_schema.COLUMNS` 的 `DATA_TYPE` / `DATETIME_PRECISION` 读数，存本变更目录 `evidence/`。
- [x] 确认用户已确认本三件套，并已授权 design §3.2 的三条 `ALTER TABLE` 在业务库上手工执行。
- 验收：快照文件存在且含精度读数；三项前置均有明确肯定记录（缺任一项停手回报，不动库、不改代码）。

## T2 RED-1：真库用例证明"当天最后半秒写入会跨日"

- [x] 在 `NudgeRepositoryTest` 新增用例：写入 `triggered_at = 今天 23:59:59.600`，`flush()` + `clear()` 后经仓储读回，断言读回值的**日期 = 今天**；同时用 `JdbcTemplate` 取库内字面值一并打印留档（两种读法都要，见 `database.md §7`）。
- [x] 跑该用例，**必须是断言失败**（不是编译错误、不是环境错误），失败信息能看出"读回的是明天"。原文存 `evidence/`。
- 验收：一份 RED 日志原文 + 观测行显示库内字面值已进位。若这条用例第一次跑就是绿的，**停手回报**（说明本机库列精度或时区与假设不符），不得继续。

## T3 GREEN-1：四个时间列带上小数秒精度

- [x] 按 design §3.1 把 `schema.sql` 四处 `DATETIME` 改为 `DATETIME(6)`（含 `goal.archived_at` 可空语义保持）。
- [x] 按 design §3.2 逐条执行三条 `ALTER TABLE`（用户授权后手工执行，不写进任何自动脚本），再按 design §3.3 第 3 步查 `information_schema` 确认 4 列 `DATETIME_PRECISION = 6`。
- [x] 确认 `application.yml` 的 `ddl-auto: none` 未动、连接串未动、`data.sql` 未动。
- [x] 重跑 T2 用例转绿；重跑 `NudgeRepositoryTest` / `CheckInRepositoryTest` / `GoalRepositoryTest` 全类，确认没有因精度变化而新增失败。
- [x] 改后快照比对：design §3.2 声称"存量行逐字不变（小数位补 `.000000`）"，用快照 diff 举证既有 3 条目标的时间值未变。
- 验收：`Tests run` 原文显示 T2 用例转绿 + 精度读数 4 行全为 6 + 业务行 diff 为空。

## T4 RED-2：真库用例证明现行"当天窗口"漏掉最后一秒

- [x] 在 `NudgeRepositoryTest` 新增用例：造一条 `triggered_at = 今天 23:59:59.600` 的提醒，用**生产现行窗口**（`[今天 00:00:00, 今天 23:59:59]` 闭区间）查询，断言必须命中。
- [x] 该用例只调用现有方法（**不得提前引用尚不存在的半开方法**，否则是编译错误而不是 RED）。
- [x] 跑并留 RED 原文（应为空结果，因为值带 `.6` 大于整秒终点）。
- 验收：RED 日志原文；若此时已绿，说明 T3 的精度改动把值挪回整秒以外/以内导致误判，**如实回报实际读数**再决定断言方向。

## T5 GREEN-2：把"当天"改成半开区间

- [x] 按 design §4 改 `NudgeRepository`：`...TriggeredAtBetween...` → `...TriggeredAtGreaterThanEqualAndTriggeredAtLessThan...`。
- [x] 改 `NudgeService.findTodayNudge:122-125` 传参为 `[今天零点, 明天零点)`；确认调用它两处（当天去重 `check()` 与 `dismiss()`）行为随之生效，不在别处再定一份"今天"。
- [x] 同步三处测试调用点：`NudgeRepositoryTest:87` 的 `findWithServiceWindow`、`:166` 的次日窗口对照、`NudgeServiceTest:78` 的 mock 打桩方法名。
- [x] 在 `NudgeServiceTest` 补一条参数捕获断言，钉住"窗口终点 = 明天零点、起点 = 今天零点"（否则窗口写错时 mock 恒绿测不出来）。
- [x] 重跑 T4 用例转绿；重跑 `nudge` 包全部测试绿。
- 验收：RED→GREEN 两份日志 + `mvn -Dtest=NudgeServiceTest,NudgeRepositoryTest test` 全绿原文 + 全仓已无旧方法名残留（grep 为 0）。

## T6 处置"刻意刻画缺陷"的旧用例（不得删、不得跳过）

- [x] `NudgeRepositoryTest.observation2`：从"记录 MISS 现状"改为"断言 HIT 的回归护栏"，javadoc 改写为说明它曾对应缺陷 1、现由本变更修复；类注释里那句"窗口 = [00:00, 23:59:59]"同步改为半开区间描述。
- [x] `CheckInRepositoryTest.observation5`：补上**舍入日界**一侧（写入 `recorded_at = 今天 23:59:59.600` 且 `actual_date = 今天`，断言按基线 1.4 判定为**非补签**），原时区日界用例保留。
- [x] `GoalRepositoryTest`：补一条 `created_at` 带亚秒的写入往返用例，断言 `toLocalDate()` 仍为当天（对应缺陷 4 的起始日后移）。
- [x] 三条都要各自跑出 RED（在修复被临时回退的前提下）或有明确证据说明其红/绿条件；不允许只留绿色断言就当覆盖。
- 验收：三处用例的最终形态 + 对应证据文件；`findings-for-followup.md` 里缺陷 1 / 4 的"待后续变更"状态有对应说明。

## T7 证伪：新用例必须能红

- [x] 逐条"故意改坏 → 必须红 → 还原"，**改坏只发生在测试侧**：① 把期望日期从"今天"改成"明天"；② 把造数时刻从 `.600` 改成 `23:59:58.000`；③ 把窗口终点从"明天零点"改回"今天 23:59:59"。
- [x] 每次 RED 留原文，还原后重跑为绿，并用 SHA256 证明测试文件逐字节还原。
- 验收：新用例（T2、T4、T5、T6 共 6 条）全部有对应 RED 证据，无一条"改不红"；`src/main` 除 T5 声明的改动外零改动。

## T8 全量回归与零污染

- [x] 后端全量：带真钥匙跑一次、子进程清钥匙跑一次，两次日志首行打印环境变量探针（PROBE），两次均 0 失败 0 错误；日志留 `evidence/`。（**实际执行口径见执行记录**：真钥匙那一跑以「格式合法的占位假钥匙」替代——控制方拿不到也不得编造真钥匙；见下方裁定）
- [x] 记录 `Tomcat started on port` 次数，确认没有因新属性组合拆出多余测试上下文。
- [x] 前端全量测试 + `tsc && vite build`；`npm run gen:api` 后确认 `api-schema.d.ts` 无 diff（接口字段未变，design 已核对 `formatMonthDay` 只取日期部分）。
- [x] 跑后再做一次业务行快照，与 T1 基线比对：行数据逐字一致，列精度为 T3 后的 6（这是本变更**唯一预期的结构差异**，须显式写明）。
- [x] 核对测试代码仍无 `UPDATE` / `DELETE` / 固定主键造数，造数仍只用 `repo-test-user` 前缀。
- 验收：两份全量日志 + 前端日志 + 快照 diff + grep 抽查结果，全部进 `evidence/`。

## T9 文档与规格同步

- [x] 把 design §7 的两条 Scenario 落成 `specs/homepage-nudge-card/spec.md` 与 `specs/backend-repository-semantics/spec.md` 的增量文件（本变更目录内），措辞与既有规格一致、不重复既有 Requirement 正文。
- [x] 更新 `.qoder/rules/database.md §7`：四个时间列的类型描述改为带微秒精度，并把"无小数秒的 `DATETIME` 四舍五入"那条改为"本项目已统一用 `DATETIME(6)`，禁止新建无小数秒的时间列"。
- [x] 更新 `AGENTS.md` 本地运行/后端描述与测试条数（359 → 实际条数）。
- [x] 在 `add-repository-layer-tests/evidence/findings-for-followup.md` 的缺陷 1、缺陷 4 行标注"由 `fix-datetime-day-rollover` 处理，状态见该变更"；可疑点 3 的舍入路径同样标注。（**实际处置偏离原文，见下方裁定**：归档目录只读，改为新建 `evidence/followup-status.md` 承担标注职责）
- [x] 若涉及口径记录，更新 `openspec/shared-contract-baseline.md §6` 修订行（本变更预期**不动口径**，若无必要则不加行并说明理由）。
- 验收：四处文档 diff 与规格增量文件；基线若不动则有明确一句"本变更零口径变化"。

## T10 代码审查

- [x] 派 CodeReview 对本次全部改动做一轮（完整性 / 正确性 / 影响面一起看），重点：DDL 是否漏列、窗口改名是否有残留调用点、旧观测用例是否被偷偷删或放宽、`isBackfilled` 口径是否被顺手改动、快照纪律是否被破坏。
- [x] 阻塞项全部修完并复跑相关测试后才进入 T11。
- 验收：审查结论原文 + 每条阻塞项的处置记录（采纳/不采纳及理由）。

## T11 归档（✅ 用户 2026-12-10 明确验收后执行）

- [x] 向用户汇报实测结果（含四个症状是否已消除、证据在哪），取得明确验收确认。
- [x] 通过后：把规格增量合入 `openspec/specs/` 对应 spec.md，再将本目录移入 `openspec/changes/archive/2026-12-10-fix-datetime-day-rollover/`。
- [x] 提交本次变更（含 `schema.sql`、nudge 改动、测试、证据、文档），提交前扫描密钥与大文件。
- 验收：用户对"是否验收、可否归档"给出肯定答复。**在拿到答复前本条保持未勾选，不得自行归档或宣布完成。**
- 归档执行记录（2026-12-10，用户在会话中明确答复「归档吧」）：
  - ① **验收汇报**：控制方先用生活场景讲清四个症状的现状（缺陷 1 已修、缺陷 4 已修、可疑点 3 的舍入路径已修、缺陷 2 不在本变更），并如实说明「带真钥匙那一跑未执行」与两项待拍板事项，用户答复「归档吧」。
  - ② **规格合入**（先合后移，顺序不可颠倒）：`openspec/specs/homepage-nudge-card/spec.md` 的 Requirement「干预端点与当天去重」在既有 4 条 Scenario 之后**追加** 1 条「当天最后一秒的提醒仍属当天」，该 Requirement 正文与其余 Requirement 一字未改；`openspec/specs/backend-repository-semantics/spec.md` 的 Requirement「实体与库表映射在测试期受校验」在既有 3 条 Scenario 之后**追加** 1 条「日界时刻的归属由列精度钉住」，并附一条与「校验的能力边界不得被夸大」的互补说明。两处均为**只增不改**。
  - ③ **整目录移动**：本目录（proposal / design / tasks / `evidence/` / `specs/`）整体移入 `openspec/changes/archive/2026-12-10-fix-datetime-day-rollover/`，不删除、不拆分任何文件。
  - ④ **提交前扫描**：待入库文件里无真实厂商钥匙——任务清单中出现的 `sk-placeholder-…` / `bocha-placeholder-…` / `amap-placeholder-…` 是占位假钥匙，`Bearer dXNlrMT+rIzNA==segRET end` 是测试桩字符串，均非凭据；最大文件 `tasks.md` 26 KB，无大文件。
  - ⑤ **凭据打码（用户 2026-12-10 裁定）**：`evidence/db-snapshot-00-before.txt` 与 `evidence/db-snapshot-01-after-ddl.txt` 开头几行是 PowerShell 的 stderr 回显，含本机库明文密码 `-proot`；按用户选择的「打码后入库」，两处已改为 `-p******`，**文件其余部分一字未动**（快照表格、行数、列精度读数全部原样）。上一变更归档目录里 0 处同类命中，故这是本次新发现。
  - ⑥ **原始日志不入 git（与上一变更同口径）**：`.gitignore` 的 `*.log` 使 `evidence/` 下的 `t7-*.log` 与 `t8-runA-nokey.log` / `t8-runB-placeholder-key.log` 等原始日志不入库、留在本机磁盘；入库的是 `.md` / `.txt` 报告与快照。上一变更归档目录入库 19 份、全为 `.md` / `.txt`，口径一致。
  - ⑦ **两项挂起（用户未拍板，随本变更归档，均未执行）**：S2——`openspec/shared-contract-baseline.md` 5 处 `DATETIME` 字面应改 `DATETIME(6)` 并加 v18 修订行（基线第 6 条要求自身变更经用户确认）；S4——`homepage-nudge-card` 规格正文是否补一句「当天 = 半开区间」（超出 design §7 与 T9「不重复既有 Requirement 正文」的授权）。按 `archive/README.md` 第 5 条，日后若要改须另立变更。
  - ⑧ **提交**：本次提交含 `schema.sql`、nudge 两处生产改动、四个测试文件、`.qoder/rules/database.md`、`AGENTS.md`、两份权威规格与本归档目录。

## 执行记录（T1–T6，2026-12-10）

- **T1**：`evidence/db-snapshot-00-before.txt`（四张表全字段 + 四列 `DATETIME_PRECISION` 读数 + 索引清单）；`check_in` / `nudge` 均 0 行、`goal` 3 行、`user_settings` 1 行；两项前置（变更二已归档、用户授权执行 ALTER）均已具备。
- **T2 RED**：`evidence/t2-t4-red.log` + `t2-t4-red-report.md`。写入 `2026-12-10T23:59:59.600` → 库内字面值 `2026-12-10 16:00:00` → JPA 读回 `2026-12-11T00:00`；失败原文 `expected: 2026-12-10 but was: 2026-12-11`。执行方自证 `src/main` 零改动、未执行 DDL。
- **T3 GREEN**：三条 `ALTER TABLE` 已在本机 `kuajing` 手工执行（`evidence/t3-alter-exec.log`）；`evidence/db-snapshot-01-after-ddl.txt` 显示四列 `DATETIME_PRECISION` 全为 6、可空语义保持（`goal.archived_at` YES，其余 NO）、存量 3 条目标时间值逐字保留并补 `.000000`、行数 3/0/0/1 未变。T2 用例转绿（`evidence/t3-green.log`）。**该轮同时出现两条预期内的红**：`todayServiceWindowCatchesNudgeAtLastSecondOfDay`（窗口未改，交给 T5）与 `observation2`（它钉的正是缺陷本体，交给 T6）——这是「修复无法悄悄发生」的设计在起作用，不是回归。
- **T4 RED**：失败原文 `Expecting Optional to contain a value but it was empty`（`t2-t4-red.log`）。该用例只调用现有方法，未引用尚不存在的半开方法。
- **T5 GREEN**：`NudgeRepository` 方法改为 `findFirstByGoalIdAndTriggeredAtGreaterThanEqualAndTriggeredAtLessThanOrderByIdDesc(goalId, from, to)`；`NudgeService.findTodayNudge` 传 `[今天零点, 明天零点)`；`check()` 与 `dismiss()` 仍共用这一个私有方法。`src/main` 只动这两个文件；`schema.sql` 的 diff 是 T3 留下的、本轮未写入。`backend/src` 里旧方法名的**生产调用点**残留 0。（**T10 更正**：本条原写「旧方法名残留 0」，T10 审查指出测试侧还剩 2 处——`NudgeRepositoryTest:31` 的历史说明（应保留）与 `:110` 的**用例方法名**（已改名，见 T10 执行记录）；现该文件仅剩 2 处 javadoc 历史说明，无任何方法名或调用点。`openspec/` 文档中的历史记录按原样保留。）
- **T6**：`observation2` 改为回归护栏（读回日期 = 今天、当天窗口命中、次日窗口 empty），方法名与四个读数留档保留，javadoc 与类注释的窗口描述同步改为半开区间；`CheckInRepositoryTest` 新增舍入日界用例、`GoalRepositoryTest` 新增起始日用例。四类合跑 `Tests run: 30, Failures: 0, Errors: 0` + `BUILD SUCCESS`（`evidence/t5-t6-green.log`），`Tomcat started on port` 仍为 1（注解未动）。条数 27 → 30。
- **裁定（T6 的 RED 口径）**：T6 新增的两条用例首跑即绿，因为列已是 `DATETIME(6)`；它们的红条件是「列精度回退到 `DATETIME(0)`」，本变更不为了造 RED 而回退业务库列类型（回退会把已存的微秒重新舍入）。按 T6 原文允许的「或明确证据说明其红/绿条件」处理，并由 T7 用**测试侧变异**（改期望日期 / 改窗口终点）补足「改坏必红」的证据。
- **T7 证伪**（`evidence/t7-report.md` + 18 份 `t7-*.log`）：8 条测试侧变异，M1–M7 全部红、M8 对照组如预期仍绿，无一条「改不红」。M1/M3/M5/M6 改期望日期为明天；M2 把共享辅助方法 `findWithServiceWindow` 的终点改回 `今天 23:59:59`（**两条用例红**：`observation2` 与 `todayServiceWindowCatchesNudgeAtLastSecondOfDay`；`findFirstByTriggeredAtBetweenOrderByIdDesc_picksLargestIdInsideWindow` 仍绿，因为它的同日造数都是整秒——如实记录）；M4 把断言三 `.isEmpty()` 改 `.isNotEmpty()`；M7 把 `NudgeServiceTest` 的窗口终点期望改回 `今天 23:59:59`（`expected: 2026-12-15T23:59:59 but was: 2026-12-16T00:00`）。**M8 不计入 RED 证据**：它只把造数从 `.600` 改成 `23:59:58.000`、断言不动，改后仍绿——与 M1 合起来证明该用例既非恒红也非恒绿，红条件恰好归属「读回日期跨日」。四个测试文件 SHA256 改前/改后逐字相同（`9A4341DF…DCE9` / `75D69227…9AD5` / `81D23488…9F82` / `F6C95612…65DC`），控制方已独立复算一致；`git diff --stat -- backend/src/main` 与开工前逐字相同（3 files / 12 insertions / 8 deletions，均为 T3+T5 遗留），**T7 本轮对 `src/main` 零改动、零 SQL**。四类合跑终态 `Tests run: 30, Failures: 0, Errors: 0` + `BUILD SUCCESS`，`Tomcat started on port` 恒为 1（`NudgeServiceTest` 纯 Mockito 单跑为 0，属预期）。
- **修订（T7 措辞）**：T7 验收行原写「新用例（T2、T4、T6 共 5 条）」，实际为 **6 条**——T5 另在 `NudgeServiceTest` 补了窗口参数捕获断言 `findTodayNudgeUsesHalfOpenWindowFromTodayMidnightToTomorrowMidnight`。验收行已改为 6 条，并由 M7 举证。
- **T8 后端全量**（`evidence/t8-runA-nokey.log` / `t8-runB-placeholder-key.log`）：两跑均 `Tests run: 364, Failures: 0, Errors: 0, Skipped: 0` + `BUILD SUCCESS`，**条数与 42 个测试类的逐类条数完全一致**（`Compare-Object` 无差异），耗时 18.390s / 18.748s，无挂起。两份日志首行均为 PROBE（Run A 三个钥匙 `empty(len=0)`；Run B 三个占位钥匙只打印长度与前 4 字符掩码）。`Tomcat started on port` 两跑均为 **7**，与 `RepoTestFixtures` javadoc 里「当前应为 7」的判据一致——**没有因新属性组合拆出多余测试上下文**。日志里 `sk-` / `Bearer` 长 token 命中数 0（应用自带脱敏）。**实际条数为 364**（T9 的 `AGENTS.md` 更新需按 364 而非 359）。
- **T8 快照**（`evidence/db-snapshot-01b-pre-fulltest.txt` / `db-snapshot-02-after-fulltest.txt` / `t8-snapshot-diff.md`）：额外加拍一张跑前快照，跑前跑后两文件 **SHA256 完全相同**（`45B7DAF1…5BB8F5`，16101 B / 204 行逐行一致）→ 两跑共 728 条用例对业务库**零可观测变化**。与 T1 基线比对：行数仍为 `goal` 3 / `check_in` 0 / `nudge` 0 / `user_settings` 1；`goal` 三行时间列差异**仅为补 `.000000`**（逐行写明，去掉后缀后 `Compare-Object` 无差异）；四列 `DATA_TYPE=datetime` + `DATETIME_PRECISION=6`，`IS_NULLABLE` 未变，索引 22 行与 T1 一致；**列精度 6 是本变更唯一预期的结构差异**（已在 diff 文档显式写明）。零残留：`SELECT * FROM goal WHERE user_id LIKE 'repo-test-user%'` → **0 行**，`check_in` / `nudge` 无遗留行。
- **T8 前端**（`evidence/t8-frontend-test.log` / `t8-frontend-build.log` / `t8-gen-api.log` / `t8-gen-api-diff.txt`）：`Test Files 24 passed (24)` / `Tests 285 passed (285)`；`tsc && vite build` 成功（`✓ built in 1.13s`，exit 0）。`npm run gen:api` 重新生成后 `api-schema.d.ts` 的 SHA256 与生成前**逐字相同**（`D9285422…702AC`）、`git diff` 为空——本变更零接口字段变化，与 design 预期一致。起后端用的临时日志与进程已清理（端口 8080 已释放，仅剩 IDE 自带 Java 语言服务器）。
- **T8 纪律抽查**（`evidence/t8-discipline-grep.md`）：`UPDATE` / `DELETE` / `TRUNCATE` 共 11 处命中，**0 处是真实 SQL**——3 处在 `NudgeRepositoryTest` javadoc 里（正是声明「绝不 UPDATE 既有行」的说明），8 处是 `verify(..., never()).delete(...)` 的 Mockito 反向断言；测试中出现的 SQL 字面量 100% 是 `SELECT`，`createQuery` / `createNativeQuery` / `@Modifying` / `@Sql` 命中数均为 0。真库造数 0 处写死主键（唯一例外是 `NudgeRepositoryTest:229` 用 `SELECT COALESCE(MAX(id),0)+1` 现算的 `user_settings` 新行，属允许项）；真库造数的 `user_id` 字面量只有 `repo-test-user` 与 `repo-test-user-other`，一律经 `RepoTestFixtures.USER_ID` 引用；`DDL_VALIDATE` 三处引用逐字一致。
- **裁定（T8 的「带真钥匙」口径）**：控制方拿不到用户真钥匙，也不得编造。T8 该条改为两跑：**Run A 清钥匙** + **Run B 设格式合法的占位假钥匙**（`sk-placeholder-…` / `bocha-placeholder-…` / `amap-placeholder-…`，绝不入库入 git、只打印长度与掩码）。该条的验证目的是「测试自身钉死空钥匙、不受环境钥匙污染」，占位钥匙已足以证伪（两跑条数、逐类条数、耗时均无差异）。**真钥匙那一跑未执行**，如需补，请用户在自己终端隐藏输入钥匙后跑一次。
- **裁定（控制方独立复核，纠正执行方误判）**：执行方回报「两跑都出现一次博查 401 真实出网」，**该结论不成立**。日志 `t8-runA-nokey.log:196` 的 `博查 401 Authorization: Bearer *** end` 来自 `AssistantServiceTest.bearerTokenWithBase64CharsIsFullyRedacted`（`AssistantServiceTest.java:810-828`）——`experienceReply` 是 Mockito mock（`:682`），`thenThrow` 抛的是代码里写死的字符串 `"博查 401 Authorization: Bearer dXNlrMT+rIzNA==segRET end"`（`:814-815`）。**无 HTTP 请求、无 401 响应、无出网、无配额消耗**；日志里显示 `Bearer ***` 恰恰是**脱敏生效**的证据（原始 Base64 token 被完整打码），正是该用例要验证的东西。执行方报的来源类（`PlanIntentOfferRagApiTest` / `PlanRagDegradationApiTest`）也错了——该段日志 `:192` 明确是 `Running com.kuajing.backend.assistant.AssistantServiceTest`。据此 **T8 后端部分无阻塞项**。
- **遗留（非本变更引入，不在本变更修）**：`WeatherApiTest` 用裸 `@SpringBootTest`、只钉 `amap.weather.key=`，未钉 `DASHSCOPE_API_KEY` / `BOCHA_API_KEY`；它的 4 条用例只打 `/v3/api-docs` 与 `/api/home/weather`，不碰助手端点。Run B 实证未造成任何失败（4 条全绿，耗时 0.296s → 0.442s，`backend/data/*.json` mtime 未变）。按 YAGNI 与 spec 边界**不在本变更修改**，记为待办。
- **T9 规格增量**（本变更目录内）：新建 `specs/homepage-nudge-card/spec.md`（只含 `#### Scenario: 当天最后一秒的提醒仍属当天`，追加到既有 Requirement「干预端点与当天去重」之下，不重复其正文）与 `specs/backend-repository-semantics/spec.md`（只含 `#### Scenario: 日界时刻的归属由列精度钉住`，追加到既有 Requirement「实体与库表映射在测试期受校验」之下）。两份均按 design §7 原文照录，并写明归档时的合入步骤与现有 Scenario 清单。
- **T9 规则与入口文档**：`.qoder/rules/database.md §7` 两处改写——第 2 条把四列（含 `goal.archived_at` 可空）统一写成 `DATETIME(6)` 并注明由本变更落地；第 3 条由「无小数秒的 `DATETIME` 是四舍五入」改为「**本项目已统一用 `DATETIME(6)`，禁止新建无小数秒的时间列**」，历史实测阈值 `.500` 作为背景保留。`AGENTS.md` 第 61 行测试条数 359 → **364**，实测句改为本变更 T8 的两跑（清钥匙 + 占位假钥匙，均 364 条 0 失败 0 错误、42 个测试类逐类一致、7 个上下文），并把已失效的 `openspec/changes/add-repository-layer-tests/evidence/` 路径修正为归档路径。
- **裁定（T9 第 4 条偏离原文）**：T9 原文要求在 `add-repository-layer-tests/evidence/findings-for-followup.md` 里标注状态，但该文件位于**已归档目录**内，`openspec/changes/archive/README.md` 第 5 条明写「**只读约束**：归档后的目录不再修改……如需推翻已归档的决策，走新的变更提案，而不是改写历史」。硬规则优先于 tasks.md 措辞，故**未改那份归档文件**，改为在本变更新建 `evidence/followup-status.md`：逐条给出缺陷 1（已修）/ 缺陷 2（归 `fix-checkin-same-day-uniqueness`）/ 可疑点 3 舍入路径（已修）/ 缺陷 4（已修）的处置与证据位置，并附修复前后两组实测读数对照。该文件随本变更归档，读者从本变更即可看到那四项的最终去向。
- **裁定（T9 第 5 条：基线不动）**：**本变更零口径变化**——未改补签判定（`StatsService` / `ReviewService` 一行未动）、未改应打卡日起点、未改主目标选取、未改任何接口字段（`gen:api` 后 `api-schema.d.ts` 无 diff）。因此**不给 `openspec/shared-contract-baseline.md §6` 加修订行**。但需上报一处**事实性不准确**：基线第 1 节（已固化事实）有三处仍写 `DATETIME` 字面——§1.2 表格的 `created_at` / `archived_at`、§1.4 的 `recorded_at(DATETIME)`、§1.9 表格的 `goal.created_at` / `nudge.triggered_at`——本变更后实际为 `DATETIME(6)`。按基线第 6 条「本文件自身变更需经用户确认」，**控制方不自行改基线**，列为待用户确认后修订的条目。
- **T10 审查结论**：**无阻塞项**。10 条审查重点（tasks.md 的 5 条 + 控制方补充的 5 条）逐条核过，均通过：DDL 无漏列（`schema.sql` 四列全改，库内另 5 张表的时间列本就是 `timestamp(6)`）；三条 `ALTER` 与 `schema.sql` 逐列对应且 `IS_NULLABLE` 证明约束已重述；生产侧零旧方法名残留、窗口定义单源（全仓无第二处 `23:59:59` 闭区间）；`observation2` / `observation5` / `observation6` 全部保留、无删除无 skip、断言方向反转但未放宽（`observation2` 的命中断言反而变强）；`StatsService` / `ReviewService` / `ProgressService` 零改动；快照纪律完好。审查另独立复核了半开窗口在 `serverTimezone=UTC` 下的语义正确性（参数与存储值同偏移，相邻两天窗口首尾相接，不漏不重）、实体映射与 `DATETIME(6)` 一致无精度丢失、以及 T6 两条用例无恒绿风险。
- **T10 建议项处置**：
  - **S1 采纳并已修**：用例 `findFirstByTriggeredAtBetweenOrderByIdDesc_picksLargestIdInsideWindow` 改名为 `halfOpenWindow_picksLargestIdInsideWindow`（用例体、造数、断言一字未改，javadoc 写明改名缘由）；改名后四类合跑 `Tests run: 30, Failures: 0, Errors: 0` + `BUILD SUCCESS`、`Tomcat started on port` 仍为 1（`evidence/t10-after-rename.log`）。`NudgeRepositoryTest.java` 的 SHA256 因此由 `9A4341DF…DCE9` 变为 `342A36B4…C075C`，已在 `evidence/t7-report.md` 新增 §9 记录改名缘由、新哈希与重跑结果；T5 执行记录的「残留 0」措辞同步更正。
  - **S2 待用户确认（控制方不自行改）**：基线 5 处 `DATETIME` 字面（第 37 / 38 / 66 / 162 / 163 行）应改为 `DATETIME(6)` 并在 §6 追加 v18 修订行。基线第 6 条要求自身变更经用户确认，故挂起。
  - **S3 采纳并已修**：`AGENTS.md` 的证据路径由指向尚未创建的归档目录改为当前有效路径 `openspec/changes/fix-datetime-day-rollover/evidence/`，并注明归档后移入 `archive/2026-12-10-fix-datetime-day-rollover/`，避免用户若不归档则留死链。
  - **S4 待用户确认（控制方不自行改）**：`proposal.md:52` 写「MODIFY Requirement」而交付的增量只补 Scenario、不改正文，导致「当天 = 半开区间」这一定义合入后只存在于 Scenario 的 WHEN 子句里。审查建议在 Requirement 正文补一句。**规格正文改动超出 design §7 / T9「不重复既有 Requirement 正文」的授权范围**，故挂起请用户拍板。
  - **S5 不采纳**：建议加一条 `information_schema` 精度断言用例。理由：审查自己也判「不阻塞」；新环境按 `schema.sql` 建库后跑取数用例本就会红（T2 用例正是钉这个），护栏已存在；加用例属 YAGNI。
  - **S6 采纳（新方式）**：`t3-alter-exec.log` 留档偏薄（只有 mysql 密码警告、无 SQL 回显）。**未改写原日志**（原始执行输出不应被事后编辑），改为新建 `evidence/t3-alter-exec-note.md`，说明该日志为何读不出 SQL、并把「语句原文 → `design.md` §3.2」「约束已重述 → `db-snapshot-01-after-ddl.txt` 的 `IS_NULLABLE` 读数」等证据位置逐项指清。
- **遗留 L1（标注，不在本变更修）**：`NudgeService` 有三处独立读钟——`:48`（`getNudge()` 取 `LocalDate.now()`）、`:98`（`dismiss()` 再取一次）、`:83`（写入 `triggered_at = LocalDateTime.now()`）。若一次请求跨过零点，仍可能出现「窗口按昨天、值落在明天」的同形问题。审查判定**本变更未引入也未加剧**（半开窗口反而把这类窗口从「差半秒」缩到「差一次时钟跳变」），按 YAGNI 不改。

## 修订记录

- 2026-12-10 初稿：范围取自 `add-repository-layer-tests/evidence/findings-for-followup.md` 缺陷 1 + 缺陷 4 + 可疑点 3 的舍入路径；缺陷 2 拆到 `fix-checkin-same-day-uniqueness`。
- 2026-12-10（执行中，控制方裁定）：T3 之后 `observation2` 与 T4 用例同时为红，属设计预期（前者钉缺陷本体、后者钉窗口缺口），分别由 T6 与 T5 收口，不视为回归；T6 两条新用例首跑即绿，其红条件为列精度回退，按「明确证据说明红/绿条件」处理并由 T7 测试侧变异补证。
- 2026-12-10（归档）：用户明确答复「归档吧」后执行 T11——先合规格（两处只增不改）→ 整目录移入 `archive/2026-12-10-fix-datetime-day-rollover/` → 扫描密钥与大文件（发现并按用户裁定打码两处明文库密码，见 T11 执行记录 ⑤）→ 提交入库。S2 / S4 两项待拍板事项随本变更归档，均未执行。
